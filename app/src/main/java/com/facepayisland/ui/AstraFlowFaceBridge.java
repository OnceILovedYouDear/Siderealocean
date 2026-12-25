package com.facepayisland.ui;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.SingleClassDexInspector;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 同进程星流（AstraFlow）原生人脸动画桥接器（按 #34 / #35 字节码实证实现）。
 *
 * 定位链（零脆弱短名依赖）：
 * 1. 一级入口：System.getProperty("com.astraisland.runtime.astraflow.active.v1") == "true"
 *    + System.getProperties().get("com.astraisland.windowMotionView") 拿根 View；
 *    二级备份：WindowManagerGlobal.getInstance() 按窗口标题 "AstraIsland" 定位。
 * 2. 遍历根 View 子树按公开未混淆方法 getFaceLookProvider() 命中 Ltv1，
 *    从返回的 Kotlin 函数引用父类字段 0ms 拿到 faceCtrlClass（v2.3.1.4 为 by0）。
 * 3. 双通道绑定：
 *    - 快速通道（versionCode == 2030104 且类名 by0）：校验全部精确签名直接绑定；
 *    - 跨版本自适应通道：静态反射 + SingleClassDexInspector 仅解析该单类 class_def（<2ms 缓存）。
 *
 * 并发与生命周期铁律：
 * - 发起前主线程校验 !keyguardManager.isKeyguardLocked() && !isAstraKeyguardShowing()
 *   && 星流无活跃锁屏人脸会话，锁屏态 100% 让路；
 * - 维护 ourSessionActive 归属标志，绝不误杀星流锁屏人脸；
 * - 仅当 displayModeField == CARD_THEN_CAPSULE 时按次临时置 CARD_ONLY（尊重 CAPSULE_ONLY）；
 * - SUCCESS 播 IOIlI() 后自调度 1200ms 复位（严禁调 lI_I()），且 SUCCESS 期间绝不调 Ol1_(5)。
 */
public final class AstraFlowFaceBridge {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayAstraBridge" : "System";

    public enum ResolveMode {
        UNAVAILABLE,
        NATIVE_ASTRAFLOW_V2314,
        NATIVE_ASTRAFLOW_DYNAMIC
    }

    public enum StartOutcome {
        STARTED_V2314,
        STARTED_DYNAMIC,
        /** 当前处于锁屏态或星流正在运行自有锁屏人脸：100% 让路，不降级覆盖锁屏。 */
        YIELD_TO_KEYGUARD,
        /** 星流未安装/未启用/被游戏模式拦截/反射失败等：无缝降级自绘 Overlay。 */
        FALLBACK_OVERLAY
    }

    static final class Binding {
        final ResolveMode mode;
        final Class<?> faceCtrlClass;
        final Method startDetectingMethod; // (boolean) -> void
        final Method onSuccessMethod;      // () -> void
        final Method onFailedMethod;       // () -> void
        final Method cancelMethod;         // (Integer) -> void
        final Method isDisabledMethod;     // () -> boolean (optional)
        final Method isPrefEnabledMethod;  // () -> boolean (optional)
        final Field displayModeField;      // Enum (CARD_ONLY / CARD_THEN_CAPSULE) (optional)
        final Field handleField;           // volatile long I1OO_ (optional)
        final Field activeFlagField;       // volatile boolean I1lOo (optional)
        final Field resultStateField;      // Enum IooO0 (optional)
        final Field schedulerField;        // volatile l0OIO (optional)
        final Field keyguardProviderField; // IIOO1 Function0<Boolean> (optional)
        final Field lookProviderField;     // volatile k71 IOIlI (optional, v0.2.1 Proxy)
        final Field lookDisplayModeField;  // ax0.lOo1o mv0 (optional, v0.2.1 Proxy)

        Binding(ResolveMode mode, Class<?> faceCtrlClass,
                Method startDetectingMethod, Method onSuccessMethod,
                Method onFailedMethod, Method cancelMethod,
                Method isDisabledMethod, Method isPrefEnabledMethod,
                Field displayModeField, Field handleField,
                Field activeFlagField, Field resultStateField,
                Field schedulerField, Field keyguardProviderField) {
            this(mode, faceCtrlClass, startDetectingMethod, onSuccessMethod, onFailedMethod,
                    cancelMethod, isDisabledMethod, isPrefEnabledMethod, displayModeField,
                    handleField, activeFlagField, resultStateField, schedulerField,
                    keyguardProviderField, null, null);
        }

