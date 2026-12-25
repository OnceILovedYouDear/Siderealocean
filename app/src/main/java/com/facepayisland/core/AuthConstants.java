package com.facepayisland.core;

/**
 * ColorOS 17 / Android 17 BiometricPrompt 与星流 FACE_CARD 视觉基线常量。
 * 严格保持纯 Java（零 android.* 依赖）供全量 JUnit 单元测试直接引用。
 */
public final class AuthConstants {

    private AuthConstants() {}

    // ── BiometricAuthenticator Modality ──
    public static final int MODALITY_FINGERPRINT = 2;
    public static final int MODALITY_FACE = 8;

    // ── 真机默认 Face 传感器 ID（动态读取 mFaceProps 失败时兜底） ──
    public static final int DEFAULT_FACE_SENSOR_ID = 4;

    // ── BiometricConstants Error Codes（SystemUI AuthController.onBiometricError 实证） ──
    public static final int ERROR_HW_UNAVAILABLE = 1;
    public static final int ERROR_UNABLE_TO_PROCESS = 2;
    public static final int ERROR_TIMEOUT = 3;
    public static final int ERROR_CANCELED = 5;
    public static final int ERROR_LOCKOUT = 7;
    public static final int ERROR_VENDOR = 8;
    public static final int ERROR_LOCKOUT_PERMANENT = 9;
    public static final int ERROR_RE_ENROLL = 16;
    public static final int ERROR_BIOMETRIC_PAUSED_REJECTED = 100;

    // ── BiometricPrompt Dismissed Reasons（framework.jar 静态池实证） ──
    public static final int DISMISSED_REASON_BIOMETRIC_CONFIRMED = 1;
    public static final int DISMISSED_REASON_NEGATIVE = 2;
    public static final int DISMISSED_REASON_USER_CANCEL = 3;
    public static final int DISMISSED_REASON_BIOMETRIC_CONFIRM_NOT_REQUIRED = 4;
    public static final int DISMISSED_REASON_ERROR = 5;
    public static final int DISMISSED_REASON_SERVER_REQUESTED = 6;
    public static final int DISMISSED_REASON_CREDENTIAL_CONFIRMED = 7;
    public static final int DISMISSED_REASON_CONTENT_VIEW_MORE_OPTIONS = 8;
    public static final int DISMISSED_REASON_ERROR_NO_WM = 9;
    public static final int DISMISSED_REASON_FALLBACK_OPTION_BASE = 20;
    public static final int DISMISSED_REASON_FALLBACK_OPTION_MAX = 24;

    // ── 窗口层级与标记常量（星流 Lxw1 实证） ──
    public static final int WINDOW_TYPE_NAVIGATION_BAR_PANEL = 2024;
    public static final int WINDOW_TYPE_SYSTEM_ERROR = 2010;
    public static final int WINDOW_TYPE_STATUS_BAR_SUB_PANEL = 2017;
    /** 透传触摸、不抢焦点、铺满含状态栏区域、硬件加速。 */
    public static final int OVERLAY_WINDOW_FLAGS = 0x01080338;
    /** 星流主岛窗口标题（用于包孔模式与桥接二级定位）。 */
    public static final String ASTRA_ISLAND_WINDOW_TITLE = "AstraIsland";
    /** 星流包名与实证版本号。 */
    public static final String ASTRA_PACKAGE_NAME = "com.astraflow.tool";
    public static final long ASTRA_VERSION_CODE_V2314 = 2030104L;
    /** 星流主岛在 SystemUI 进程内注册的属性键（Lww1.onAttachedToWindow 实证）。 */
    public static final String ASTRA_PROP_ACTIVE = "com.astraisland.runtime.astraflow.active.v1";
    public static final String ASTRA_PROP_WINDOW_VIEW = "com.astraisland.windowMotionView";
    /** 星流几何配置文件路径。 */
    public static final String ASTRA_ISLAND_PREFS_PATH =
            "/data/data/com.astraflow.tool/shared_prefs/island_app.xml";
    /** 星流 Lby0.Ol1_(5) 优雅取消码（跳过 isKeyguardShowing 检查）。 */
    public static final int ASTRA_BRIDGE_CANCEL_CODE = 5;
    /** 星流桥接成功动画 IOIlI() 播完后的自调度复位时长（670+240ms + 裕量）。 */
    public static final long ASTRA_BRIDGE_SUCCESS_RESET_MS = 1200L;
    /** 星流桥接失败抖动退场后的自调度复位时长（480ms 抖动 + 裕量）。 */
    public static final long ASTRA_BRIDGE_FAIL_DISMISS_RESET_MS = 900L;
    /** 触发源 B（前摄原生刷脸）独立会话 ID 基址，避免与系统 BiometricPrompt requestId 冲突。 */
    public static final long CAMERA_FACE_SESSION_BASE = 0x4650_0000_0000L;

