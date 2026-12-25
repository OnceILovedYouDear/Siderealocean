package com.facepayisland.ui;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.AuthStateMachine;
import com.facepayisland.core.CutoutGeometry;
import com.facepayisland.core.FacePayConfig;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * SystemUI 进程内浮层窗口控制器。
 *
 * 核心特性（严格按 C2 架构与 #9/#10/#11 实证实现）：
 * - 全程在 SystemUI 主线程按需 addView，结束即 removeViewImmediate，绝不常驻；
 * - 窗口层级回退栈：TYPE_NAVIGATION_BAR_PANEL (2024) → TYPE_SYSTEM_ERROR (2010)
 *   → TYPE_STATUS_BAR_SUB_PANEL (2017)，始终压住星流 2017；
 * - 反射调用 LayoutParams.setTrustedOverlay() + Flags 0x01080338（透传触摸不抢焦点）
 *   + LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES；
 * - 解析星流 island_app.xml（不可读时优雅回退 DisplayCutout + 屏宽居中）；
 * - 仅在 WRAP_CUTOUT（包孔模式）且开启淡隐时，按窗口标题 "AstraIsland" 临时把星流根 View
 *   alpha 置 0f，并在 finally / 退场 / 超时 100% 恢复原 alpha（默认 1f）。
 */
public final class OverlayController {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayOverlay" : "System";
    private static final String WINDOW_TITLE = "FacePayIsland";

    private static final int[] WINDOW_TYPES = {
            AuthConstants.WINDOW_TYPE_NAVIGATION_BAR_PANEL, // 2024（首选，稳压星流 2017）
            AuthConstants.WINDOW_TYPE_SYSTEM_ERROR,         // 2010
            AuthConstants.WINDOW_TYPE_STATUS_BAR_SUB_PANEL  // 2017
    };

    public interface SessionEventSink {
        void onTimeoutFired(long requestId);
        void onSuccessAnimFinished(long requestId);
        void onDismissAnimFinished(long requestId);
    }

    private final Context appContext;
    private final WindowManager windowManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SessionEventSink sink;

    private FacePayOverlayView activeView;
    private long attachedRequestId = -1L;
    private Runnable activeTimeoutRunnable;

    // 星流主岛淡隐恢复状态（确保 finally / 退场 / 超时 100% 还原）
    private WeakReference<View> fadedAstraViewRef;
    private float fadedAstraOriginalAlpha = 1f;

    // 纯人脸原生 Lottie 图标隐藏恢复状态（仅纯人脸 [4] 才允许非空）
    private WeakReference<View> hiddenNativeIconRef;
    private float hiddenNativeIconOriginalAlpha = 1f;

    public OverlayController(Context systemUiContext, SessionEventSink sink) {
        this.appContext = systemUiContext.getApplicationContext() != null
                ? systemUiContext.getApplicationContext()
                : systemUiContext;
        this.windowManager = (WindowManager) this.appContext.getSystemService(Context.WINDOW_SERVICE);
        this.sink = sink;
    }

    /** 执行状态机输出的一批指令（强制切主线程）。 */
    public void dispatch(List<AuthStateMachine.Command> commands, FacePayConfig config) {
        if (commands == null || commands.isEmpty()) return;
        final FacePayConfig cfg = config == null ? FacePayConfig.defaults() : config;
        runOnMain(() -> {
            for (AuthStateMachine.Command cmd : commands) {
                executeCommandOnMain(cmd, cfg);
            }
        });
    }

    /** 仅在纯人脸弹窗且开启开关时，将原生 LottieAnimationView (biometric_icon) alpha 设为 0f。 */
    public void hidePureFaceNativeIcon(View iconView) {
        if (iconView == null) return;
        runOnMain(() -> {
            if (hiddenNativeIconRef != null && hiddenNativeIconRef.get() == iconView) {
                try {
                    iconView.setAlpha(0f);
                } catch (Throwable ignored) {
                }
                return;
            }
            restoreNativeIconOnMain();
            try {
                hiddenNativeIconOriginalAlpha = iconView.getAlpha();
                if (hiddenNativeIconOriginalAlpha <= 0f) {
                    hiddenNativeIconOriginalAlpha = 1f;
                }
                iconView.setAlpha(0f);
                hiddenNativeIconRef = new WeakReference<>(iconView);
                Log.d(TAG, "pure-face biometric_icon alpha=0f");
            } catch (Throwable t) {
                Log.w(TAG, "hidePureFaceNativeIcon fail", t);
            }
        });
    }

    /** 强制清理全部窗口、定时器和临时 alpha 状态（热重载/异常处理兜底）。 */
    public void forceCleanup() {
        runOnMain(() -> {
            cancelTimeoutOnMain();
            removeOverlayOnMain();
        });
    }

