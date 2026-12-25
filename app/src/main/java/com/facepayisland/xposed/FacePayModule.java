package com.facepayisland.xposed;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import com.facepayisland.BuildConfig;
import com.facepayisland.app.ConfigStore;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.AuthStateMachine;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.core.SilentDialogPolicy;
import com.facepayisland.ui.CompositeFaceRenderer;
import com.facepayisland.ui.FaceRenderer;
import com.facepayisland.ui.OverlayController;
import com.facepayisland.wechat.WeChatFacePayEntry;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * FacePayIsland libxposed API 102 模块入口（v0.3.0）。
 *
 * 严格双进程分流纪律：
 * - com.android.systemui：
 *   1. 触发源 A（AuthController 6 方法 + AuthContainerView$BiometricCallback 回调）与
 *      触发源 B（CameraFaceMonitor 前摄+白名单双向交集），直驱星流原生 FACE_CARD 大卡片；
 *   2. 静默隐身系统底部原生弹窗（AuthContainerView.getLayoutParams 改 lp.alpha=0f / 去黑雾 / 1×1 透传）
 *      + 100% 封堵 UDFPS 屏下指纹光斑全部 3 处入口（onDialogAnimatedIn(false)、吞掉
 *      onStartDelayedFingerprintSensor & onStartFingerprintNow、永不调 onTryAgainPressed）
 *      + 失败/超时自动 AuthController.closeDialog(2, ...) 干净退回密码键盘；
 *   3. 纯指纹 [1] 弹窗永远 100% 原样放行！
 * - com.tencent.mm：
 *   仅分流至轻量 WeChatFacePayEntry（未启用或未录密码直接 0 Hook 返回，绝不加载 SystemUI/星流/Canvas 类）。
 */
public final class FacePayModule extends XposedModule {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayModule" : "System";
    private static final String SYSTEMUI_PKG = "com.android.systemui";
    private static final String AUTH_CONTROLLER_CLS = "com.android.systemui.biometrics.AuthController";
    private static final String AUTH_CONTAINER_CLS = "com.android.systemui.biometrics.AuthContainerView";
    private static final String BIOMETRIC_CALLBACK_CLS =
            "com.android.systemui.biometrics.AuthContainerView$BiometricCallback";
    private static final String SYSUI_RECEIVER_PROXY_CLS =
            "android.hardware.biometrics.IBiometricSysuiReceiver$Stub$Proxy";

    private final AtomicBoolean systemUiInstalled = new AtomicBoolean(false);
    private final AuthStateMachine stateMachine = new AuthStateMachine();
    private final Object stateLock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile Context systemUiContext;
    private volatile ClassLoader hostClassLoader;
    private volatile FaceRenderer faceRenderer;
    private volatile CameraFaceMonitor cameraFaceMonitor;
    private volatile SharedPreferences remotePrefs;
    private volatile FacePayConfig cachedConfig = FacePayConfig.defaults();

    // v0.3.0 静默无弹窗纯人脸会话状态（仅在命中 SilentDialogPolicy 时非空）
    private long silentRequestId = -1L;
    private Object silentReceiver = null;
    private WeakReference<Object> silentAuthControllerRef = null;
    private Runnable pendingSilentFallbackRunnable = null;

    public FacePayModule() {
        super();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        debugLog(Log.INFO, "module loaded api=" + getApiVersion());
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (param == null) return;
        String pkg = param.getPackageName();

        // 进程严格隔离：微信进程仅初始化轻量 WeChatFacePayEntry，绝不加载 SystemUI 类
        if (AuthConstants.WECHAT_PACKAGE_NAME.equals(pkg)) {
            WeChatFacePayEntry.init(this, param.getDefaultClassLoader());
            return;
        }

        if (!SYSTEMUI_PKG.equals(pkg)) {
            return;
        }
        if (!systemUiInstalled.compareAndSet(false, true)) {
            return;
        }

        ClassLoader cl = param.getDefaultClassLoader();
        this.hostClassLoader = cl;
        initRemoteConfig();
        hookApplicationContext(cl);
        hookAuthController(cl);
        hookAuthContainerSilentLayout(cl);
        hookBiometricCallback(cl);
        hookSysuiReceiverProxy(cl);

        Context curApp = tryReflectCurrentApplication();
        if (curApp != null) {
            ensureRendererAndMonitors(curApp);
        }
        debugLog(Log.INFO, "hooks installed v" + BuildConfig.VERSION_NAME);
    }

