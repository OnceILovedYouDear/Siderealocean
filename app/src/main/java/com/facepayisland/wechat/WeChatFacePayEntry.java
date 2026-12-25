package com.facepayisland.wechat;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.EditText;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.core.PasswordVault;
import com.facepayisland.core.WeChatPayGuard;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;

/**
 * 微信（com.tencent.mm）进程内纯面部支付轻量入口（Clean-Room 独立实现）。
 *
 * 严格边界与防风控设计（按 #58 / #59 / #61 实证）：
 * 1. 未开启 wechat_face_pay_enabled 或未录入有效加密密码信封时直接 0 Hook 返回；
 * 2. 绝不加载任何 SystemUI / 星流 / Canvas 类，绝不 Hook LauncherUI / HomeUI 菜单；
 * 3. 黄金单点 Hook：com.tenpay.android.wechat.MyKeyboardWindow.setInputEditText(EditText)，
 *    强校验 TenpaySecureEditText.getEditState() == PASSWORD 且 getInputLength() == 0，
 *    结合支付密码 Activity 白名单与单窗去重，0 误触金额/卡号键盘，不与旧 BioPay 冲突；
 * 4. 仅拉起标准 BiometricPrompt(BIOMETRIC_WEAK=255, confirmationRequired=false) +
 *    标题 "FacePayIsland 面部支付"（配合 SystemUI 静默隐身与 0 指纹光斑）；
 * 5. 验证成功后以 55~110ms 拟人化随机间隔逐位点击 tenpay_keyboard_0..9，全程 char[] 用完即清零；
 * 6. 任何失败 / 取消 / NegativeButton / 6s 超时立即恢复键盘 VISIBLE 供手输，本窗绝不再自动弹出。
 */
public final class WeChatFacePayEntry {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayWeChat" : "System";
    private static final String KEYBOARD_CLASS = "com.tenpay.android.wechat.MyKeyboardWindow";
    private static final String SECURE_EDIT_CLASS = "com.tenpay.android.wechat.TenpaySecureEditText";

    private static final AtomicBoolean HOOKED = new AtomicBoolean(false);
    private static final WeChatPayGuard GUARD = new WeChatPayGuard();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor MAIN_EXECUTOR = MAIN::post;

    private static volatile SharedPreferences sRemotePrefs;
    private static volatile FacePayConfig sConfig = FacePayConfig.defaults();

    private WeChatFacePayEntry() {}

    /**
     * 在 com.tencent.mm 进程中挂载轻量配置监听，并在满足启用且已录密条件时懒安装唯一 Tenpay 键盘 Hook。
     * 未启用或未录入有效密文时严格保持 0 Hook（不触碰微信任何类），一旦用户在设置页录密启用即免重启微信自动生效。
     */
    public static void init(final XposedInterface xposed, final ClassLoader cl) {
        if (xposed == null || cl == null) return;
        // 跳过微信纯后台推送/沙盒等无支付 UI 的子进程，最小化进程侵入面
        String proc = readProcessName();
        if (proc != null && (proc.endsWith(":push")
                || proc.endsWith(":sandbox")
                || proc.endsWith(":exdevice")
                || proc.endsWith(":nospace")
                || proc.contains("isolated"))) {
            return;
        }
        SharedPreferences sp = null;
        try {
            sp = xposed.getRemotePreferences(FacePayConfig.PREFS_GROUP);
        } catch (Throwable ignored) {
        }
        if (sp == null) {
            return;
        }
        sRemotePrefs = sp;
        sConfig = readConfigSafe(sp);

        // 先挂 RemotePreferences 监听（零微信类加载、零 Hook）；用户后录密开启时可免强杀微信即时懒安装
        try {
            sp.registerOnSharedPreferenceChangeListener((prefs, key) -> {
                try {
                    FacePayConfig updated = readConfigSafe(prefs);
                    sConfig = updated;
                    if (isActiveConfig(updated)) {
                        installKeyboardHookIfNeeded(xposed, cl);
                    }
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }

        if (!isActiveConfig(sConfig)) {
            Log.d(TAG, "WeChatFacePayEntry inactive (disabled or no PIN) -> 0 hooks (lazy armed)");
            return;
        }

        installKeyboardHookIfNeeded(xposed, cl);
    }

    private static boolean isActiveConfig(FacePayConfig cfg) {
        return cfg != null && cfg.enabled && cfg.wechatFacePayEnabled && cfg.hasWeChatPassword();
    }

    private static void installKeyboardHookIfNeeded(XposedInterface xposed, ClassLoader cl) {
        if (!HOOKED.compareAndSet(false, true)) {
            return;
        }

        try {
            Class<?> kbCls = cl.loadClass(KEYBOARD_CLASS);
            Method setInput = kbCls.getDeclaredMethod("setInputEditText", EditText.class);
            setInput.setAccessible(true);

            xposed.hook(setInput).intercept(chain -> {
                Object ret = chain.proceed();
                try {
                    Object kbObj = chain.getThisObject();
                    Object editObj = chain.getArg(0);
                    if (kbObj instanceof View && editObj instanceof EditText) {
                        onKeyboardBound((View) kbObj, (EditText) editObj);
                    }
                } catch (Throwable ignored) {
                }
                return ret;
            });
            Log.d(TAG, "WeChatFacePayEntry hooked MyKeyboardWindow.setInputEditText");
        } catch (Throwable t) {
            HOOKED.set(false);
            Log.w(TAG, "WeChatFacePayEntry hook skipped: " + t.getMessage());
        }
    }

    private static void onKeyboardBound(final View keyboard, final EditText editText) {
        FacePayConfig cfg = readFreshConfig();
        if (!cfg.enabled || !cfg.wechatFacePayEnabled || !cfg.hasWeChatPassword()) {
            return;
        }
        // 精准判定密码输入态（TenpaySecureEditText + EditState.PASSWORD），绝不误触金额/银行卡键盘
        if (!isTenpayPasswordEditText(editText)) {
            return;
        }

        if (keyboard.isAttachedToWindow()) {
            MAIN.post(() -> tryTriggerFacePay(keyboard, editText));
        } else {
            keyboard.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    MAIN.post(() -> tryTriggerFacePay(keyboard, editText));
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                }
            });
        }
    }