    private void executeCommandOnMain(AuthStateMachine.Command cmd, FacePayConfig config) {
        switch (cmd.type) {
            case SHOW_DETECTING:
                showOverlayOnMain(cmd.requestId, config);
                break;
            case SHOW_HELP:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.showHelp(cmd.message);
                }
                break;
            case SHOW_SUCCESS:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.playSuccess();
                } else {
                    sink.onSuccessAnimFinished(cmd.requestId);
                }
                break;
            case SHOW_FAIL_RETRYABLE:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.playFailRetryable();
                }
                break;
            case RESUME_DETECTING:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.resumeDetecting();
                }
                break;
            case SHAKE_THEN_DISMISS:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.playShakeThenDismiss();
                } else {
                    sink.onDismissAnimFinished(cmd.requestId);
                }
                break;
            case DISMISS_SILENT:
            case DISMISS_IMMEDIATE:
                if (activeView != null && attachedRequestId == cmd.requestId) {
                    activeView.dismissSmooth();
                } else {
                    removeOverlayOnMain();
                    sink.onDismissAnimFinished(cmd.requestId);
                }
                break;
            case REMOVE_OVERLAY:
                removeOverlayOnMain();
                break;
            case SCHEDULE_TIMEOUT:
                scheduleTimeoutOnMain(cmd.requestId, cmd.delayMs);
                break;
            case CANCEL_TIMEOUT:
                cancelTimeoutOnMain();
                break;
            default:
                break;
        }
    }

    private void showOverlayOnMain(long requestId, FacePayConfig config) {
        if (windowManager == null) {
            Log.w(TAG, "WindowManager unavailable");
            return;
        }
        // 清理可能残留的旧会话视图（并保证恢复星流 alpha）
        removeOverlayOnMain();

        CutoutGeometry geometry = resolveGeometry();
        CutoutGeometry.CardBounds bounds = geometry.computeCardBounds(config.positionMode);

        FacePayOverlayView view = new FacePayOverlayView(appContext, geometry.cardCornerDp);
        final long sessionId = requestId;
        view.setCallback(new FacePayOverlayView.Callback() {
            @Override
            public void onSuccessAnimationFinished() {
                runOnMain(() -> sink.onSuccessAnimFinished(sessionId));
            }

            @Override
            public void onDismissAnimationFinished() {
                runOnMain(() -> sink.onDismissAnimFinished(sessionId));
            }
        });

        int winX = Math.max(0, bounds.x - view.getHorizontalPadPx());
        int winY = Math.max(0, bounds.y - view.getVerticalPadPx());
        int winW = view.getRecommendedWidthPx();
        int winH = view.getRecommendedHeightPx();

        boolean added = false;
        try {
            if (config.positionMode == FacePayConfig.PositionMode.WRAP_CUTOUT
                    && config.fadeAstraIslandOnWrap
                    && !bounds.landscape) {
                maybeFadeAstraIslandOnMain(bounds.width);
            }

            for (int type : WINDOW_TYPES) {
                WindowManager.LayoutParams lp = buildLayoutParams(type, winX, winY, winW, winH);
                try {
                    windowManager.addView(view, lp);
                    added = true;
                    Log.d(TAG, "overlay added type=" + type + " req=" + requestId + " bounds=" + bounds);
                    break;
                } catch (Throwable t) {
                    Log.w(TAG, "addView failed for type=" + type + ": " + t.getMessage());
                }
            }

            if (added) {
                activeView = view;
                attachedRequestId = requestId;
                view.showDetecting();
            } else {
                view.destroy();
            }
        } finally {
            if (!added) {
                restoreAstraIslandOnMain();
                restoreNativeIconOnMain();
            }
        }
    }

    private void removeOverlayOnMain() {
        try {
            FacePayOverlayView v = activeView;
            activeView = null;
            attachedRequestId = -1L;
            if (v != null) {
                v.destroy();
                if (windowManager != null) {
                    try {
                        windowManager.removeViewImmediate(v);
                    } catch (Throwable t) {
                        try {
                            windowManager.removeView(v);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } finally {
            // 无论 removeView 是否抛出异常，100% 恢复星流与原生图标 alpha
            restoreAstraIslandOnMain();
            restoreNativeIconOnMain();
        }
    }

    private void scheduleTimeoutOnMain(long requestId, long delayMs) {
        cancelTimeoutOnMain();
        long safeDelay = Math.max(500L, delayMs);
        activeTimeoutRunnable = () -> {
            activeTimeoutRunnable = null;
            sink.onTimeoutFired(requestId);
        };
        mainHandler.postDelayed(activeTimeoutRunnable, safeDelay);
    }

    private void cancelTimeoutOnMain() {
        if (activeTimeoutRunnable != null) {
            mainHandler.removeCallbacks(activeTimeoutRunnable);
            activeTimeoutRunnable = null;
        }
    }

    private WindowManager.LayoutParams buildLayoutParams(int type, int x, int y, int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h, type, AuthConstants.OVERLAY_WINDOW_FLAGS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = x;
        lp.y = y;
        lp.setTitle(WINDOW_TITLE);
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        // 反射标记受信任浮层，避免系统隐藏或阻挡下层敏感触摸
        try {
            Method setTrusted = WindowManager.LayoutParams.class.getMethod("setTrustedOverlay");
            setTrusted.invoke(lp);
        } catch (Throwable ignored) {
        }
        return lp;
    }

    private CutoutGeometry resolveGeometry() {
        DisplayMetrics dm = appContext.getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;
        float density = dm.density;
        int cutCenterX = -1;
        int cutTop = -1;
        int cutBottom = -1;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
            try {
                WindowMetrics metrics = windowManager.getCurrentWindowMetrics();
                Rect b = metrics.getBounds();
                if (b.width() > 0 && b.height() > 0) {
                    screenW = b.width();
                    screenH = b.height();
                }
                WindowInsets insets = metrics.getWindowInsets();
                DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null && !cutout.getBoundingRects().isEmpty()) {
                    Rect first = cutout.getBoundingRects().get(0);
                    cutCenterX = first.centerX();
                    cutTop = first.top;
                    cutBottom = first.bottom;
                }
            } catch (Throwable ignored) {
            }
        }

        String astraXml = readFileSafe(AuthConstants.ASTRA_ISLAND_PREFS_PATH);
        return CutoutGeometry.fromAstraXmlOrFallback(
                astraXml, screenW, screenH, density, cutCenterX, cutTop, cutBottom);
    }

    /**
     * 包孔模式可选增强：同在 com.android.systemui 进程内通过 WindowManagerGlobal
     * 按窗口标题 "AstraIsland" 定位星流根 View（不依赖任何混淆类名），
     * 仅在检测到其 VISIBLE 且宽度大于卡片宽度时做临时 alpha=0f。
     */
    private void maybeFadeAstraIslandOnMain(int cardWidthPx) {
        restoreAstraIslandOnMain();
        try {
            Class<?> wmgCls = Class.forName("android.view.WindowManagerGlobal");
            Method getInst = wmgCls.getDeclaredMethod("getInstance");
            getInst.setAccessible(true);
            Object wmg = getInst.invoke(null);
            if (wmg == null) return;

            Field viewsField = wmgCls.getDeclaredField("mViews");
            Field paramsField = wmgCls.getDeclaredField("mParams");
            viewsField.setAccessible(true);
            paramsField.setAccessible(true);

            Object viewsObj = viewsField.get(wmg);
            Object paramsObj = paramsField.get(wmg);
            if (!(viewsObj instanceof List) || !(paramsObj instanceof List)) return;

            List<?> views = (List<?>) viewsObj;
            List<?> params = (List<?>) paramsObj;
            int count = Math.min(views.size(), params.size());

            for (int i = 0; i < count; i++) {
                Object pObj = params.get(i);
                Object vObj = views.get(i);
                if (!(pObj instanceof WindowManager.LayoutParams) || !(vObj instanceof View)) {
                    continue;
                }
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) pObj;
                CharSequence title = lp.getTitle();
                if (title != null && AuthConstants.ASTRA_ISLAND_WINDOW_TITLE.equals(title.toString())) {
                    View astraView = (View) vObj;
                    if (astraView.getVisibility() == View.VISIBLE && astraView.getWidth() > cardWidthPx) {
                        float orig = astraView.getAlpha();
                        fadedAstraOriginalAlpha = orig <= 0f ? 1f : orig;
                        fadedAstraViewRef = new WeakReference<>(astraView);
                        astraView.setAlpha(0f);
                        Log.d(TAG, "faded AstraIsland temporarily, origAlpha=" + fadedAstraOriginalAlpha);
                    }
                    break;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "maybeFadeAstraIsland skipped: " + t.getMessage());
        }
    }

    private void restoreAstraIslandOnMain() {
        WeakReference<View> ref = fadedAstraViewRef;
        fadedAstraViewRef = null;
        if (ref == null) return;
        View v = ref.get();
        if (v != null) {
            try {
                v.setAlpha(fadedAstraOriginalAlpha > 0f ? fadedAstraOriginalAlpha : 1f);
            } catch (Throwable ignored) {
            }
        }
        fadedAstraOriginalAlpha = 1f;
    }

    private void restoreNativeIconOnMain() {
        WeakReference<View> ref = hiddenNativeIconRef;
        hiddenNativeIconRef = null;
        if (ref == null) return;
        View v = ref.get();
        if (v != null) {
            try {
                v.setAlpha(hiddenNativeIconOriginalAlpha > 0f ? hiddenNativeIconOriginalAlpha : 1f);
            } catch (Throwable ignored) {
            }
        }
        hiddenNativeIconOriginalAlpha = 1f;
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }

    private static String readFileSafe(String path) {
        File f = new File(path);
        if (!f.exists() || !f.canRead()) return null;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