    // ── v0.3.x 静默隐身系统弹窗 & 微信纯面部支付常量 ──
    public static final String WECHAT_PACKAGE_NAME = "com.tencent.mm";
    public static final String SILENT_DIALOG_TITLE_MARKER = "FacePayIsland";
    /** 中性系统验证文案，彻底消除跨进程模块特征字符串。 */
    public static final String WECHAT_FACE_PAY_PROMPT_TITLE = "面容验证";
    public static final String WECHAT_FACE_PAY_NEGATIVE_TEXT = "使用密码";
    /** 静默无弹窗纯人脸扫描超时（6s 后自动退回手输密码键盘防卡死）。 */
    public static final long SILENT_FACE_SCAN_TIMEOUT_MS = 6000L;
    /** 静默模式下扫脸失败播完 480ms 抖动后的退场延迟（550ms 后关窗回键盘）。 */
    public static final long SILENT_FAIL_FALLBACK_DELAY_MS = 550L;
    /** 微信 Tenpay 键盘拟人化逐位点击间隔范围（ms）。 */
    public static final int HUMAN_KEY_DELAY_MIN_MS = 55;
    public static final int HUMAN_KEY_DELAY_MAX_MS = 110;

    // ── 视觉与动效基线（星流 Lax0 / Lqx0 字节码实证） ──
    public static final float CARD_WIDTH_DP = 120f;
    public static final float CARD_HEIGHT_DP = 96f;
    public static final float CARD_CORNER_DP = 26f;
    public static final float CARD_TOP_DP = 50f;
    public static final float ICON_SCALE = 0.46f;
    public static final float SPRING_BOUNCE = 55f;

    public static final long DETECTING_TIMEOUT_MS = 8000L;
    public static final long CONTENT_FADE_MS = 120L;
    public static final long RESULT_DURATION_MS = 670L;
    public static final long RESULT_HOLD_MS = 240L;
    public static final long DISMISS_CONTENT_MS = 180L;
    public static final long SUCCESS_TOTAL_MS =
            RESULT_DURATION_MS + RESULT_HOLD_MS + DISMISS_CONTENT_MS; // 1090ms
    public static final long SUCCESS_SAFETY_TIMEOUT_MS = 1600L;

    public static final long SHAKE_DURATION_MS = 480L;
    public static final float SHAKE_AMPLITUDE_DP = 10f;
    public static final long SHAKE_DISMISS_SAFETY_TIMEOUT_MS = 1200L;
    public static final long DISMISS_SAFETY_TIMEOUT_MS = 600L;

    // ── 配色（ARGB） ──
    public static final int COLOR_CARD_BG = 0xFF000000;
    public static final int COLOR_DETECT_CYAN = 0xFF38BDF8;
    public static final int COLOR_DETECT_BLUE = 0xFF60A5FA;
    public static final int COLOR_DETECT_WHITE = 0xFFFFFFFF;
    public static final int COLOR_SUCCESS_GREEN = 0xFF30D158;
    public static final int COLOR_FAIL_PINK = 0xFFF18F9E;

    public static boolean isRetryableFaceError(int error) {
        return error == ERROR_BIOMETRIC_PAUSED_REJECTED
                || error == ERROR_TIMEOUT
                || error == ERROR_UNABLE_TO_PROCESS
                || error == ERROR_RE_ENROLL;
    }

    public static boolean isLockoutFaceError(int error) {
        return error == ERROR_LOCKOUT || error == ERROR_LOCKOUT_PERMANENT;
    }

    public static boolean isSuccessDismissReason(int reason) {
        return reason == DISMISSED_REASON_BIOMETRIC_CONFIRM_NOT_REQUIRED
                || reason == DISMISSED_REASON_BIOMETRIC_CONFIRMED;
    }

    /**
     * 星流同款 5 半周期阻尼正弦抖动曲线：sin(t * 5π) * amplitude * (1 - t)。
     *
     * @param progress    进度 [0, 1]
     * @param amplitudePx 峰值振幅（像素）
     * @return 当前水平偏移（像素）
     */
    public static float computeShakeOffset(float progress, float amplitudePx) {
        float t = Math.max(0f, Math.min(1f, progress));
        return (float) (Math.sin(t * 5.0 * Math.PI) * amplitudePx * (1.0f - t));
    }
}