        Binding(ResolveMode mode, Class<?> faceCtrlClass,
                Method startDetectingMethod, Method onSuccessMethod,
                Method onFailedMethod, Method cancelMethod,
                Method isDisabledMethod, Method isPrefEnabledMethod,
                Field displayModeField, Field handleField,
                Field activeFlagField, Field resultStateField,
                Field schedulerField, Field keyguardProviderField,
                Field lookProviderField, Field lookDisplayModeField) {
            this.mode = mode;
            this.faceCtrlClass = faceCtrlClass;
            this.startDetectingMethod = startDetectingMethod;
            this.onSuccessMethod = onSuccessMethod;
            this.onFailedMethod = onFailedMethod;
            this.cancelMethod = cancelMethod;
            this.isDisabledMethod = isDisabledMethod;
            this.isPrefEnabledMethod = isPrefEnabledMethod;
            this.displayModeField = displayModeField;
            this.handleField = handleField;
            this.activeFlagField = activeFlagField;
            this.resultStateField = resultStateField;
            this.schedulerField = schedulerField;
            this.keyguardProviderField = keyguardProviderField;
            this.lookProviderField = lookProviderField;
            this.lookDisplayModeField = lookDisplayModeField;
        }
    }

    private final Context appContext;
    private final KeyguardManager keyguardManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Binding cachedBinding;
    private String cachedApkStamp;

    // 归属与生命周期保护（仅在主线程读写）
    private boolean ourSessionActive = false;
    private long ourSessionId = -1L;
    private boolean inSuccessOutro = false;
    private Runnable autoResetRunnable;

    public AstraFlowFaceBridge(Context systemUiContext) {
        this.appContext = systemUiContext.getApplicationContext() != null
                ? systemUiContext.getApplicationContext() : systemUiContext;
        this.keyguardManager = (KeyguardManager) this.appContext.getSystemService(Context.KEYGUARD_SERVICE);
    }

    public boolean isOurSessionActive(long sessionId) {
        return ourSessionActive && (sessionId < 0L || sessionId == ourSessionId);
    }

    public boolean isInSuccessOutro() {
        return inSuccessOutro;
    }

    /**
     * 主线程尝试开启星流原生人脸扫描会话（含重试时强开新会话）。
     *
     * @param sessionId 当前会话 ID
     * @param isRetry   是否为同一会话重试（允许重开自己已持有的会话）
     */
    public StartOutcome startDetectingOnMain(long sessionId, boolean isRetry) {
        // 1. 锁屏优先红线：系统锁屏态 100% 让路
        if (isSystemKeyguardLocked()) {
            releaseOwnershipOnly();
            return StartOutcome.YIELD_TO_KEYGUARD;
        }

        Binding b = resolveBinding();
        if (b == null) {
            return StartOutcome.FALLBACK_OVERLAY;
        }

        try {
            // 2. 星流自身锁屏判定双保险
            if (isAstraKeyguardShowing(b)) {
                releaseOwnershipOnly();
                return StartOutcome.YIELD_TO_KEYGUARD;
            }

            // 3. 星流人脸解锁岛开关 & 调度器检查
            if (isAstraFaceDisabled(b)) {
                Log.d(TAG, "AstraFlow face island disabled or scheduler null -> FALLBACK_OVERLAY");
                return StartOutcome.FALLBACK_OVERLAY;
            }

            // 4. 并发互斥：仅当非本模块自有会话且星流正在运行自有锁屏人脸会话时避让降级；
            // 本模块自有会话（同会话重试或触发源 A 抢占触发源 B）允许由 lOo1o(true) 无缝接管
            if (shouldYieldToBusyAstraSession(ourSessionActive, isAstraFaceSessionBusy(b))) {
                Log.d(TAG, "AstraFlow foreign session busy -> FALLBACK_OVERLAY");
                return StartOutcome.FALLBACK_OVERLAY;
            }

            cancelAutoReset();

            // 5. 主线程 <1ms Proxy 拦截 Lby0.IOIlI 临时切 CARD_ONLY 调用 lOo1o(true)，
            //    确保即使星流锁屏设为 capsule_only，支付场景也必展 FACE_CARD 大卡片，
            //    且 finally 严格双还原（零配置污染、零锁屏副作用）
            invokeStartWithCardOnlyProxy(b);

            // 6. 校验 native 句柄（I1OO_ != 0L），为 0 说明被星流游戏模式/未激活拦截，立刻降级自绘
            if (b.handleField != null) {
                long handle = b.handleField.getLong(null);
                if (handle == 0L) {
                    Log.d(TAG, "AstraFlow handle == 0 after lOo1o(true) -> FALLBACK_OVERLAY");
                    releaseOwnershipOnly();
                    return StartOutcome.FALLBACK_OVERLAY;
                }
            }

            // 7. 兜底保护：若代理未绑定但原模式为 CARD_THEN_CAPSULE，仍切 CARD_ONLY 消除锁头胶囊
            maybeSwitchCardOnlyForThisSession(b);

            ourSessionActive = true;
            ourSessionId = sessionId;
            inSuccessOutro = false;

            Log.d(TAG, "Started via " + b.mode + " sid=" + sessionId + " retry=" + isRetry);
            return b.mode == ResolveMode.NATIVE_ASTRAFLOW_V2314
                    ? StartOutcome.STARTED_V2314
                    : StartOutcome.STARTED_DYNAMIC;
        } catch (Throwable t) {
            Log.w(TAG, "AstraFlow startDetecting failed -> FALLBACK_OVERLAY: " + t.getMessage());
            releaseOwnershipOnly();
            return StartOutcome.FALLBACK_OVERLAY;
        }
    }

