package com.facepayisland.core;

/**
 * 模块运行时配置（不可变值对象，纯 Java，零 Android 依赖）。
 */
public final class FacePayConfig {

    public static final String PREFS_GROUP = "facepay_config";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_TRIGGER_MODE = "trigger_mode";
    public static final String KEY_POSITION_MODE = "position_mode";
    public static final String KEY_HIDE_NATIVE_ICON_PURE_FACE = "hide_native_icon_pure_face";
    public static final String KEY_FADE_ASTRA_ON_WRAP = "fade_astra_on_wrap";
    public static final String KEY_TIMEOUT_MS = "timeout_ms";
    /** v0.2.0: 优先复用星流本体原生人脸动画（不可用时无缝降级自绘）。 */
    public static final String KEY_PREFER_ASTRAFLOW_NATIVE = "prefer_astraflow_native";
    /** v0.2.0: 触发源 B — 零侵入监听支付宝 FaceXActivity / 微信原生刷脸前摄。 */
    public static final String KEY_NATIVE_CAMERA_FACE_ENABLED = "native_camera_face_enabled";
    /** v0.3.0: 静默隐藏本模块拉起的系统底部生物识别弹窗并封堵 0 屏下指纹光斑（默认开）。 */
    public static final String KEY_SILENT_HIDE_SYSTEM_DIALOG = "silent_hide_system_dialog";
    /** v0.3.0: 高级开关 — 对所有命中的支付 App 含人脸系统弹窗均静默隐身（默认关）。 */
    public static final String KEY_SILENT_HIDE_ALL_FACE_PAY_DIALOG = "silent_hide_all_face_pay_dialog";
    /** v0.3.0: 微信纯面部支付开关（默认关，录密后开启）。 */
    public static final String KEY_WECHAT_FACE_PAY_ENABLED = "wechat_face_pay_enabled";
    /** v0.3.0: 微信支付 6 位密码的 AES-256-GCM 密文信封（绝不输出到日志）。 */
    public static final String KEY_WECHAT_PWD_ENVELOPE = "wechat_pwd_envelope";

    public enum TriggerMode {
        /** 支付优先模式（默认）：命中主流支付/银行包名或 PromptInfo 支付关键词。 */
        PAYMENT_FIRST("payment_first"),
        /** 全非系统应用模式：除系统与锁屏外所有应用的人脸 BiometricPrompt 均触发。 */
        ALL_NON_SYSTEM("all_non_system");

        public final String wireValue;

        TriggerMode(String wireValue) {
            this.wireValue = wireValue;
        }

        public static TriggerMode fromWire(String raw) {
            if (ALL_NON_SYSTEM.wireValue.equalsIgnoreCase(raw)) {
                return ALL_NON_SYSTEM;
            }
            return PAYMENT_FIRST;
        }
    }

    public enum PositionMode {
        /** 摄像头下方居中展开（默认，零侵入避让星流宽胶囊）。 */
        BELOW_CUTOUT("below_cutout"),
        /** 居中包孔模式（包裹前摄挖孔，必要时可临时淡隐星流宽胶囊）。 */
        WRAP_CUTOUT("wrap_cutout");

        public final String wireValue;

        PositionMode(String wireValue) {
            this.wireValue = wireValue;
        }

        public static PositionMode fromWire(String raw) {
            if (WRAP_CUTOUT.wireValue.equalsIgnoreCase(raw)) {
                return WRAP_CUTOUT;
            }
            return BELOW_CUTOUT;
        }
    }

    public final boolean enabled;
    public final TriggerMode triggerMode;
    public final PositionMode positionMode;
    public final boolean hideNativeIconPureFace;
    public final boolean fadeAstraIslandOnWrap;
    public final long timeoutMs;
    public final boolean preferAstraFlowNative;
    public final boolean nativeCameraFaceEnabled;
    public final boolean silentHideSystemDialog;
    public final boolean silentHideAllFacePayDialog;
    public final boolean wechatFacePayEnabled;
    public final String wechatPwdEnvelope;

    public FacePayConfig(boolean enabled,
                         TriggerMode triggerMode,
                         PositionMode positionMode,
                         boolean hideNativeIconPureFace,
                         boolean fadeAstraIslandOnWrap,
                         long timeoutMs) {
        this(enabled, triggerMode, positionMode, hideNativeIconPureFace,
                fadeAstraIslandOnWrap, timeoutMs, true, true, true, false, false, "");
    }

