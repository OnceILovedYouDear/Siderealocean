package com.facepayisland.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.AuthStateMachine;
import com.facepayisland.core.FacePayConfig;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 组合人脸动效渲染编排器：
 * - 当 config.preferAstraFlowNative == true（默认）：优先通过 AstraFlowFaceBridge
 *   直驱星流本体原生人脸动画（共享全部 31 套主题）；
 * - 当遇到任意 5 种不可用条件（星流未安装/未激活、关闭人脸岛、探测失败、游戏模式句柄为 0、异常）
 *   或用户选择自绘模式时，无缝降级到既有 OverlayController + FacePayOverlayView；
 * - 锁屏态优先让路星流原生锁屏人脸解锁，绝不覆盖锁屏、绝不误杀锁屏会话。
 */
public final class CompositeFaceRenderer implements FaceRenderer {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayRenderer" : "System";

    private enum ActiveBackend {
        NONE,
        ASTRAFLOW,
        OVERLAY
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AstraFlowFaceBridge astraBridge;
    private final OverlayController overlayController;
    private final OverlayController.SessionEventSink sink;

    private ActiveBackend sourceABackend = ActiveBackend.NONE;
    private long sourceASessionId = -1L;

    private ActiveBackend cameraBackend = ActiveBackend.NONE;
    private long cameraSessionId = -1L;

    private Runnable sourceATimeoutTask;

    public CompositeFaceRenderer(Context systemUiContext, OverlayController.SessionEventSink sink) {
        this.sink = sink;
        this.astraBridge = new AstraFlowFaceBridge(systemUiContext);
        this.overlayController = new OverlayController(systemUiContext, createOverlayProxySink());
    }

    static boolean isCameraFaceSessionId(long requestId) {
        return requestId >= AuthConstants.CAMERA_FACE_SESSION_BASE;
    }

    static List<AuthStateMachine.Command> buildCameraOverlayStopCommands(long sessionId) {
        return Arrays.asList(
                AuthStateMachine.Command.dismissImmediate(sessionId, "camera_face_stop"),
                AuthStateMachine.Command.scheduleTimeout(sessionId, AuthConstants.DISMISS_SAFETY_TIMEOUT_MS)
        );
    }

    static List<AuthStateMachine.Command> buildCameraOverlayCleanupCommands(long sessionId) {
        return Arrays.asList(
                AuthStateMachine.Command.cancelTimeout(sessionId),
                AuthStateMachine.Command.removeOverlay(sessionId)
        );
    }

    enum OverlaySinkRoute {
        FORWARD_TO_SOURCE_A,
        REMOVE_CAMERA_OVERLAY,
        IGNORE_STALE_CAMERA
    }

    static OverlaySinkRoute routeOverlayEvent(long requestId,
                                              boolean sourceAUsingOverlay,
                                              boolean cameraUsingOverlay,
                                              long activeCameraSessionId) {
        if (!isCameraFaceSessionId(requestId)) {
            return OverlaySinkRoute.FORWARD_TO_SOURCE_A;
        }
        if (sourceAUsingOverlay) {
            return OverlaySinkRoute.IGNORE_STALE_CAMERA;
        }
        if (cameraUsingOverlay && activeCameraSessionId >= 0L && activeCameraSessionId != requestId) {
            return OverlaySinkRoute.IGNORE_STALE_CAMERA;
        }
        return OverlaySinkRoute.REMOVE_CAMERA_OVERLAY;
    }

