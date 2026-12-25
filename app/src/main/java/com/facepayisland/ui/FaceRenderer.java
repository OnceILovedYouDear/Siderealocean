package com.facepayisland.ui;

import android.view.View;

import com.facepayisland.core.AuthStateMachine;
import com.facepayisland.core.FacePayConfig;

import java.util.List;

/**
 * 支付人脸动画渲染统一抽象接口。
 *
 * 实现层：
 * - CompositeFaceRenderer：默认优先通过 AstraFlowFaceBridge 直驱星流本体原生人脸动画，
 *   任意 5 种不可用/降级条件发生时无缝回退 OverlayController 独立自绘层。
 */
public interface FaceRenderer {

    /** 派发触发源 A（BiometricPrompt / AuthController）状态机指令。 */
    void dispatch(List<AuthStateMachine.Command> commands, FacePayConfig config);

    /** 仅纯人脸 [4] 弹窗且开关开启时，将原生 id/biometric_icon 设为 alpha=0f。 */
    void hidePureFaceNativeIcon(View iconView);

    /** 触发源 B（支付宝 FaceXActivity / 微信原生刷脸前摄）开启扫描动画。 */
    void startNativeCameraScan(long sessionId, FacePayConfig config);

    /** 触发源 B 优雅收起扫描动画（不造假绿勾）。 */
    void stopNativeCameraScan(long sessionId, FacePayConfig config);

    /** 锁屏/息屏态变化通知，用于立即释放星流归属权，100% 让路原版锁屏人脸。 */
    void onKeyguardOrScreenOff();

    /** 模块热重载或异常退出时的强制清理。 */
    void forceCleanup();
}