    public FacePayConfig(boolean enabled,
                         TriggerMode triggerMode,
                         PositionMode positionMode,
                         boolean hideNativeIconPureFace,
                         boolean fadeAstraIslandOnWrap,
                         long timeoutMs,
                         boolean preferAstraFlowNative,
                         boolean nativeCameraFaceEnabled) {
        this(enabled, triggerMode, positionMode, hideNativeIconPureFace,
                fadeAstraIslandOnWrap, timeoutMs, preferAstraFlowNative,
                nativeCameraFaceEnabled, true, false, false, "");
    }

    public FacePayConfig(boolean enabled,
                         TriggerMode triggerMode,
                         PositionMode positionMode,
                         boolean hideNativeIconPureFace,
                         boolean fadeAstraIslandOnWrap,
                         long timeoutMs,
                         boolean preferAstraFlowNative,
                         boolean nativeCameraFaceEnabled,
                         boolean silentHideSystemDialog,
                         boolean silentHideAllFacePayDialog,
                         boolean wechatFacePayEnabled,
                         String wechatPwdEnvelope) {
        this.enabled = enabled;
        this.triggerMode = triggerMode == null ? TriggerMode.PAYMENT_FIRST : triggerMode;
        this.positionMode = positionMode == null ? PositionMode.BELOW_CUTOUT : positionMode;
        this.hideNativeIconPureFace = hideNativeIconPureFace;
        this.fadeAstraIslandOnWrap = fadeAstraIslandOnWrap;
        this.timeoutMs = clampTimeout(timeoutMs);
        this.preferAstraFlowNative = preferAstraFlowNative;
        this.nativeCameraFaceEnabled = nativeCameraFaceEnabled;
        this.silentHideSystemDialog = silentHideSystemDialog;
        this.silentHideAllFacePayDialog = silentHideAllFacePayDialog;
        this.wechatFacePayEnabled = wechatFacePayEnabled;
        this.wechatPwdEnvelope = wechatPwdEnvelope == null ? "" : wechatPwdEnvelope;
    }

    public static FacePayConfig defaults() {
        return new FacePayConfig(
                true,
                TriggerMode.PAYMENT_FIRST,
                PositionMode.BELOW_CUTOUT,
                false,
                true,
                AuthConstants.DETECTING_TIMEOUT_MS,
                true,
                true,
                true,
                false,
                false,
                ""
        );
    }

    public boolean hasWeChatPassword() {
        return PasswordVault.isValidEnvelopeFormat(wechatPwdEnvelope);
    }

    public FacePayConfig withEnabled(boolean v) {
        return new FacePayConfig(v, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withTriggerMode(TriggerMode v) {
        return new FacePayConfig(enabled, v, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withPositionMode(PositionMode v) {
        return new FacePayConfig(enabled, triggerMode, v,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withHideNativeIconPureFace(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                v, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withFadeAstraIslandOnWrap(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, v, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withPreferAstraFlowNative(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                v, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withNativeCameraFaceEnabled(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, v,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withSilentHideSystemDialog(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                v, silentHideAllFacePayDialog,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withSilentHideAllFacePayDialog(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, v,
                wechatFacePayEnabled, wechatPwdEnvelope);
    }

    public FacePayConfig withWechatFacePayEnabled(boolean v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                v, wechatPwdEnvelope);
    }

    public FacePayConfig withWechatPwdEnvelope(String v) {
        return new FacePayConfig(enabled, triggerMode, positionMode,
                hideNativeIconPureFace, fadeAstraIslandOnWrap, timeoutMs,
                preferAstraFlowNative, nativeCameraFaceEnabled,
                silentHideSystemDialog, silentHideAllFacePayDialog,
                wechatFacePayEnabled, v);
    }

    private static long clampTimeout(long ms) {
        if (ms < 2000L) return 2000L;
        if (ms > 30000L) return 30000L;
        return ms;
    }

    @Override
    public String toString() {
        // 严禁在日志或 toString 中输出密文内容，仅输出布尔状态
        return "FacePayConfig{enabled=" + enabled
                + ", trigger=" + triggerMode.wireValue
                + ", pos=" + positionMode.wireValue
                + ", hidePureFace=" + hideNativeIconPureFace
                + ", fadeAstra=" + fadeAstraIslandOnWrap
                + ", preferAstra=" + preferAstraFlowNative
                + ", camFace=" + nativeCameraFaceEnabled
                + ", silentDlg=" + silentHideSystemDialog
                + ", silentAll=" + silentHideAllFacePayDialog
                + ", wxFacePay=" + wechatFacePayEnabled
                + ", hasWxPwd=" + hasWeChatPassword()
                + ", timeoutMs=" + timeoutMs + "}";
    }
}
