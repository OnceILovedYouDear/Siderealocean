package com.facepayisland.core;

/**
 * SystemUI 静默隐身原生底部弹窗 + 0 屏下指纹光斑策略门控（纯 Java，零 Android 依赖）。
 *
 * v0.3.1 升级为无跨进程特征串的结构化判定：
 * 1. 红线：纯指纹 [1]（sensorIds 不含人脸 ID）永远 100% 原样放行，绝不隐身、绝不拦截指纹！
 * 2. 锁屏 / SystemUI 永远不激活静默模式。
 * 3. 默认精准模式（silentHideSystemDialog=true）：
 *    - 结构化匹配：wechatFacePayEnabled && opPackageName == "com.tencent.mm"
 *      && containsFaceSensor && !requireConfirmation && !credentialAllowed
 *      （微信原生 Soter 仅指纹，绝不命中；彻底消除 BiometricPrompt 跨进程特征标题）；
 *    - 向下兼容：微信会话标题含旧标记时亦兼容。
 * 4. 高级开关（silentHideAllFacePayDialog=true）：
 *    对所有通过 PolicyFilter 命中的支付 App 含人脸弹窗均静默隐身。
 */
public final class SilentDialogPolicy {

    private SilentDialogPolicy() {}

    public static boolean shouldSilenceDialog(int[] sensorIds,
                                              int[] faceSensorIds,
                                              boolean credentialAllowed,
                                              boolean requireConfirmation,
                                              String opPackageName,
                                              String title,
                                              String subtitle,
                                              String description,
                                              FacePayConfig config) {
        FacePayConfig cfg = config == null ? FacePayConfig.defaults() : config;
        if (!cfg.enabled) {
            return false;
        }
        if (opPackageName == null || PolicyFilter.isAlwaysExcluded(opPackageName.trim())) {
            return false;
        }
        if (!containsFaceSensor(sensorIds, faceSensorIds)) {
            // 红线：纯指纹 [1] 弹窗永远 100% 原样放行，绝不隐身！
            return false;
        }

        String pkg = opPackageName.trim();

        // 1. 默认精准模式：结构化匹配微信免确认、非凭据、含人脸的纯面部支付会话
        if (cfg.silentHideSystemDialog && AuthConstants.WECHAT_PACKAGE_NAME.equals(pkg)) {
            if (cfg.wechatFacePayEnabled && !requireConfirmation && !credentialAllowed) {
                return true;
            }
            if (title != null && title.contains(AuthConstants.SILENT_DIALOG_TITLE_MARKER)) {
                return true;
            }
        }

        // 2. 高级模式（默认关）：所有命中的支付 App 含人脸弹窗均隐身
        if (cfg.silentHideAllFacePayDialog) {
            PolicyFilter.Decision d = PolicyFilter.evaluate(
                    pkg, title, subtitle, description, cfg.triggerMode);
            return d.allowed;
        }

        return false;
    }

    /** 静默模式下人脸软失败/超时/锁定，均需在播完 480ms 抖动后自动以 reason=2 退回密码键盘。 */
    public static boolean shouldAutoFallbackToPassword(boolean silentMode, int modality, int errorCode) {
        if (!silentMode || modality != AuthConstants.MODALITY_FACE) {
            return false;
        }
        return AuthConstants.isRetryableFaceError(errorCode)
                || AuthConstants.isLockoutFaceError(errorCode);
    }

    /** 静默模式下收敛最大扫描超时至 6000ms，防隐形弹窗久等卡死。 */
    public static long effectiveScanTimeoutMs(boolean silentMode, FacePayConfig config) {
        long base = config == null ? AuthConstants.DETECTING_TIMEOUT_MS : config.timeoutMs;
        return silentMode ? Math.min(base, AuthConstants.SILENT_FACE_SCAN_TIMEOUT_MS) : base;
    }

    public static boolean containsFaceSensor(int[] sensorIds, int[] faceSensorIds) {
        if (sensorIds == null || sensorIds.length == 0) return false;
        int[] effectiveFaceIds = (faceSensorIds != null && faceSensorIds.length > 0)
                ? faceSensorIds
                : new int[]{AuthConstants.DEFAULT_FACE_SENSOR_ID};
        for (int sid : sensorIds) {
            for (int fid : effectiveFaceIds) {
                if (sid == fid) return true;
            }
        }
        return false;
    }
}