    /** 主线程触发星流绿色对勾成功动画 IOIlI()，并自调度 1200ms 复位回调（严禁调 lI_I()）。 */
    public boolean playSuccessOnMain(long sessionId, Runnable onAutoReset) {
        if (!ourSessionActive || ourSessionId != sessionId) return false;
        Binding b = cachedBinding;
        if (b == null) {
            releaseOwnershipOnly();
            return false;
        }
        try {
            cancelAutoReset();
            inSuccessOutro = true;
            b.onSuccessMethod.invoke(null);
            Log.d(TAG, "AstraFlow IOIlI() success triggered, sid=" + sessionId);

            // 星流播完 670+240ms 会自行收起，1200ms 后仅复位本模块归属与状态机，严禁再调 lI_I()
            autoResetRunnable = () -> {
                autoResetRunnable = null;
                if (ourSessionId == sessionId) {
                    ourSessionActive = false;
                    ourSessionId = -1L;
                    inSuccessOutro = false;
                }
                if (onAutoReset != null) {
                    onAutoReset.run();
                }
            };
            mainHandler.postDelayed(autoResetRunnable, AuthConstants.ASTRA_BRIDGE_SUCCESS_RESET_MS);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AstraFlow playSuccess failed: " + t.getMessage());
            releaseOwnershipOnly();
            return false;
        }
    }

    /** 主线程触发星流可重试失败抖动 l0OIO()（后续重试须再次走 startDetectingOnMain(true)）。 */
    public boolean playFailRetryableOnMain(long sessionId) {
        if (!ourSessionActive || ourSessionId != sessionId || inSuccessOutro) return false;
        Binding b = cachedBinding;
        if (b == null) return false;
        try {
            b.onFailedMethod.invoke(null);
            Log.d(TAG, "AstraFlow l0OIO() fail-retryable triggered, sid=" + sessionId);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AstraFlow playFailRetryable failed: " + t.getMessage());
            return false;
        }
    }

    /** 主线程触发星流 Lockout 失败抖动退场 l0OIO()，自调度 900ms 复位回调。 */
    public boolean playShakeThenDismissOnMain(long sessionId, Runnable onAutoReset) {
        if (!ourSessionActive || ourSessionId != sessionId || inSuccessOutro) return false;
        Binding b = cachedBinding;
        if (b == null) {
            releaseOwnershipOnly();
            return false;
        }
        try {
            cancelAutoReset();
            b.onFailedMethod.invoke(null);
            autoResetRunnable = () -> {
                autoResetRunnable = null;
                if (ourSessionId == sessionId) {
                    ourSessionActive = false;
                    ourSessionId = -1L;
                    inSuccessOutro = false;
                }
                if (onAutoReset != null) {
                    onAutoReset.run();
                }
            };
            mainHandler.postDelayed(autoResetRunnable, AuthConstants.ASTRA_BRIDGE_FAIL_DISMISS_RESET_MS);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AstraFlow playShakeThenDismiss failed: " + t.getMessage());
            releaseOwnershipOnly();
            return false;
        }
    }