    /**
     * 为 OverlayController 包装一层代理 Sink：
     * 触发源 B（sessionId >= CAMERA_FACE_SESSION_BASE）降级走 OVERLAY 退场或 600ms 兜底超时时，
     * 直接对 overlayController 下发 [CANCEL_TIMEOUT, REMOVE_OVERLAY] 卸载窗口并恢复星流 alpha=1f，
     * 绝不转发给处于 IDLE 的触发源 A stateMachine 造成窗口永久泄漏。
     */
    private OverlayController.SessionEventSink createOverlayProxySink() {
        return new OverlayController.SessionEventSink() {
            @Override
            public void onTimeoutFired(long requestId) {
                OverlaySinkRoute route = routeOverlayEvent(
                        requestId,
                        sourceABackend == ActiveBackend.OVERLAY,
                        cameraBackend == ActiveBackend.OVERLAY,
                        cameraSessionId);
                if (route == OverlaySinkRoute.FORWARD_TO_SOURCE_A) {
                    sink.onTimeoutFired(requestId);
                } else if (route == OverlaySinkRoute.REMOVE_CAMERA_OVERLAY) {
                    cleanupCameraOverlayOnMain(requestId);
                }
            }

            @Override
            public void onSuccessAnimFinished(long requestId) {
                OverlaySinkRoute route = routeOverlayEvent(
                        requestId,
                        sourceABackend == ActiveBackend.OVERLAY,
                        cameraBackend == ActiveBackend.OVERLAY,
                        cameraSessionId);
                if (route == OverlaySinkRoute.FORWARD_TO_SOURCE_A) {
                    sink.onSuccessAnimFinished(requestId);
                } else if (route == OverlaySinkRoute.REMOVE_CAMERA_OVERLAY) {
                    cleanupCameraOverlayOnMain(requestId);
                }
            }

            @Override
            public void onDismissAnimFinished(long requestId) {
                OverlaySinkRoute route = routeOverlayEvent(
                        requestId,
                        sourceABackend == ActiveBackend.OVERLAY,
                        cameraBackend == ActiveBackend.OVERLAY,
                        cameraSessionId);
                if (route == OverlaySinkRoute.FORWARD_TO_SOURCE_A) {
                    sink.onDismissAnimFinished(requestId);
                } else if (route == OverlaySinkRoute.REMOVE_CAMERA_OVERLAY) {
                    cleanupCameraOverlayOnMain(requestId);
                }
            }
        };
    }

    private void cleanupCameraOverlayOnMain(long sessionId) {
        if (cameraBackend == ActiveBackend.OVERLAY && cameraSessionId == sessionId) {
            cameraBackend = ActiveBackend.NONE;
            cameraSessionId = -1L;
        }
        overlayController.dispatch(buildCameraOverlayCleanupCommands(sessionId), FacePayConfig.defaults());
    }

    @Override
    public void dispatch(List<AuthStateMachine.Command> commands, FacePayConfig config) {
        if (commands == null || commands.isEmpty()) return;
        final FacePayConfig cfg = config == null ? FacePayConfig.defaults() : config;
        runOnMain(() -> {
            for (AuthStateMachine.Command cmd : commands) {
                handleSourceACommandOnMain(cmd, cfg);
            }
        });
    }

    @Override
    public void hidePureFaceNativeIcon(View iconView) {
        overlayController.hidePureFaceNativeIcon(iconView);
    }

    @Override
    public void startNativeCameraScan(long sessionId, FacePayConfig config) {
        final FacePayConfig cfg = config == null ? FacePayConfig.defaults() : config;
        runOnMain(() -> {
            // 清理前一次可能未闭环的触发源 B 渲染
            stopNativeCameraScanInternal(cameraSessionId, cfg);

            if (cfg.preferAstraFlowNative) {
                AstraFlowFaceBridge.StartOutcome outcome =
                        astraBridge.startDetectingOnMain(sessionId, false);
                if (outcome == AstraFlowFaceBridge.StartOutcome.STARTED_V2314
                        || outcome == AstraFlowFaceBridge.StartOutcome.STARTED_DYNAMIC) {
                    cameraBackend = ActiveBackend.ASTRAFLOW;
                    cameraSessionId = sessionId;
                    Log.d(TAG, "SourceB started via " + outcome + " sid=" + sessionId);
                    return;
                }
                if (outcome == AstraFlowFaceBridge.StartOutcome.YIELD_TO_KEYGUARD) {
                    cameraBackend = ActiveBackend.NONE;
                    cameraSessionId = -1L;
                    return;
                }
            }

            // 无缝降级自绘 Overlay
            cameraBackend = ActiveBackend.OVERLAY;
            cameraSessionId = sessionId;
            Log.d(TAG, "SourceB started via FALLBACK_OVERLAY sid=" + sessionId);
            overlayController.dispatch(
                    Collections.singletonList(
                            AuthStateMachine.Command.showDetecting(sessionId, false, "native_camera")),
                    cfg);
        });
    }

    @Override
    public void stopNativeCameraScan(long sessionId, FacePayConfig config) {
        final FacePayConfig cfg = config == null ? FacePayConfig.defaults() : config;
        runOnMain(() -> stopNativeCameraScanInternal(sessionId, cfg));
    }

    @Override
    public void onKeyguardOrScreenOff() {
        runOnMain(() -> {
            // 立刻放弃星流归属权，100% 让路原版锁屏人脸
            astraBridge.onKeyguardOrScreenOffOnMain();
            if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                cancelSourceATimeout();
                sourceABackend = ActiveBackend.NONE;
                sourceASessionId = -1L;
            }
            if (cameraBackend == ActiveBackend.ASTRAFLOW) {
                cameraBackend = ActiveBackend.NONE;
                cameraSessionId = -1L;
            } else if (cameraBackend == ActiveBackend.OVERLAY) {
                cameraBackend = ActiveBackend.NONE;
                cameraSessionId = -1L;
                overlayController.forceCleanup();
            }
        });
    }