    private static void tryTriggerFacePay(final View keyboard, final EditText editText) {
        FacePayConfig cfg = readFreshConfig();
        if (!cfg.enabled || !cfg.wechatFacePayEnabled || !cfg.hasWeChatPassword()) {
            return;
        }
        if (!keyboard.isAttachedToWindow()) return;

        Activity activity = findActivity(keyboard.getContext());
        if (activity == null) {
            activity = findActivity(editText.getContext());
        }
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        // 严禁在修改/重置/忘记/设置密码页自动填入旧密码
        String actName = activity.getClass().getName();
        if (WeChatPayGuard.isExcludedSetupPasswordActivity(actName)) {
            return;
        }
        // 已通过 TenpaySecureEditText(EditState.PASSWORD) 校验，同时要求同窗具备完整 tenpay_keyboard_0..9
        if (!hasAllTenpayDigitKeys(keyboard)) {
            return;
        }

        // 强检当前已输入密码长度 == 0（必须走 getInputLength()，防与已有输入或旧 BioPay 冲突）
        if (getSecureInputLength(editText) != 0) {
            return;
        }

        // 单窗防重入去重（本支付窗未关闭前绝不重复弹窗；窗口真正 detach 关闭时释放供下笔支付使用）
        final int windowToken = System.identityHashCode(keyboard);
        if (!GUARD.tryAcquireWindowToken(windowToken)) {
            return;
        }
        keyboard.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                GUARD.releaseWindowToken(windowToken);
            }
        });

        launchFaceBiometricPrompt(activity, keyboard, editText, cfg.wechatPwdEnvelope);
    }

    @SuppressLint("MissingPermission") // 运行于 com.tencent.mm 进程，复用宿主微信的 USE_BIOMETRIC 权限；本模块保持 0 权限
    private static void launchFaceBiometricPrompt(final Activity activity,
                                                  final View keyboard,
                                                  final EditText editText,
                                                  final String pwdEnvelope) {
        final CancellationSignal cancelSignal = new CancellationSignal();
        final AtomicBoolean finished = new AtomicBoolean(false);

        // 暂设键盘 INVISIBLE（保留布局尺寸防界面跳动，同时防止面部扫描期间误触按键）
        final int originalVisibility = keyboard.getVisibility();
        keyboard.setVisibility(View.INVISIBLE);

        final Runnable restoreKeyboard = () -> {
            if (keyboard.isAttachedToWindow()) {
                keyboard.setVisibility(originalVisibility == View.GONE ? View.VISIBLE : originalVisibility);
            }
        };

        final Runnable timeoutGuard = () -> {
            if (finished.compareAndSet(false, true)) {
                try {
                    cancelSignal.cancel();
                } catch (Throwable ignored) {
                }
                restoreKeyboard.run();
            }
        };

        // 窗口销毁/返回键离开支付窗时，立即取消认证释放前摄
        final View.OnAttachStateChangeListener detachGuard = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                MAIN.removeCallbacks(timeoutGuard);
                if (finished.compareAndSet(false, true)) {
                    try {
                        cancelSignal.cancel();
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
        keyboard.addOnAttachStateChangeListener(detachGuard);
        MAIN.postDelayed(timeoutGuard, AuthConstants.SILENT_FACE_SCAN_TIMEOUT_MS + 500L);

        try {
            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity)
                    .setTitle(AuthConstants.WECHAT_FACE_PAY_PROMPT_TITLE)
                    .setConfirmationRequired(false)
                    .setNegativeButton(AuthConstants.WECHAT_FACE_PAY_NEGATIVE_TEXT, MAIN_EXECUTOR,
                            (dialog, which) -> {
                                MAIN.removeCallbacks(timeoutGuard);
                                keyboard.removeOnAttachStateChangeListener(detachGuard);
                                if (finished.compareAndSet(false, true)) {
                                    restoreKeyboard.run();
                                }
                            });

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK);
            }

            BiometricPrompt prompt = builder.build();
            prompt.authenticate(cancelSignal, MAIN_EXECUTOR, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    MAIN.removeCallbacks(timeoutGuard);
                    keyboard.removeOnAttachStateChangeListener(detachGuard);
                    if (!finished.compareAndSet(false, true)) return;
                    fillPasswordWithHumanTiming(activity, keyboard, editText, pwdEnvelope, restoreKeyboard);
                }

                @Override
                public void onAuthenticationError(int errorCode, CharSequence errString) {
                    MAIN.removeCallbacks(timeoutGuard);
                    keyboard.removeOnAttachStateChangeListener(detachGuard);
                    if (!finished.compareAndSet(false, true)) return;
                    restoreKeyboard.run();
                }

                @Override
                public void onAuthenticationFailed() {
                    // 静默模式下 SystemUI 会在 550ms 后以 reason=2 触发 onAuthenticationError / NegativeButton 恢复手输
                }
            });
        } catch (Throwable t) {
            MAIN.removeCallbacks(timeoutGuard);
            keyboard.removeOnAttachStateChangeListener(detachGuard);
            if (finished.compareAndSet(false, true)) {
                restoreKeyboard.run();
            }
        }
    }

    /**
     * 解密 6 位数字密码，并以 55~110ms 拟人化随机间隔依次触发 tenpay_keyboard_0..9，
     * 完毕或中途任何退出时立即 Arrays.fill 擦除内存中的 char[] 密码。
     */
    private static void fillPasswordWithHumanTiming(final Activity activity,
                                                    final View keyboard,
                                                    final EditText editText,
                                                    final String pwdEnvelope,
                                                    final Runnable restoreKeyboard) {
        final char[] pin = PasswordVault.decrypt(pwdEnvelope);
        if (pin == null || pin.length != PasswordVault.PIN_LENGTH) {
            PasswordVault.wipe(pin);
            restoreKeyboard.run();
            return;
        }

        // 填入前再次强检当前密码框为空，防与任何残留输入叠加出错
        if (activity.isFinishing() || activity.isDestroyed()
                || !keyboard.isAttachedToWindow()
                || getSecureInputLength(editText) != 0) {
            PasswordVault.wipe(pin);
            restoreKeyboard.run();
            return;
        }

        final View[] keyViews = new View[PasswordVault.PIN_LENGTH];
        for (int i = 0; i < PasswordVault.PIN_LENGTH; i++) {
            View kv = findDigitKeyView(keyboard, pin[i]);
            if (kv == null) {
                PasswordVault.wipe(pin);
                restoreKeyboard.run();
                return;
            }
            keyViews[i] = kv;
        }
        // 按键引用已定位完毕，立刻擦除内存中的明文 char[] 密码！
        PasswordVault.wipe(pin);

        final int[] delays = WeChatPayGuard.generateHumanKeyDelays(PasswordVault.PIN_LENGTH);
        dispatchNextKeyStep(activity, keyboard, keyViews, delays, 0, restoreKeyboard);
    }

    private static void dispatchNextKeyStep(final Activity activity,
                                            final View keyboard,
                                            final View[] keyViews,
                                            final int[] delays,
                                            final int index,
                                            final Runnable restoreKeyboard) {
        if (index >= keyViews.length) {
            for (int i = 0; i < keyViews.length; i++) {
                keyViews[i] = null;
            }
            // 防死锁兜底：正常付款 <900ms 窗口已 detach 不会闪出键盘；
            // 若用户录错支付密码/余额不足退回同一弹窗，900ms 后自动恢复键盘 VISIBLE 供手输。
            MAIN.postDelayed(restoreKeyboard, 900L);
            return;
        }
        MAIN.postDelayed(() -> {
            if (activity.isFinishing() || activity.isDestroyed() || !keyboard.isAttachedToWindow()) {
                for (int i = 0; i < keyViews.length; i++) {
                    keyViews[i] = null;
                }
                return;
            }
            try {
                View key = keyViews[index];
                keyViews[index] = null;
                if (key != null) {
                    key.performClick();
                }
                dispatchNextKeyStep(activity, keyboard, keyViews, delays, index + 1, restoreKeyboard);
            } catch (Throwable ignored) {
                for (int i = 0; i < keyViews.length; i++) {
                    keyViews[i] = null;
                }
                restoreKeyboard.run();
            }
        }, delays[index]);
    }

    // ───────────────────── 微信 8.0.79 Tenpay 精确反射辅助（#61 实证） ─────────────────────

    private static boolean isTenpayPasswordEditText(EditText editText) {
        if (editText == null) return false;
        if (!SECURE_EDIT_CLASS.equals(editText.getClass().getName())) {
            return false;
        }
        try {
            Method getEditState = editText.getClass().getMethod("getEditState");
            Object state = getEditState.invoke(editText);
            return state instanceof Enum && "PASSWORD".equals(((Enum<?>) state).name());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int getSecureInputLength(EditText editText) {
        if (editText == null) return -1;
        try {
            Method getLen = editText.getClass().getMethod("getInputLength");
            Object v = getLen.invoke(editText);
            if (v instanceof Integer) {
                return (Integer) v;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static boolean hasAllTenpayDigitKeys(View keyboard) {
        for (char d = '0'; d <= '9'; d++) {
            if (findDigitKeyView(keyboard, d) == null) {
                return false;
            }
        }
        return true;
    }

    private static View findDigitKeyView(View keyboard, char digit) {
        if (keyboard == null || digit < '0' || digit > '9') return null;
        String keyIdName = "tenpay_keyboard_" + digit;

        // 1. 首选 MyKeyboardWindow.getViewWithId(View, String)
        try {
            Method m = keyboard.getClass().getMethod("getViewWithId", View.class, String.class);
            Object v = m.invoke(keyboard, keyboard, keyIdName);
            if (v instanceof View) return (View) v;
        } catch (Throwable ignored) {
        }

        // 2. 次选私有字段 mKey0..mKey9
        try {
            Field f = keyboard.getClass().getDeclaredField("mKey" + digit);
            f.setAccessible(true);
            Object v = f.get(keyboard);
            if (v instanceof View) return (View) v;
        } catch (Throwable ignored) {
        }

        // 3. 兜底 getId(String) + findViewById
        try {
            Method getId = keyboard.getClass().getMethod("getId", String.class);
            Object idObj = getId.invoke(keyboard, keyIdName);
            if (idObj instanceof Integer && (Integer) idObj != 0) {
                return keyboard.findViewById((Integer) idObj);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Activity findActivity(Context ctx) {
        Context cur = ctx;
        int guard = 0;
        while (cur instanceof ContextWrapper && guard++ < 8) {
            if (cur instanceof Activity) return (Activity) cur;
            cur = ((ContextWrapper) cur).getBaseContext();
        }
        return cur instanceof Activity ? (Activity) cur : null;
    }

    private static String readProcessName() {
        try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline")) {
            byte[] buf = new byte[128];
            int n = in.read(buf);
            if (n <= 0) return null;
            int end = 0;
            while (end < n && buf[end] != 0) end++;
            return new String(buf, 0, end, java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static FacePayConfig readFreshConfig() {
        SharedPreferences sp = sRemotePrefs;
        if (sp != null) {
            FacePayConfig fresh = readConfigSafe(sp);
            sConfig = fresh;
            return fresh;
        }
        return sConfig;
    }

    /** 微信进程轻量直读，不引用 ConfigStore/UI 类，保持极简依赖。 */
    private static FacePayConfig readConfigSafe(SharedPreferences sp) {
        if (sp == null) return FacePayConfig.defaults();
        try {
            FacePayConfig def = FacePayConfig.defaults();
            boolean enabled = sp.getBoolean(FacePayConfig.KEY_ENABLED, def.enabled);
            boolean wxEnabled = sp.getBoolean(FacePayConfig.KEY_WECHAT_FACE_PAY_ENABLED, false);
            String env = sp.getString(FacePayConfig.KEY_WECHAT_PWD_ENVELOPE, "");
            return def.withEnabled(enabled)
                    .withWechatFacePayEnabled(wxEnabled)
                    .withWechatPwdEnvelope(env);
        } catch (Throwable ignored) {
            return FacePayConfig.defaults();
        }
    }
}