    /**
     * 主线程优雅收起当前由本模块开启的星流人脸会话（调 Ol1_(Integer.valueOf(5))）。
     * SUCCESS 收尾期严禁调用，防止砍断星流绿色对勾！
     */
    public boolean cancelGracefulOnMain(long sessionId) {
        if (!ourSessionActive || (sessionId >= 0L && ourSessionId != sessionId)) {
            return false;
        }
        if (inSuccessOutro) {
            // 保护红线：SUCCESS 期间绝不调 Ol1_(5) 砍断星流对勾
            return false;
        }
        cancelAutoReset();
        ourSessionActive = false;
        ourSessionId = -1L;
        inSuccessOutro = false;

        Binding b = cachedBinding;
        if (b == null) return false;
        try {
            b.cancelMethod.invoke(null, AuthConstants.ASTRA_BRIDGE_CANCEL_CODE);
            Log.d(TAG, "AstraFlow Ol1_(5) graceful cancel, sid=" + sessionId);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AstraFlow cancelGraceful failed: " + t.getMessage());
            return false;
        }
    }

    /** 收到锁屏或息屏时立刻放弃归属权（绝不调 Ol1_(5) / lI_I() 误杀星流原生锁屏人脸）。 */
    public void onKeyguardOrScreenOffOnMain() {
        releaseOwnershipOnly();
    }

    /** 仅释放本模块状态标记与内部定时器，不操作星流会话。 */
    public void releaseOwnershipOnly() {
        cancelAutoReset();
        ourSessionActive = false;
        ourSessionId = -1L;
        inSuccessOutro = false;
    }

    private void cancelAutoReset() {
        if (autoResetRunnable != null) {
            mainHandler.removeCallbacks(autoResetRunnable);
            autoResetRunnable = null;
        }
    }

    // ───────────────────── 定位链与双通道绑定 ─────────────────────

    private Binding resolveBinding() {
        try {
            PackageInfo pi = getAstraPackageInfo();
            if (pi == null || pi.applicationInfo == null) {
                cachedBinding = null;
                return null;
            }
            long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            String sourceDir = pi.applicationInfo.sourceDir;
            long lastMod = sourceDir != null ? new File(sourceDir).lastModified() : 0L;
            String stamp = versionCode + ":" + lastMod;

            if (cachedBinding != null && stamp.equals(cachedApkStamp)) {
                return cachedBinding;
            }

            // 步骤 1：定位 AstraIsland 根 View（一级进程属性 + 二级 WindowManagerGlobal 备份）
            View rootView = locateAstraRootView();
            if (rootView == null) {
                return null;
            }

            // 步骤 2：零混淆导航 rootView -> Ltv1 (getFaceLookProvider) -> faceCtrlClass
            Class<?> faceCtrlClass = locateFaceControllerClass(rootView);
            if (faceCtrlClass == null) {
                Log.w(TAG, "Failed to locate AstraFlow faceCtrlClass from rootView");
                return null;
            }

            // 步骤 3A：快速验证通道（v2.3.1.4 / versionCode == 2030104）
            Binding bound = null;
            if (versionCode == AuthConstants.ASTRA_VERSION_CODE_V2314) {
                bound = tryBindV2314FastPath(faceCtrlClass);
            }

            // 步骤 3B：跨版本自适应通道（反射 + 单类 DEX 常量解析）
            if (bound == null) {
                bound = tryBindDynamicCrossVersion(faceCtrlClass, sourceDir);
            }

            if (bound != null) {
                cachedBinding = bound;
                cachedApkStamp = stamp;
                Log.d(TAG, "AstraFlowFaceBridge bound: mode=" + bound.mode
                        + " cls=" + faceCtrlClass.getName() + " vc=" + versionCode);
            }
            return bound;
        } catch (Throwable t) {
            Log.w(TAG, "resolveBinding failed: " + t.getMessage());
            return null;
        }
    }