    @Override
    public void forceCleanup() {
        runOnMain(() -> {
            cancelSourceATimeout();
            if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                astraBridge.cancelGracefulOnMain(sourceASessionId);
            }
            if (cameraBackend == ActiveBackend.ASTRAFLOW) {
                astraBridge.cancelGracefulOnMain(cameraSessionId);
            }
            astraBridge.releaseOwnershipOnly();
            sourceABackend = ActiveBackend.NONE;
            sourceASessionId = -1L;
            cameraBackend = ActiveBackend.NONE;
            cameraSessionId = -1L;
            overlayController.forceCleanup();
        });
    }

    private void stopNativeCameraScanInternal(long sessionId, FacePayConfig cfg) {
        if (cameraBackend == ActiveBackend.NONE) return;
        if (sessionId >= 0L && cameraSessionId >= 0L && sessionId != cameraSessionId) return;

        long sid = cameraSessionId;
        ActiveBackend prev = cameraBackend;
        cameraBackend = ActiveBackend.NONE;
        cameraSessionId = -1L;

        if (prev == ActiveBackend.ASTRAFLOW) {
            astraBridge.cancelGracefulOnMain(sid);
        } else if (prev == ActiveBackend.OVERLAY) {
            overlayController.dispatch(buildCameraOverlayStopCommands(sid), cfg);
        }
    }

    private void handleSourceACommandOnMain(AuthStateMachine.Command cmd, FacePayConfig cfg) {
        switch (cmd.type) {
            case SHOW_DETECTING:
                startSourceADetectingOnMain(cmd, cfg);
                break;

            case SHOW_HELP:
                if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                }
                break;

            case SHOW_SUCCESS:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    final long sid = cmd.requestId;
                    boolean ok = astraBridge.playSuccessOnMain(sid, () -> {
                        if (sourceASessionId == sid && sourceABackend == ActiveBackend.ASTRAFLOW) {
                            sourceABackend = ActiveBackend.NONE;
                            sourceASessionId = -1L;
                        }
                        sink.onSuccessAnimFinished(sid);
                    });
                    if (!ok) {
                        sourceABackend = ActiveBackend.NONE;
                        sourceASessionId = -1L;
                        postSuccessFinished(sid);
                    }
                } else if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                } else {
                    postSuccessFinished(cmd.requestId);
                }
                break;

            case SHOW_FAIL_RETRYABLE:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    astraBridge.playFailRetryableOnMain(cmd.requestId);
                } else if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                }
                break;

            case RESUME_DETECTING:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    // 失败后重试必须调 lOo1o(true) 强开星流新会话；若此时星流不可用则无缝降级自绘
                    AstraFlowFaceBridge.StartOutcome outcome =
                            astraBridge.startDetectingOnMain(cmd.requestId, true);
                    if (outcome == AstraFlowFaceBridge.StartOutcome.FALLBACK_OVERLAY) {
                        sourceABackend = ActiveBackend.OVERLAY;
                        overlayController.dispatch(
                                Collections.singletonList(
                                        AuthStateMachine.Command.showDetecting(
                                                cmd.requestId, false, "retry_fallback")),
                                cfg);
                    } else if (outcome == AstraFlowFaceBridge.StartOutcome.YIELD_TO_KEYGUARD) {
                        sourceABackend = ActiveBackend.NONE;
                        sourceASessionId = -1L;
                    }
                } else if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                }
                break;

            case SHAKE_THEN_DISMISS:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    final long sid = cmd.requestId;
                    boolean ok = astraBridge.playShakeThenDismissOnMain(sid, () -> {
                        if (sourceASessionId == sid && sourceABackend == ActiveBackend.ASTRAFLOW) {
                            sourceABackend = ActiveBackend.NONE;
                            sourceASessionId = -1L;
                        }
                        sink.onDismissAnimFinished(sid);
                    });
                    if (!ok) {
                        sourceABackend = ActiveBackend.NONE;
                        sourceASessionId = -1L;
                        postDismissFinished(sid);
                    }
                } else if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                } else {
                    postDismissFinished(cmd.requestId);
                }
                break;

            case DISMISS_SILENT:
            case DISMISS_IMMEDIATE:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    astraBridge.cancelGracefulOnMain(cmd.requestId);
                    sourceABackend = ActiveBackend.NONE;
                    sourceASessionId = -1L;
                    postDismissFinished(cmd.requestId);
                } else if (sourceABackend == ActiveBackend.OVERLAY) {
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                } else {
                    postDismissFinished(cmd.requestId);
                }
                break;

            case REMOVE_OVERLAY:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    // 仅当会话未自动退场且非 SUCCESS 收尾时调 Ol1_(5)；严禁调 lI_I()
                    if (astraBridge.isOurSessionActive(cmd.requestId)
                            && !astraBridge.isInSuccessOutro()) {
                        astraBridge.cancelGracefulOnMain(cmd.requestId);
                    } else {
                        astraBridge.releaseOwnershipOnly();
                    }
                    sourceABackend = ActiveBackend.NONE;
                    sourceASessionId = -1L;
                }
                // 无论后端如何，确保自绘层及纯人脸原生图标 alpha 100% 恢复
                overlayController.dispatch(Collections.singletonList(cmd), cfg);
                if (sourceABackend == ActiveBackend.OVERLAY) {
                    sourceABackend = ActiveBackend.NONE;
                    sourceASessionId = -1L;
                }
                break;

            case SCHEDULE_TIMEOUT:
                if (sourceABackend == ActiveBackend.ASTRAFLOW) {
                    scheduleSourceATimeout(cmd.requestId, cmd.delayMs);
                } else {
                    cancelSourceATimeout();
                    overlayController.dispatch(Collections.singletonList(cmd), cfg);
                }
                break;

            case CANCEL_TIMEOUT:
                cancelSourceATimeout();
                overlayController.dispatch(Collections.singletonList(cmd), cfg);
                break;

            default:
                break;
        }
    }

    private void startSourceADetectingOnMain(AuthStateMachine.Command cmd, FacePayConfig cfg) {
        // 触发源 A 拥有绝对高优先级：同步清理可能仍在运行的触发源 B
        if (cameraBackend != ActiveBackend.NONE) {
            if (cameraBackend == ActiveBackend.ASTRAFLOW && cfg.preferAstraFlowNative) {
                // 星流会话无缝移交给触发源 A，避免先发 Ol1_(5) 再立刻 lOo1o(true) 引起闪烁
                cameraBackend = ActiveBackend.NONE;
                cameraSessionId = -1L;
            } else {
                stopNativeCameraScanInternal(cameraSessionId, cfg);
            }
        }
        if (sourceABackend == ActiveBackend.ASTRAFLOW && sourceASessionId != cmd.requestId) {
            astraBridge.cancelGracefulOnMain(sourceASessionId);
        }
        cancelSourceATimeout();

        if (cfg.preferAstraFlowNative) {
            AstraFlowFaceBridge.StartOutcome outcome =
                    astraBridge.startDetectingOnMain(cmd.requestId, false);
            if (outcome == AstraFlowFaceBridge.StartOutcome.STARTED_V2314
                    || outcome == AstraFlowFaceBridge.StartOutcome.STARTED_DYNAMIC) {
                sourceABackend = ActiveBackend.ASTRAFLOW;
                sourceASessionId = cmd.requestId;
                return;
            }
            if (outcome == AstraFlowFaceBridge.StartOutcome.YIELD_TO_KEYGUARD) {
                sourceABackend = ActiveBackend.NONE;
                sourceASessionId = -1L;
                return;
            }
        }

        // 无缝降级到独立自绘 Overlay
        sourceABackend = ActiveBackend.OVERLAY;
        sourceASessionId = cmd.requestId;
        Log.d(TAG, "SourceA started via FALLBACK_OVERLAY req=" + cmd.requestId);
        overlayController.dispatch(Collections.singletonList(cmd), cfg);
    }

    private void scheduleSourceATimeout(long requestId, long delayMs) {
        cancelSourceATimeout();
        long safeDelay = Math.max(500L, delayMs);
        sourceATimeoutTask = () -> {
            sourceATimeoutTask = null;
            sink.onTimeoutFired(requestId);
        };
        mainHandler.postDelayed(sourceATimeoutTask, safeDelay);
    }

    private void cancelSourceATimeout() {
        if (sourceATimeoutTask != null) {
            mainHandler.removeCallbacks(sourceATimeoutTask);
            sourceATimeoutTask = null;
        }
    }

    private void postSuccessFinished(long sid) {
        mainHandler.post(() -> sink.onSuccessAnimFinished(sid));
    }

    private void postDismissFinished(long sid) {
        mainHandler.post(() -> sink.onDismissAnimFinished(sid));
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }
}