    private void debugLog(int priority, String msg) {
        if (BuildConfig.DEBUG) {
            log(priority, TAG, msg);
        }
    }

    @Override
    public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        CameraFaceMonitor cam = cameraFaceMonitor;
        if (cam != null) {
            cam.stop();
        }
        synchronized (stateLock) {
            clearSilentSessionLocked();
            stateMachine.forceReset();
        }
        FaceRenderer r = faceRenderer;
        if (r != null) {
            r.forceCleanup();
        }
        return true;
    }

    private void initRemoteConfig() {
        try {
            SharedPreferences sp = getRemotePreferences(FacePayConfig.PREFS_GROUP);
            if (sp != null) {
                remotePrefs = sp;
                cachedConfig = ConfigStore.fromSharedPreferences(sp);
                sp.registerOnSharedPreferenceChangeListener((prefs, key) -> {
                    try {
                        cachedConfig = ConfigStore.fromSharedPreferences(prefs);
                    } catch (Throwable ignored) {
                    }
                });
                debugLog(Log.INFO, "RemotePreferences attached: " + cachedConfig);
            }
        } catch (Throwable t) {
            debugLog(Log.WARN, "RemotePreferences init fallback: " + t.getMessage());
        }
    }

    private FacePayConfig readCurrentConfig() {
        SharedPreferences sp = remotePrefs;
        if (sp != null) {
            try {
                FacePayConfig fresh = ConfigStore.fromSharedPreferences(sp);
                cachedConfig = fresh;
                return fresh;
            } catch (Throwable ignored) {
            }
        }
        return cachedConfig;
    }

    private void hookApplicationContext(ClassLoader cl) {
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            hook(attach).intercept(chain -> {
                Object ret = chain.proceed();
                Object arg0 = chain.getArg(0);
                if (arg0 instanceof Context) {
                    ensureRendererAndMonitors((Context) arg0);
                }
                return ret;
            });
        } catch (Throwable t) {
            debugLog(Log.WARN, "hook Application.attach failed: " + t.getMessage());
        }
    }

    private FaceRenderer ensureRendererAndMonitors(Context ctx) {
        if (ctx != null && systemUiContext == null) {
            systemUiContext = ctx.getApplicationContext() != null
                    ? ctx.getApplicationContext() : ctx;
        }
        FaceRenderer existing = faceRenderer;
        if (existing != null) return existing;

        Context resolved = systemUiContext;
        if (resolved == null) {
            resolved = tryReflectCurrentApplication();
            if (resolved != null) {
                systemUiContext = resolved;
            }
        }
        if (resolved == null) return null;

        synchronized (this) {
            if (faceRenderer == null) {
                faceRenderer = new CompositeFaceRenderer(resolved, new OverlayController.SessionEventSink() {
                    @Override
                    public void onTimeoutFired(long requestId) {
                        FacePayConfig cfg = readCurrentConfig();
                        List<AuthStateMachine.Command> cmds;
                        boolean needCloseSilent = false;
                        synchronized (stateLock) {
                            AuthStateMachine.State stBefore = stateMachine.getState();
                            if (requestId == silentRequestId
                                    && (stBefore == AuthStateMachine.State.DETECTING
                                        || stBefore == AuthStateMachine.State.FAIL_RETRYABLE)) {
                                needCloseSilent = true;
                            }
                            cmds = stateMachine.onTimeout(requestId);
                        }
                        if (needCloseSilent) {
                            closeSilentDialogOnMain(requestId, "timeout");
                        }
                        dispatchIfReady(cmds, cfg);
                    }

                    @Override
                    public void onSuccessAnimFinished(long requestId) {
                        FacePayConfig cfg = readCurrentConfig();
                        List<AuthStateMachine.Command> cmds;
                        synchronized (stateLock) {
                            cmds = stateMachine.onSuccessAnimationFinished(requestId);
                        }
                        dispatchIfReady(cmds, cfg);
                    }

                    @Override
                    public void onDismissAnimFinished(long requestId) {
                        FacePayConfig cfg = readCurrentConfig();
                        List<AuthStateMachine.Command> cmds;
                        synchronized (stateLock) {
                            cmds = stateMachine.onDismissAnimationFinished(requestId);
                        }
                        dispatchIfReady(cmds, cfg);
                    }
                });
            }
            if (cameraFaceMonitor == null) {
                cameraFaceMonitor = new CameraFaceMonitor(resolved, hostClassLoader,
                        new CameraFaceMonitor.Host() {
                            @Override
                            public FacePayConfig getCurrentConfig() {
                                return readCurrentConfig();
                            }

                            @Override
                            public boolean isSourceAIdle() {
                                synchronized (stateLock) {
                                    return stateMachine.getState() == AuthStateMachine.State.IDLE;
                                }
                            }

                            @Override
                            public void onCameraFaceStart(long sessionId, FacePayConfig config) {
                                FaceRenderer r = faceRenderer;
                                if (r != null) {
                                    r.startNativeCameraScan(sessionId, config);
                                }
                            }

                            @Override
                            public void onCameraFaceStop(long sessionId, FacePayConfig config) {
                                FaceRenderer r = faceRenderer;
                                if (r != null) {
                                    r.stopNativeCameraScan(sessionId, config);
                                }
                            }

                            @Override
                            public void onKeyguardOrScreenOff() {
                                FaceRenderer r = faceRenderer;
                                if (r != null) {
                                    r.onKeyguardOrScreenOff();
                                }
                            }
                        });
                cameraFaceMonitor.start();
            }
            return faceRenderer;
        }
    }

    // ───────────────────── SystemUI AuthController 6 方法 ─────────────────────

    private void hookAuthController(ClassLoader cl) {
        try {
            Class<?> authCls = cl.loadClass(AUTH_CONTROLLER_CLS);
            int hooked = 0;

            for (Method m : authCls.getDeclaredMethods()) {
                String name = m.getName();
                Class<?>[] p = m.getParameterTypes();

                if ("showAuthenticationDialog".equals(name)
                        && p.length == 9
                        && p[2] == int[].class
                        && p[3] == boolean.class
                        && p[4] == boolean.class
                        && p[5] == int.class
                        && p[6] == long.class
                        && p[7] == String.class
                        && p[8] == long.class) {
                    hookShowAuthenticationDialog(m);
                    hooked++;
                } else if ("onBiometricHelp".equals(name)
                        && p.length == 2
                        && p[0] == int.class
                        && p[1] == String.class) {
                    hookOnBiometricHelp(m);
                    hooked++;
                } else if ("onBiometricAuthenticated".equals(name)
                        && p.length == 1
                        && p[0] == int.class) {
                    hookOnBiometricAuthenticated(m);
                    hooked++;
                } else if ("onBiometricError".equals(name)
                        && p.length == 3
                        && p[0] == int.class
                        && p[1] == int.class
                        && p[2] == int.class) {
                    hookOnBiometricError(m);
                    hooked++;
                } else if ("onDismissed".equals(name)
                        && p.length == 3
                        && p[0] == long.class
                        && p[1] == int.class
                        && p[2] == byte[].class) {
                    hookOnDismissed(m);
                    hooked++;
                } else if ("hideAuthenticationDialog".equals(name)
                        && p.length == 1
                        && p[0] == long.class) {
                    hookHideAuthenticationDialog(m);
                    hooked++;
                }
            }
            debugLog(Log.INFO, "AuthController hooked=" + hooked);
        } catch (Throwable t) {
            debugLog(Log.ERROR, "hookAuthController failed: " + t.getMessage());
        }
    }

    private void hookShowAuthenticationDialog(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object authController = chain.getThisObject();
            Object promptObj = chain.getArg(0);
            Object receiverObj = chain.getArg(1);
            int[] sensorIds = (chain.getArg(2) instanceof int[]) ? (int[]) chain.getArg(2) : null;
            boolean credentialAllowed = (chain.getArg(3) instanceof Boolean) && (Boolean) chain.getArg(3);
            boolean requireConfirmation = (chain.getArg(4) instanceof Boolean) && (Boolean) chain.getArg(4);
            String opPkg = (chain.getArg(7) instanceof String) ? (String) chain.getArg(7) : null;
            long requestId = (chain.getArg(8) instanceof Long) ? (Long) chain.getArg(8) : -1L;

            String title = extractPromptText(promptObj, "getTitle");
            String subtitle = extractPromptText(promptObj, "getSubtitle");
            String desc = extractPromptText(promptObj, "getDescription");
            int[] faceSensorIds = extractFaceSensorIds(authController);
            FacePayConfig cfg = readCurrentConfig();

            // 关键时序：必须在 chain.proceed() 之前判定静默模式！
            // 因为 AuthContainerView.getLayoutParams() 会在 proceed() 内部同步调用！
            boolean silentMode = SilentDialogPolicy.shouldSilenceDialog(
                    sensorIds, faceSensorIds, credentialAllowed, requireConfirmation,
                    opPkg, title, subtitle, desc, cfg);

            synchronized (stateLock) {
                if (silentMode) {
                    cancelSilentFallbackLocked();
                    silentRequestId = requestId;
                    silentReceiver = receiverObj;
                    silentAuthControllerRef = new WeakReference<>(authController);
                } else {
                    // 同一时刻仅一个前台生物识别弹窗：非静默弹窗必须无条件清零旧静默态，防残留误拦普通指纹
                    clearSilentSessionLocked();
                }
            }

            Object ret;
            try {
                ret = chain.proceed();
            } catch (Throwable t) {
                if (silentMode) {
                    synchronized (stateLock) {
                        if (silentRequestId == requestId) {
                            clearSilentSessionLocked();
                        }
                    }
                }
                throw t;
            }

            try {
                ensureContextFromAuthController(authController);

                // 静默模式下将扫描超时上限收敛至 6000ms，防隐形弹窗久等卡死
                FacePayConfig effectiveCfg = silentMode
                        ? new FacePayConfig(
                                cfg.enabled, cfg.triggerMode, cfg.positionMode,
                                cfg.hideNativeIconPureFace, cfg.fadeAstraIslandOnWrap,
                                SilentDialogPolicy.effectiveScanTimeoutMs(true, cfg),
                                cfg.preferAstraFlowNative, cfg.nativeCameraFaceEnabled,
                                cfg.silentHideSystemDialog, cfg.silentHideAllFacePayDialog,
                                cfg.wechatFacePayEnabled, "")
                        : cfg;

                List<AuthStateMachine.Command> cmds;
                boolean pureFaceTriggered;
                synchronized (stateLock) {
                    cmds = stateMachine.onShowDialog(
                            requestId, sensorIds, faceSensorIds, opPkg, title, subtitle, desc, effectiveCfg);
                    pureFaceTriggered = !cmds.isEmpty() && stateMachine.isPureFaceSession();
                }

                if (!cmds.isEmpty()) {
                    Log.d(TAG, "showDialog triggered req=" + requestId
                            + " pkg=" + opPkg + " pureFace=" + pureFaceTriggered
                            + " silent=" + silentMode);
                    CameraFaceMonitor cam = cameraFaceMonitor;
                    if (cam != null) {
                        cam.onSourceAActivated();
                    }
                    dispatchIfReady(cmds, effectiveCfg);

                    // 静默模式已整窗 lp.alpha=0f；非静默下仅纯人脸 [4] 且开开关才隐 biometric_icon
                    if (!silentMode && pureFaceTriggered && cfg.hideNativeIconPureFace) {
                        scheduleHidePureFaceIcon(authController, requestId);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "showAuthenticationDialog hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    /**
     * 彻底隐身系统原生底部弹窗（#58 / #61 实证精确签名）：
     * AuthContainerView.getLayoutParams(IBinder, CharSequence, boolean) -> WindowManager.LayoutParams
     * 仅在 getRequestId() == silentRequestId 时修改 lp，纯指纹 [1] 弹窗永远 100% 不受影响。
     */
    private void hookAuthContainerSilentLayout(ClassLoader cl) {
        try {
            Class<?> containerCls = cl.loadClass(AUTH_CONTAINER_CLS);
            Method target = null;
            for (Method m : containerCls.getDeclaredMethods()) {
                if (!"getLayoutParams".equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 3
                        && p[0] == IBinder.class
                        && p[1] == CharSequence.class
                        && p[2] == boolean.class) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                debugLog(Log.WARN, "AuthContainerView.getLayoutParams not found");
                return;
            }
            target.setAccessible(true);
            hook(target).intercept(chain -> {
                Object ret = chain.proceed();
                if (ret instanceof WindowManager.LayoutParams) {
                    long dialogReqId = extractDialogRequestId(chain.getThisObject());
                    boolean isSilent;
                    synchronized (stateLock) {
                        isSilent = (silentRequestId >= 0L && dialogReqId == silentRequestId);
                    }
                    if (isSilent) {
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) ret;
                        lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
                        lp.dimAmount = 0f;
                        lp.alpha = 0f;
                        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                        lp.width = 1;
                        lp.height = 1;
                        Log.d(TAG, "AuthContainerView silenced via LayoutParams req=" + dialogReqId);
                    }
                }
                return ret;
            });
            debugLog(Log.INFO, "AuthContainerView.getLayoutParams hooked");
        } catch (Throwable t) {
            debugLog(Log.WARN, "hookAuthContainerSilentLayout failed: " + t.getMessage());
        }
    }

    /**
     * 封堵 UDFPS 屏下指纹光斑入口 1 & 入口 2 兜底（#61 实证精确签名）：
     * - IBiometricSysuiReceiver$Stub$Proxy.onDialogAnimatedIn(boolean) -> 1 参强制置 false；
     * - IBiometricSysuiReceiver$Stub$Proxy.onStartFingerprintNow() -> 0 参静默模式直接吞掉。
     */
    private void hookSysuiReceiverProxy(ClassLoader cl) {
        try {
            Class<?> proxyCls = cl.loadClass(SYSUI_RECEIVER_PROXY_CLS);
            int hooked = 0;

            for (Method m : proxyCls.getDeclaredMethods()) {
                String name = m.getName();
                Class<?>[] p = m.getParameterTypes();
                if ("onDialogAnimatedIn".equals(name) && p.length == 1 && p[0] == boolean.class) {
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        boolean isSilent;
                        synchronized (stateLock) {
                            isSilent = (silentReceiver != null && chain.getThisObject() == silentReceiver);
                        }
                        if (isSilent) {
                            Log.d(TAG, "UDFPS guard #1: force onDialogAnimatedIn(false)");
                            return chain.proceed(new Object[]{Boolean.FALSE});
                        }
                        return chain.proceed();
                    });
                    hooked++;
                } else if ("onStartFingerprintNow".equals(name) && p.length == 0) {
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        boolean isSilent;
                        synchronized (stateLock) {
                            isSilent = (silentReceiver != null && chain.getThisObject() == silentReceiver);
                        }
                        if (isSilent) {
                            Log.d(TAG, "UDFPS guard #2b: blocked onStartFingerprintNow()");
                            return null;
                        }
                        return chain.proceed();
                    });
                    hooked++;
                }
            }
            debugLog(Log.INFO, "SysuiReceiverProxy hooked=" + hooked);
        } catch (Throwable t) {
            debugLog(Log.WARN, "hookSysuiReceiverProxy failed: " + t.getMessage());
        }
    }

    private void hookOnBiometricHelp(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object ret = chain.proceed();
            try {
                int modality = (chain.getArg(0) instanceof Integer) ? (Integer) chain.getArg(0) : -1;
                String msg = (chain.getArg(1) instanceof String) ? (String) chain.getArg(1) : null;
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                synchronized (stateLock) {
                    cmds = stateMachine.onBiometricHelp(modality, msg);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "onBiometricHelp hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    private void hookOnBiometricAuthenticated(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object ret = chain.proceed();
            try {
                int modality = (chain.getArg(0) instanceof Integer) ? (Integer) chain.getArg(0) : -1;
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                synchronized (stateLock) {
                    if (modality == AuthConstants.MODALITY_FACE
                            && stateMachine.getActiveRequestId() == silentRequestId) {
                        cancelSilentFallbackLocked();
                    }
                    cmds = stateMachine.onBiometricAuthenticated(modality);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "onBiometricAuthenticated hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    private void hookOnBiometricError(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object ret = chain.proceed();
            try {
                int modality = (chain.getArg(0) instanceof Integer) ? (Integer) chain.getArg(0) : -1;
                int error = (chain.getArg(1) instanceof Integer) ? (Integer) chain.getArg(1) : -1;
                int vendor = (chain.getArg(2) instanceof Integer) ? (Integer) chain.getArg(2) : 0;
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                long fallbackReqId = -1L;
                synchronized (stateLock) {
                    long activeId = stateMachine.getActiveRequestId();
                    boolean isSilent = (activeId >= 0L && activeId == silentRequestId);
                    cmds = stateMachine.onBiometricError(modality, error, vendor);
                    if (SilentDialogPolicy.shouldAutoFallbackToPassword(isSilent, modality, error)) {
                        fallbackReqId = activeId;
                        scheduleSilentFallbackLocked(activeId);
                    }
                }
                if (fallbackReqId >= 0L) {
                    Log.d(TAG, "Silent face error=" + error
                            + ", scheduled closeDialog(2) fallback in 550ms req=" + fallbackReqId);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "onBiometricError hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    private void hookOnDismissed(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object ret = chain.proceed();
            try {
                long requestId = (chain.getArg(0) instanceof Long) ? (Long) chain.getArg(0) : -1L;
                int reason = (chain.getArg(1) instanceof Integer) ? (Integer) chain.getArg(1) : -1;
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                synchronized (stateLock) {
                    if (requestId == silentRequestId) {
                        clearSilentSessionLocked();
                    }
                    cmds = stateMachine.onDismissed(requestId, reason);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "onDismissed hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    private void hookHideAuthenticationDialog(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object ret = chain.proceed();
            try {
                long requestId = (chain.getArg(0) instanceof Long) ? (Long) chain.getArg(0) : -1L;
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                synchronized (stateLock) {
                    if (requestId == silentRequestId) {
                        clearSilentSessionLocked();
                    }
                    cmds = stateMachine.onHideDialog(requestId);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "hideAuthenticationDialog hook err: " + t.getMessage());
            }
            return ret;
        });
    }

    /**
     * Hook AuthContainerView$BiometricCallback（#15 & #61 实证）：
     * - onButtonTryAgain() / onResumeAuthentication(): 重试恢复
     * - onUseDeviceCredential(): 切系统锁屏 PIN 时收起
     * - onStartDelayedFingerprintSensor(): 静默模式下直接吞掉（封堵 UDFPS 入口 2！）
     */
    private void hookBiometricCallback(ClassLoader cl) {
        try {
            Class<?> cbCls = cl.loadClass(BIOMETRIC_CALLBACK_CLS);
            int hooked = 0;

            for (Method m : cbCls.getDeclaredMethods()) {
                if (m.getParameterCount() != 0) continue;
                String name = m.getName();
                if ("onStartDelayedFingerprintSensor".equals(name)) {
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        long reqId = extractCallbackRequestId(chain.getThisObject());
                        boolean isSilent;
                        synchronized (stateLock) {
                            isSilent = (silentRequestId >= 0L
                                    && reqId >= 0L
                                    && reqId == silentRequestId);
                        }
                        if (isSilent) {
                            Log.d(TAG, "UDFPS guard #2a: blocked onStartDelayedFingerprintSensor()");
                            return null;
                        }
                        return chain.proceed();
                    });
                    hooked++;
                } else if ("onButtonTryAgain".equals(name) || "onResumeAuthentication".equals(name)) {
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        Object ret = chain.proceed();
                        try {
                            long reqId = extractCallbackRequestId(chain.getThisObject());
                            FacePayConfig cfg = readCurrentConfig();
                            List<AuthStateMachine.Command> cmds;
                            synchronized (stateLock) {
                                cmds = stateMachine.onRetryAuthentication(reqId);
                            }
                            dispatchIfReady(cmds, cfg);
                        } catch (Throwable t) {
                            Log.w(TAG, name + " hook err: " + t.getMessage());
                        }
                        return ret;
                    });
                    hooked++;
                } else if ("onUseDeviceCredential".equals(name)) {
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        Object ret = chain.proceed();
                        try {
                            long reqId = extractCallbackRequestId(chain.getThisObject());
                            FacePayConfig cfg = readCurrentConfig();
                            List<AuthStateMachine.Command> cmds;
                            synchronized (stateLock) {
                                cmds = stateMachine.onUseDeviceCredential(reqId);
                            }
                            dispatchIfReady(cmds, cfg);
                        } catch (Throwable t) {
                            Log.w(TAG, "onUseDeviceCredential hook err: " + t.getMessage());
                        }
                        return ret;
                    });
                    hooked++;
                }
            }
            debugLog(Log.INFO, "BiometricCallback hooked=" + hooked);
        } catch (Throwable t) {
            debugLog(Log.WARN, "hookBiometricCallback failed: " + t.getMessage());
        }
    }

    // ───────────────────── 静默模式自动退回键盘闭环 ─────────────────────

    private void scheduleSilentFallbackLocked(final long targetRequestId) {
        cancelSilentFallbackLocked();
        pendingSilentFallbackRunnable = () -> closeSilentDialogOnMain(targetRequestId, "cancel");
        mainHandler.postDelayed(pendingSilentFallbackRunnable,
                AuthConstants.SILENT_FAIL_FALLBACK_DELAY_MS);
    }

    private void cancelSilentFallbackLocked() {
        if (pendingSilentFallbackRunnable != null) {
            mainHandler.removeCallbacks(pendingSilentFallbackRunnable);
            pendingSilentFallbackRunnable = null;
        }
    }

    private void clearSilentSessionLocked() {
        cancelSilentFallbackLocked();
        silentRequestId = -1L;
        silentReceiver = null;
        silentAuthControllerRef = null;
    }

    /**
     * 主线程安全调用 AuthController.closeDialog(2, reason)（#61 实证：即使 mContainerState==1 也立即退场），
     * 彻底释放前摄并触发客户端 NegativeButton 恢复微信密码键盘手输。
     */
    private void closeSilentDialogOnMain(final long targetRequestId, final String reason) {
        Runnable task = () -> {
            Object authCtrl;
            synchronized (stateLock) {
                if (targetRequestId != silentRequestId) return;
                authCtrl = silentAuthControllerRef != null ? silentAuthControllerRef.get() : null;
                clearSilentSessionLocked();
            }
            if (authCtrl == null) return;
            try {
                Object curDialog = readField(authCtrl, "mCurrentDialog");
                long curReqId = extractDialogRequestId(curDialog);
                if (curDialog != null && curReqId >= 0L && curReqId != targetRequestId) {
                    return;
                }
                Method closeM = authCtrl.getClass().getDeclaredMethod("closeDialog", int.class, String.class);
                closeM.setAccessible(true);
                closeM.invoke(authCtrl, AuthConstants.DISMISSED_REASON_NEGATIVE, reason);
                Log.d(TAG, "AuthController.closeDialog(2, " + reason + ") invoked req=" + targetRequestId);

                // closeDialog 直接发 mReceiver.onDialogDismissed(2) 可能不经 AuthController.onDismissed，
                // 主动推进状态机退场（幂等安全，避免 stateMachine 停留在 FAIL_RETRYABLE 直到超时）
                FacePayConfig cfg = readCurrentConfig();
                List<AuthStateMachine.Command> cmds;
                synchronized (stateLock) {
                    cmds = stateMachine.onDismissed(targetRequestId, AuthConstants.DISMISSED_REASON_NEGATIVE);
                }
                dispatchIfReady(cmds, cfg);
            } catch (Throwable t) {
                Log.w(TAG, "closeDialog fallback err: " + t.getMessage());
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            mainHandler.post(task);
        }
    }

    private void dispatchIfReady(List<AuthStateMachine.Command> cmds, FacePayConfig cfg) {
        if (cmds == null || cmds.isEmpty()) return;
        FaceRenderer r = ensureRendererAndMonitors(systemUiContext);
        if (r != null) {
            r.dispatch(cmds, cfg);
        }
    }

    private static int[] extractFaceSensorIds(Object authController) {
        if (authController == null) {
            return new int[]{AuthConstants.DEFAULT_FACE_SENSOR_ID};
        }
        try {
            Object propsObj = readField(authController, "mFaceProps");
            if (propsObj instanceof List) {
                List<?> list = (List<?>) propsObj;
                List<Integer> ids = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item == null) continue;
                    try {
                        Field f = item.getClass().getField("sensorId");
                        ids.add(f.getInt(item));
                    } catch (Throwable ignored) {
                    }
                }
                if (!ids.isEmpty()) {
                    int[] arr = new int[ids.size()];
                    for (int i = 0; i < ids.size(); i++) {
                        arr[i] = ids.get(i);
                    }
                    return arr;
                }
            }
        } catch (Throwable ignored) {
        }
        return new int[]{AuthConstants.DEFAULT_FACE_SENSOR_ID};
    }

    private void scheduleHidePureFaceIcon(Object authController, final long requestId) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (tryHidePureFaceIconIfStillValid(authController, requestId)) {
                return;
            }
        }
        mainHandler.post(() -> {
            if (!tryHidePureFaceIconIfStillValid(authController, requestId)) {
                mainHandler.postDelayed(
                        () -> tryHidePureFaceIconIfStillValid(authController, requestId), 80L);
            }
        });
    }

    private boolean tryHidePureFaceIconIfStillValid(Object authController, long requestId) {
        synchronized (stateLock) {
            AuthStateMachine.State st = stateMachine.getState();
            if (stateMachine.getActiveRequestId() != requestId
                    || !stateMachine.isPureFaceSession()
                    || (st != AuthStateMachine.State.DETECTING
                        && st != AuthStateMachine.State.FAIL_RETRYABLE)) {
                return true;
            }
        }
        try {
            Object dialogObj = readField(authController, "mCurrentDialog");
            if (!(dialogObj instanceof View)) return false;

            long dialogReqId = extractDialogRequestId(dialogObj);
            if (dialogReqId >= 0L && dialogReqId != requestId) {
                return true;
            }

            View dialogView = (View) dialogObj;
            int iconId = dialogView.getResources().getIdentifier(
                    "biometric_icon", "id", SYSTEMUI_PKG);
            if (iconId == 0) return true;
            View iconView = dialogView.findViewById(iconId);
            if (iconView == null) return false;

            FaceRenderer r = ensureRendererAndMonitors(dialogView.getContext());
            if (r != null) {
                r.hidePureFaceNativeIcon(iconView);
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "hide biometric_icon fail: " + t.getMessage());
        }
        return false;
    }

    private static long extractDialogRequestId(Object dialogObj) {
        if (dialogObj == null) return -1L;
        try {
            Method getReqId = dialogObj.getClass().getMethod("getRequestId");
            Object val = getReqId.invoke(dialogObj);
            if (val instanceof Long) {
                return (Long) val;
            }
        } catch (Throwable ignored) {
        }
        // 二级兜底：AuthContainerView.mConfig.mRequestId（#61 实证均为 public 字段）
        try {
            Object cfgObj = readField(dialogObj, "mConfig");
            if (cfgObj != null) {
                Object reqVal = readField(cfgObj, "mRequestId");
                if (reqVal instanceof Long) {
                    return (Long) reqVal;
                }
            }
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    private static long extractCallbackRequestId(Object callbackObj) {
        if (callbackObj == null) return -1L;
        try {
            Object outer = readField(callbackObj, "this$0");
            return extractDialogRequestId(outer);
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    private void ensureContextFromAuthController(Object authController) {
        if (systemUiContext != null || authController == null) return;
        Object ctx = readField(authController, "mContext");
        if (ctx instanceof Context) {
            ensureRendererAndMonitors((Context) ctx);
        }
    }

    private static String extractPromptText(Object promptObj, String getter) {
        if (promptObj == null) return null;
        try {
            Method m = promptObj.getClass().getMethod(getter);
            Object r = m.invoke(promptObj);
            return r instanceof CharSequence ? r.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object readField(Object obj, String fieldName) {
        Class<?> c = obj.getClass();
        int guard = 0;
        while (c != null && guard++ < 6) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.get(obj);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static Context tryReflectCurrentApplication() {
        try {
            Class<?> atCls = Class.forName("android.app.ActivityThread");
            Method curApp = atCls.getDeclaredMethod("currentApplication");
            curApp.setAccessible(true);
            Object app = curApp.invoke(null);
            if (app instanceof Context) {
                return (Context) app;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