    private PackageInfo getAstraPackageInfo() {
        try {
            PackageManager pm = appContext.getPackageManager();
            return pm != null ? pm.getPackageInfo(AuthConstants.ASTRA_PACKAGE_NAME, 0) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 一级入口：系统进程属性；二级备份：WindowManagerGlobal 匹配 "AstraIsland"。 */
    private static View locateAstraRootView() {
        try {
            String active = System.getProperty(AuthConstants.ASTRA_PROP_ACTIVE);
            if ("true".equalsIgnoreCase(active)) {
                Object refObj = System.getProperties().get(AuthConstants.ASTRA_PROP_WINDOW_VIEW);
                if (refObj instanceof WeakReference) {
                    Object v = ((WeakReference<?>) refObj).get();
                    if (v instanceof View) return (View) v;
                } else if (refObj instanceof View) {
                    return (View) refObj;
                }
            }
        } catch (Throwable ignored) {
        }

        // 二级备份：WindowManagerGlobal 按窗口标题 "AstraIsland" 定位
        try {
            Class<?> wmgCls = Class.forName("android.view.WindowManagerGlobal");
            Method getInst = wmgCls.getDeclaredMethod("getInstance");
            getInst.setAccessible(true);
            Object wmg = getInst.invoke(null);
            if (wmg == null) return null;

            Field viewsField = wmgCls.getDeclaredField("mViews");
            Field paramsField = wmgCls.getDeclaredField("mParams");
            viewsField.setAccessible(true);
            paramsField.setAccessible(true);

            Object viewsObj = viewsField.get(wmg);
            Object paramsObj = paramsField.get(wmg);
            if (!(viewsObj instanceof List) || !(paramsObj instanceof List)) return null;

            List<?> views = (List<?>) viewsObj;
            List<?> params = (List<?>) paramsObj;
            int n = Math.min(views.size(), params.size());
            for (int i = 0; i < n; i++) {
                Object p = params.get(i);
                Object v = views.get(i);
                if (p instanceof WindowManager.LayoutParams && v instanceof View) {
                    CharSequence title = ((WindowManager.LayoutParams) p).getTitle();
                    if (title != null && AuthConstants.ASTRA_ISLAND_WINDOW_TITLE.equals(title.toString())) {
                        return (View) v;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Class<?> locateFaceControllerClass(View rootView) {
        View tv1 = findViewWithMethod(rootView, "getFaceLookProvider", 4);
        if (tv1 == null) return null;
        try {
            Method getter = tv1.getClass().getMethod("getFaceLookProvider");
            Object funcRef = getter.invoke(tv1);
            if (funcRef == null) return null;

            // 沿 Kotlin CallableReference 父类链扫描 Class<?> owner 字段（首选）与 Object receiver 字段
            Class<?> candidateFromReceiver = null;
            Class<?> c = funcRef.getClass();
            int guard = 0;
            while (c != null && c != Object.class && guard++ < 8) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        Object val = f.get(funcRef);
                        if (val instanceof Class) {
                            Class<?> cls = (Class<?>) val;
                            if (cls != Object.class && hasStaticIntegerCancelMethod(cls)) {
                                return cls;
                            }
                        } else if (val != null && !(val instanceof String)
                                && !(val instanceof Number) && !(val instanceof Boolean)) {
                            Class<?> cls = val.getClass();
                            if (hasStaticIntegerCancelMethod(cls)) {
                                candidateFromReceiver = cls;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
                c = c.getSuperclass();
            }
            return candidateFromReceiver;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static View findViewWithMethod(View v, String methodName, int maxDepth) {
        if (v == null || maxDepth < 0) return null;
        try {
            v.getClass().getMethod(methodName);
            return v;
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable ignored) {
        }
        if (v instanceof ViewGroup && maxDepth > 0) {
            ViewGroup vg = (ViewGroup) v;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                View hit = findViewWithMethod(vg.getChildAt(i), methodName, maxDepth - 1);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static boolean hasStaticIntegerCancelMethod(Class<?> cls) {
        try {
            return findUniqueStaticCancelMethod(cls) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 快速通道：星流 v2.3.1.4 (versionCode=2030104) 精确校验 by0 全部签名。 */
    static Binding tryBindV2314FastPath(Class<?> cls) {
        if (!"by0".equals(cls.getName())) return null;
        try {
            Method startM = cls.getDeclaredMethod("lOo1o", boolean.class);
            Method okM = cls.getDeclaredMethod("IOIlI");
            Method failM = cls.getDeclaredMethod("l0OIO");
            Method cancelM = cls.getDeclaredMethod("Ol1_", Integer.class);
            Method disabledM = cls.getDeclaredMethod("I1Ol0");
            Method prefEnabledM = cls.getDeclaredMethod("I1OO_");

            Field modeF = cls.getDeclaredField("Il_l1");
            Field handleF = cls.getDeclaredField("I1OO_");
            Field activeF = cls.getDeclaredField("I1lOo");
            Field resultF = cls.getDeclaredField("IooO0");
            Field schedF = cls.getDeclaredField("l0OIO");
            Field kgF = cls.getDeclaredField("IIOO1");

            if (!Modifier.isStatic(startM.getModifiers())
                    || !Modifier.isStatic(okM.getModifiers())
                    || !Modifier.isStatic(failM.getModifiers())
                    || !Modifier.isStatic(cancelM.getModifiers())
                    || handleF.getType() != long.class
                    || activeF.getType() != boolean.class
                    || !modeF.getType().isEnum()) {
                return null;
            }

            setAllAccessible(startM, okM, failM, cancelM, disabledM, prefEnabledM);
            setAllAccessible(modeF, handleF, activeF, resultF, schedF, kgF);

            Field[] lookPair = resolveLookProviderAndModeField(cls, modeF);
            Field lookProviderF = lookPair != null ? lookPair[0] : null;
            Field lookModeF = lookPair != null ? lookPair[1] : null;
            setAllAccessible(lookProviderF, lookModeF);

            return new Binding(
                    ResolveMode.NATIVE_ASTRAFLOW_V2314, cls,
                    startM, okM, failM, cancelM, disabledM, prefEnabledM,
                    modeF, handleF, activeF, resultF, schedF, kgF,
                    lookProviderF, lookModeF
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 跨版本自适应通道：零短名硬编码，仅解析 faceCtrlClass 单类 DEX 常量。 */
    private static Binding tryBindDynamicCrossVersion(Class<?> cls, String apkPath) {
        if (apkPath == null) return null;
        Method cancelM = findUniqueStaticCancelMethod(cls);
        if (cancelM == null) return null;

        String descriptor = "L" + cls.getName().replace('.', '/') + ";";
        SingleClassDexInspector.AstraFaceBindingSpec spec = inspectApkSingleClass(apkPath, descriptor);
        if (spec == null || !spec.isCoreComplete()) {
            return null;
        }

        try {
            Method startM = cls.getDeclaredMethod(spec.startDetectingMethod, boolean.class);
            Method okM = cls.getDeclaredMethod(spec.onSuccessMethod);
            Method failM = cls.getDeclaredMethod(spec.onFailedMethod);
            Method prefEnabledM = spec.isPrefEnabledMethod != null
                    ? safeMethod(cls, spec.isPrefEnabledMethod) : null;
            Method disabledM = spec.isDisabledMethod != null
                    ? safeMethod(cls, spec.isDisabledMethod) : null;

            Field displayModeF = findDisplayModeEnumField(cls);
            Field resultStateF = findOtherEnumField(cls, displayModeF);
            Field handleF = spec.handleFieldName != null
                    ? safeStaticTypedField(cls, spec.handleFieldName, long.class) : null;
            Field keyguardF = findKeyguardProviderField(cls);

            Field[] lookPair = resolveLookProviderAndModeField(cls, displayModeF);
            Field lookProviderF = lookPair != null ? lookPair[0] : null;
            Field lookModeF = lookPair != null ? lookPair[1] : null;

            setAllAccessible(startM, okM, failM, cancelM, disabledM, prefEnabledM);
            setAllAccessible(displayModeF, handleF, resultStateF, keyguardF, lookProviderF, lookModeF);

            return new Binding(
                    ResolveMode.NATIVE_ASTRAFLOW_DYNAMIC, cls,
                    startM, okM, failM, cancelM, disabledM, prefEnabledM,
                    displayModeF, handleF, null, resultStateF, null, keyguardF,
                    lookProviderF, lookModeF
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static SingleClassDexInspector.AstraFaceBindingSpec inspectApkSingleClass(
            String apkPath, String targetDescriptor) {
        try (ZipFile zip = new ZipFile(apkPath)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (!name.startsWith("classes") || !name.endsWith(".dex")) continue;
                byte[] dexBytes = readAllBytes(zip.getInputStream(e));
                SingleClassDexInspector.AstraFaceBindingSpec spec =
                        SingleClassDexInspector.resolveAstraFaceSpec(dexBytes, targetDescriptor);
                if (spec != null) {
                    return spec;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static Method findUniqueStaticCancelMethod(Class<?> cls) {
        Method hit = null;
        for (Method m : cls.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers())) continue;
            if (m.getReturnType() != void.class) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 1 && p[0] == Integer.class) {
                if (hit != null) return null; // 不唯一则放弃
                hit = m;
            }
        }
        return hit;
    }

    static Field findDisplayModeEnumField(Class<?> cls) {
        for (Field f : cls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || !f.getType().isEnum()) continue;
            Object[] constants = f.getType().getEnumConstants();
            if (constants == null) continue;
            boolean hasCardOnly = false;
            boolean hasCardThenCapsule = false;
            for (Object c : constants) {
                String n = ((Enum<?>) c).name();
                if ("CARD_ONLY".equals(n)) hasCardOnly = true;
                if ("CARD_THEN_CAPSULE".equals(n)) hasCardThenCapsule = true;
            }
            if (hasCardOnly && hasCardThenCapsule) {
                return f;
            }
        }
        return null;
    }

    private static Field findOtherEnumField(Class<?> cls, Field exclude) {
        for (Field f : cls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || !f.getType().isEnum()) continue;
            if (exclude != null && f.getName().equals(exclude.getName())) continue;
            return f;
        }
        return null;
    }

    static Field findKeyguardProviderField(Class<?> cls) {
        for (Field f : cls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            try {
                f.setAccessible(true);
                Object obj = f.get(null);
                if (obj == null) continue;
                if (objectContainsStringFieldMatching(obj, "isKeyguardShowing")) {
                    return f;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean objectContainsStringFieldMatching(Object obj, String needle) {
        Class<?> c = obj.getClass();
        int guard = 0;
        while (c != null && c != Object.class && guard++ < 6) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v instanceof String && ((String) v).contains(needle)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }

    // ───────────────────── 运行期门控辅助 ─────────────────────

    private boolean isSystemKeyguardLocked() {
        try {
            return keyguardManager != null && keyguardManager.isKeyguardLocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 调用星流 IIOO1 (Kotlin Function0<Boolean>)，不依赖混淆方法名 Il_l0。 */
    static boolean isAstraKeyguardShowing(Binding b) {
        if (b.keyguardProviderField == null) return false;
        try {
            Object provider = b.keyguardProviderField.get(null);
            if (provider == null) return false;
            Method invoker = findFunction0Invoker(provider.getClass());
            if (invoker == null) return false;
            Object ret = invoker.invoke(provider);
            return Boolean.TRUE.equals(ret);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static Method findFunction0Invoker(Class<?> cls) {
        // 优先从实现的单方法函数式接口（如 Lk71）拿唯一无参 () -> Object 虚方法
        for (Class<?> iface : cls.getInterfaces()) {
            Method[] ms = iface.getDeclaredMethods();
            if (ms.length == 1 && ms[0].getParameterCount() == 0
                    && ms[0].getReturnType() == Object.class) {
                ms[0].setAccessible(true);
                return ms[0];
            }
        }
        // 退回查具体类声明的唯一 public 无参 () -> Object 非 Object 方法
        for (Method m : cls.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers())
                    && Modifier.isPublic(m.getModifiers())
                    && m.getParameterCount() == 0
                    && m.getReturnType() == Object.class) {
                String n = m.getName();
                if (!"toString".equals(n) && !"clone".equals(n)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    static boolean isAstraFaceDisabled(Binding b) {
        try {
            if (b.schedulerField != null && b.schedulerField.get(null) == null) {
                return true;
            }
            if (b.isDisabledMethod != null) {
                Object res = b.isDisabledMethod.invoke(null);
                if (Boolean.TRUE.equals(res)) return true;
            } else if (b.isPrefEnabledMethod != null) {
                Object res = b.isPrefEnabledMethod.invoke(null);
                if (Boolean.FALSE.equals(res)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean shouldYieldToBusyAstraSession(boolean ourSessionActive, boolean astraSessionBusy) {
        return !ourSessionActive && astraSessionBusy;
    }

    static boolean isAstraFaceSessionBusy(Binding b) {
        try {
            boolean flagBusy = b.activeFlagField != null && b.activeFlagField.getBoolean(null);
            boolean resultBusy = b.resultStateField != null && b.resultStateField.get(null) != null;
            return flagBusy || resultBusy;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 跨版本零短名定位 Lby0.IOIlI（static && !final 单方法 () -> Object 接口字段）
     * 与 Lax0.lOo1o（返回对象上唯一类型等于 displayModeField.getType() 的非静态字段）。
     */
    static Field[] resolveLookProviderAndModeField(Class<?> faceCtrlClass, Field displayModeField) {
        if (faceCtrlClass == null || displayModeField == null || !displayModeField.getType().isEnum()) {
            return null;
        }
        Class<?> enumType = displayModeField.getType();
        for (Field f : faceCtrlClass.getDeclaredFields()) {
            int mod = f.getModifiers();
            if (!Modifier.isStatic(mod) || Modifier.isFinal(mod)) continue;
            Class<?> fType = f.getType();
            if (!fType.isInterface()) continue;
            Method[] ifaceMethods = fType.getDeclaredMethods();
            if (ifaceMethods.length != 1) continue;
            Method m = ifaceMethods[0];
            if (m.getParameterCount() != 0 || m.getReturnType() != Object.class) continue;

            try {
                f.setAccessible(true);
                Object origProvider = f.get(null);
                if (origProvider == null) continue;
                m.setAccessible(true);
                Object lookObj = m.invoke(origProvider);
                if (lookObj == null) continue;

                Field uniqueModeField = findUniqueInstanceFieldOfType(lookObj.getClass(), enumType);
                if (uniqueModeField != null) {
                    uniqueModeField.setAccessible(true);
                    return new Field[]{f, uniqueModeField};
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Field findUniqueInstanceFieldOfType(Class<?> cls, Class<?> targetType) {
        Field hit = null;
        Class<?> c = cls;
        int guard = 0;
        while (c != null && c != Object.class && guard++ < 6) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() == targetType) {
                    if (hit != null) return null; // 不唯一则放弃
                    hit = f;
                }
            }
            c = c.getSuperclass();
        }
        return hit;
    }

    /**
     * 主线程 Proxy 临时拦截 lookProviderField，将本次 lOo1o(true) 读取到的 FaceLook.displayMode
     * 临时置为 CARD_ONLY，并在 finally 严格双还原（provider + 全部修改过的 look 实例），
     * 零配置改动、零缓存漂移、零锁屏副作用。
     */
    static void invokeStartWithCardOnlyProxy(Binding b) throws Throwable {
        Object cardOnly = resolveCardOnlyEnum(b.displayModeField);
        if (b.lookProviderField == null
                || b.lookDisplayModeField == null
                || cardOnly == null) {
            invokeUnwrapping(b.startDetectingMethod, null, new Object[]{Boolean.TRUE});
            return;
        }

        final Object origProvider = b.lookProviderField.get(null);
        final Class<?> iface = b.lookProviderField.getType();
        if (origProvider == null || !iface.isInterface()) {
            invokeUnwrapping(b.startDetectingMethod, null, new Object[]{Boolean.TRUE});
            return;
        }

        final Field lookModeField = b.lookDisplayModeField;
        final List<Object[]> mutatedLooks = new ArrayList<>(2);
        Object proxy = Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return invokeUnwrapping(method, origProvider, args);
                    }
                    Object ret = invokeUnwrapping(method, origProvider, args);
                    if (ret != null && lookModeField.getDeclaringClass().isInstance(ret)) {
                        try {
                            Object curMode = lookModeField.get(ret);
                            if (curMode != null && curMode != cardOnly) {
                                lookModeField.set(ret, cardOnly);
                                mutatedLooks.add(new Object[]{ret, curMode});
                            }
                        } catch (Throwable ignored) {
                            // 极端情况下若拒绝反射写 final 字段，静默降级不崩溃
                        }
                    }
                    return ret;
                });

        boolean swapped = false;
        try {
            b.lookProviderField.set(null, proxy);
            swapped = true;
            invokeUnwrapping(b.startDetectingMethod, null, new Object[]{Boolean.TRUE});
        } finally {
            if (swapped) {
                try {
                    b.lookProviderField.set(null, origProvider);
                } catch (Throwable ignored) {
                }
            }
            for (int i = mutatedLooks.size() - 1; i >= 0; i--) {
                Object[] pair = mutatedLooks.get(i);
                try {
                    lookModeField.set(pair[0], pair[1]);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object resolveCardOnlyEnum(Field displayModeField) {
        if (displayModeField == null || !displayModeField.getType().isEnum()) return null;
        try {
            Class<? extends Enum> enumCls = (Class<? extends Enum>) displayModeField.getType();
            return Enum.valueOf(enumCls, "CARD_ONLY");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object invokeUnwrapping(Method method, Object target, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException ite) {
            Throwable cause = ite.getTargetException();
            throw cause != null ? cause : ite;
        }
    }

    /** 仅当本次会话显示模式为 CARD_THEN_CAPSULE 时临时切换为 CARD_ONLY（尊重 CAPSULE_ONLY）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void maybeSwitchCardOnlyForThisSession(Binding b) {
        if (b.displayModeField == null) return;
        try {
            Object cur = b.displayModeField.get(null);
            if (cur instanceof Enum && "CARD_THEN_CAPSULE".equals(((Enum<?>) cur).name())) {
                Class<? extends Enum> enumCls = (Class<? extends Enum>) b.displayModeField.getType();
                Object cardOnly = Enum.valueOf(enumCls, "CARD_ONLY");
                b.displayModeField.set(null, cardOnly);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Method safeMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            return cls.getDeclaredMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field safeStaticTypedField(Class<?> cls, String name, Class<?> type) {
        try {
            Field f = cls.getDeclaredField(name);
            return (Modifier.isStatic(f.getModifiers()) && f.getType() == type) ? f : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setAllAccessible(java.lang.reflect.AccessibleObject... objs) {
        for (java.lang.reflect.AccessibleObject o : objs) {
            if (o != null) {
                try {
                    o.setAccessible(true);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static byte[] readAllBytes(InputStream in) throws Exception {
        try (InputStream is = in; ByteArrayOutputStream bos = new ByteArrayOutputStream(65536)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}
