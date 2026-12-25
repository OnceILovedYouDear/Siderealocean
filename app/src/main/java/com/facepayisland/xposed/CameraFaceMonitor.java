package com.facepayisland.xposed;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.CameraFaceCoordinator;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.core.NativeFacePayWhitelist;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 触发源 B：在 com.android.systemui 进程内零侵入监听「前置摄像头开关 + 顶层刷脸 Activity」。
 *
 * 严格复用 SystemUI 已授系统权限（#33 实证）：
 * - CAMERA_OPEN_CLOSE_LISTENER + CAMERA：CameraManager.AvailabilityCallback
 *   重写隐藏公开虚方法 onCameraOpened(String, String) / onCameraClosed(String)（不写 @Override，
 *   并在 proguard-rules.pro 显式 -keepclassmembers 防 R8 裁剪或改名）；
 * - REAL_GET_TASKS / MANAGE_ACTIVITY_TASKS：主动调用 ActivityTaskManager.getInstance().getTasks(1)
 *   + 注册 TaskStackChangeListeners 动态代理监听顶层切换，实现乱序到达与离顶瞬间收起。
 */
public final class CameraFaceMonitor {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayCamMon" : "System";

    public interface Host {
        FacePayConfig getCurrentConfig();
        boolean isSourceAIdle();
        void onCameraFaceStart(long sessionId, FacePayConfig config);
        void onCameraFaceStop(long sessionId, FacePayConfig config);
        void onKeyguardOrScreenOff();
    }

    private final Context appContext;
    private final ClassLoader hostClassLoader;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CameraFaceCoordinator coordinator = new CameraFaceCoordinator();
    private final Object lock = new Object();

    private final Set<String> frontCameraIds = new HashSet<>();
    private CameraManager cameraManager;
    private KeyguardManager keyguardManager;
    private PowerManager powerManager;

    private FrontCameraCallback cameraCallback;
    private Object registeredTaskListener;
    private Object taskStackChangeListenersInstance;
    private BroadcastReceiver screenOffReceiver;
    private Runnable activeTimeoutRunnable;
    private Runnable fallbackPollRunnable;
    private boolean started = false;

    public CameraFaceMonitor(Context systemUiContext, ClassLoader hostClassLoader, Host host) {
        this.appContext = systemUiContext.getApplicationContext() != null
                ? systemUiContext.getApplicationContext() : systemUiContext;
        this.hostClassLoader = hostClassLoader;
        this.host = host;
    }

    public void start() {
        mainHandler.post(() -> {
            if (started) return;
            started = true;
            try {
                cameraManager = (CameraManager) appContext.getSystemService(Context.CAMERA_SERVICE);
                keyguardManager = (KeyguardManager) appContext.getSystemService(Context.KEYGUARD_SERVICE);
                powerManager = (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);

                discoverFrontCameras();
                registerCameraCallback();
                registerTaskStackListener();
                registerScreenOffReceiver();
                Log.d(TAG, "CameraFaceMonitor started, frontCams=" + frontCameraIds);
            } catch (Throwable t) {
                Log.w(TAG, "CameraFaceMonitor start partial err: " + t.getMessage());
            }
        });
    }

    public void stop() {
        mainHandler.post(() -> {
            if (!started) return;
            started = false;
            cancelTimeout();
            synchronized (lock) {
                coordinator.forceReset();
            }
            if (cameraManager != null && cameraCallback != null) {
                try {
                    cameraManager.unregisterAvailabilityCallback(cameraCallback);
                } catch (Throwable ignored) {
                }
                cameraCallback = null;
            }
            if (taskStackChangeListenersInstance != null && registeredTaskListener != null) {
                try {
                    Method unreg = findSingleArgMethod(
                            taskStackChangeListenersInstance.getClass(),
                            "unregisterTaskStackListener");
                    if (unreg != null) {
                        unreg.invoke(taskStackChangeListenersInstance, registeredTaskListener);
                    }
                } catch (Throwable ignored) {
                }
                registeredTaskListener = null;
            }
            if (screenOffReceiver != null) {
                try {
                    appContext.unregisterReceiver(screenOffReceiver);
                } catch (Throwable ignored) {
                }
                screenOffReceiver = null;
            }
        });
    }

    /** 触发源 A（BiometricPrompt）激活时同步抢占并收起触发源 B（已在主线程时禁止 post 队尾反转）。 */
    public void onSourceAActivated() {
        runOnMain(() -> {
            CameraFaceCoordinator.Action act;
            synchronized (lock) {
                act = coordinator.onSourceAActivated();
            }
            applyActionOnMain(act, host.getCurrentConfig());
        });
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }

    /** 动态识别前置摄像头 ID（LENS_FACING_FRONT == 0），空或异常时兜底 "1"。 */
    private void discoverFrontCameras() {
        frontCameraIds.clear();
        if (cameraManager != null) {
            try {
                String[] ids = cameraManager.getCameraIdList();
                if (ids != null) {
                    for (String id : ids) {
                        try {
                            CameraCharacteristics chars = cameraManager.getCameraCharacteristics(id);
                            Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                                frontCameraIds.add(id);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (frontCameraIds.isEmpty()) {
            frontCameraIds.add("1");
        }
    }

    private void registerCameraCallback() {
        if (cameraManager == null) return;
        cameraCallback = new FrontCameraCallback();
        try {
            cameraManager.registerAvailabilityCallback(cameraCallback, mainHandler);
        } catch (Throwable t) {
            Log.w(TAG, "registerAvailabilityCallback failed: " + t.getMessage());
        }
    }

    /**
     * 通过动态 Proxy 注册 SystemUI 未混淆的 TaskStackChangeListeners，
     * 零私有类编译依赖且无需担心 R8 破坏子类签名。
     */
    private void registerTaskStackListener() {
        ClassLoader cl = hostClassLoader != null ? hostClassLoader : appContext.getClassLoader();
        try {
            Class<?> mgrCls = cl.loadClass("com.android.systemui.shared.system.TaskStackChangeListeners");
            Class<?> listenerIface = cl.loadClass("com.android.systemui.shared.system.TaskStackChangeListener");
            Method getInst = mgrCls.getMethod("getInstance");
            Object mgr = getInst.invoke(null);
            if (mgr == null) return;

            Object proxy = Proxy.newProxyInstance(cl, new Class<?>[]{listenerIface}, (p, m, args) -> {
                String n = m.getName();
                if ("onTaskStackChanged".equals(n)
                        || "onTaskMovedToFront".equals(n)
                        || "onTaskRemoved".equals(n)) {
                    mainHandler.post(this::refreshTopActivityOnMain);
                } else if ("hashCode".equals(n)) {
                    return System.identityHashCode(p);
                } else if ("equals".equals(n)) {
                    return args != null && args.length == 1 && args[0] == p;
                } else if ("toString".equals(n)) {
                    return "TaskStackProxy";
                }
                return null;
            });

            Method reg = mgrCls.getMethod("registerTaskStackListener", listenerIface);
            reg.invoke(mgr, proxy);
            taskStackChangeListenersInstance = mgr;
            registeredTaskListener = proxy;
            Log.d(TAG, "TaskStackChangeListeners registered");
        } catch (Throwable t) {
            Log.w(TAG, "TaskStackChangeListeners register fallback skipped: " + t.getMessage());
        }
    }

    private void registerScreenOffReceiver() {
        screenOffReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String act = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(act)) {
                    mainHandler.post(() -> {
                        CameraFaceCoordinator.Action a;
                        synchronized (lock) {
                            a = coordinator.onKeyguardOrScreenOff();
                        }
                        cancelTimeout();
                        host.onKeyguardOrScreenOff();
                        applyActionOnMain(a, host.getCurrentConfig());
                    });
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                appContext.registerReceiver(screenOffReceiver, filter);
            }
        } catch (Throwable ignored) {
        }
    }

    private void refreshTopActivityOnMain() {
        ComponentName top = queryTopActivity();
        String pkg = top != null ? top.getPackageName() : null;
        String cls = top != null ? top.getClassName() : null;
        FacePayConfig cfg = host.getCurrentConfig();
        CameraFaceCoordinator.Action act;
        synchronized (lock) {
            act = coordinator.onTopActivityChanged(
                    pkg, cls, host.isSourceAIdle(), isKeyguardLocked(), isInteractive(), cfg);
        }
        applyActionOnMain(act, cfg);
    }

    private void handleFrontCameraOpenedOnMain(String cameraId, String packageId) {
        if (cameraId == null || !frontCameraIds.contains(cameraId)) return;
        if (!NativeFacePayWhitelist.isMonitoredPackage(packageId)) {
            return;
        }
        ComponentName top = queryTopActivity();
        String topPkg = top != null ? top.getPackageName() : null;
        String topCls = top != null ? top.getClassName() : null;
        FacePayConfig cfg = host.getCurrentConfig();

        CameraFaceCoordinator.Action act;
        synchronized (lock) {
            act = coordinator.onFrontCameraOpened(
                    cameraId, packageId, topPkg, topCls,
                    host.isSourceAIdle(), isKeyguardLocked(), isInteractive(), cfg);
        }
        applyActionOnMain(act, cfg);
    }

    private void handleFrontCameraClosedOnMain(String cameraId) {
        if (cameraId == null || !frontCameraIds.contains(cameraId)) return;
        CameraFaceCoordinator.Action act;
        synchronized (lock) {
            act = coordinator.onFrontCameraClosed(cameraId);
        }
        applyActionOnMain(act, host.getCurrentConfig());
    }

    private void applyActionOnMain(CameraFaceCoordinator.Action act, FacePayConfig cfg) {
        if (act == null || act.type == CameraFaceCoordinator.ActionType.NONE) return;
        if (act.type == CameraFaceCoordinator.ActionType.START_SCAN) {
            Log.d(TAG, "SourceB START_SCAN sid=" + act.sessionId + " pkg=" + act.packageName);
            scheduleTimeout(act.sessionId, cfg != null ? cfg.timeoutMs : 8000L);
            if (registeredTaskListener == null) {
                startFallbackTopPoll();
            }
            host.onCameraFaceStart(act.sessionId, cfg);
        } else if (act.type == CameraFaceCoordinator.ActionType.STOP_GRACEFUL) {
            Log.d(TAG, "SourceB STOP_GRACEFUL sid=" + act.sessionId + " reason=" + act.reason);
            cancelTimeout();
            stopFallbackTopPoll();
            host.onCameraFaceStop(act.sessionId, cfg);
        }
    }

    private void scheduleTimeout(long sessionId, long timeoutMs) {
        cancelTimeout();
        long delay = Math.max(2000L, timeoutMs);
        activeTimeoutRunnable = () -> {
            activeTimeoutRunnable = null;
            CameraFaceCoordinator.Action act;
            synchronized (lock) {
                act = coordinator.onTimeout(sessionId);
            }
            applyActionOnMain(act, host.getCurrentConfig());
        };
        mainHandler.postDelayed(activeTimeoutRunnable, delay);
    }

    private void cancelTimeout() {
        stopFallbackTopPoll();
        if (activeTimeoutRunnable != null) {
            mainHandler.removeCallbacks(activeTimeoutRunnable);
            activeTimeoutRunnable = null;
        }
    }

    private void startFallbackTopPoll() {
        stopFallbackTopPoll();
        fallbackPollRunnable = new Runnable() {
            @Override
            public void run() {
                if (!started) return;
                boolean stillActive;
                synchronized (lock) {
                    stillActive = coordinator.isActive();
                }
                if (!stillActive) {
                    fallbackPollRunnable = null;
                    return;
                }
                refreshTopActivityOnMain();
                synchronized (lock) {
                    stillActive = coordinator.isActive();
                }
                if (stillActive && fallbackPollRunnable == this) {
                    mainHandler.postDelayed(this, 250L);
                }
            }
        };
        mainHandler.postDelayed(fallbackPollRunnable, 250L);
    }

    private void stopFallbackTopPoll() {
        if (fallbackPollRunnable != null) {
            mainHandler.removeCallbacks(fallbackPollRunnable);
            fallbackPollRunnable = null;
        }
    }

    private boolean isKeyguardLocked() {
        try {
            return keyguardManager != null && keyguardManager.isKeyguardLocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isInteractive() {
        try {
            return powerManager == null || powerManager.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * 主动拉取当前顶层 Activity（#33 实证）：
     * 1. 优先 ActivityTaskManager.getInstance().getTasks(1) → RunningTaskInfo.topActivity；
     * 2. 备用 ActivityTaskManager.getService().getFocusedRootTaskInfo() → topActivity。
     */
    private static ComponentName queryTopActivity() {
        try {
            Class<?> atmCls = Class.forName("android.app.ActivityTaskManager");
            try {
                Method getInst = atmCls.getMethod("getInstance");
                Object atm = getInst.invoke(null);
                if (atm != null) {
                    Method getTasks = atmCls.getMethod("getTasks", int.class);
                    Object listObj = getTasks.invoke(atm, 1);
                    if (listObj instanceof List) {
                        List<?> tasks = (List<?>) listObj;
                        if (!tasks.isEmpty()) {
                            Object first = tasks.get(0);
                            if (first instanceof ActivityManager.RunningTaskInfo) {
                                return ((ActivityManager.RunningTaskInfo) first).topActivity;
                            }
                            ComponentName cn = readTopActivityField(first);
                            if (cn != null) return cn;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            // 备用通道：getService().getFocusedRootTaskInfo()
            Method getSvc = atmCls.getMethod("getService");
            Object svc = getSvc.invoke(null);
            if (svc != null) {
                Method getFocused = svc.getClass().getMethod("getFocusedRootTaskInfo");
                Object info = getFocused.invoke(svc);
                return readTopActivityField(info);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static ComponentName readTopActivityField(Object taskInfo) {
        if (taskInfo == null) return null;
        try {
            Field f = taskInfo.getClass().getField("topActivity");
            Object v = f.get(taskInfo);
            if (v instanceof ComponentName) {
                return (ComponentName) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Method findSingleArgMethod(Class<?> cls, String name) {
        for (Method m : cls.getMethods()) {
            if (name.equals(m.getName()) && m.getParameterCount() == 1) {
                return m;
            }
        }
        return null;
    }

    /**
     * 暴露给单元测试核验当前动态识别的前摄列表。
     */
    Set<String> getFrontCameraIdsSnapshot() {
        return Collections.unmodifiableSet(new HashSet<>(frontCameraIds));
    }

    /**
     * 前置摄像头可用性回调子类。
     * 注意：公开 android.jar 隐藏了 onCameraOpened(String, String) 与 onCameraClosed(String)，
     * 故不加 @Override；ART 运行时按虚方法表自动多态派发，且 proguard-rules.pro 已显式 keep。
     */
    private final class FrontCameraCallback extends CameraManager.AvailabilityCallback {

        public void onCameraOpened(String cameraId, String packageId) {
            mainHandler.post(() -> handleFrontCameraOpenedOnMain(cameraId, packageId));
        }

        public void onCameraClosed(String cameraId) {
            mainHandler.post(() -> handleFrontCameraClosedOnMain(cameraId));
        }

        @Override
        public void onCameraUnavailable(String cameraId) {
            // 仅作日志辅助，真实包名由 onCameraOpened 提供
        }

        @Override
        public void onCameraAvailable(String cameraId) {
            // 兜底：部分场景若 onCameraClosed 漏发，onCameraAvailable 亦可清理残留
            mainHandler.post(() -> handleFrontCameraClosedOnMain(cameraId));
        }
    }
}
