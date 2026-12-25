package com.facepayisland.core;

/**
 * 模块运行时配置（不可变值对象，纯 Java，零 Android 依赖）。
 *
 * v1.1.0 合规精简：
 * - 彻底移除所有支付密码保存/代填配置与星流内部逆向配置；
 * - 新增 RenderMode 三档合规渲染策略（星河岛官方公开 SDK 0.1.3 / 独立自绘双引擎）；
 * - 静默隐藏系统生物识别弹窗默认关闭（opt-in 高级选项）；
 * - 新增单调 configVersion，彻底杜绝离线修改配置在重连后被远端旧值覆盖。
 */
public final class FacePayConfig {

    public static final String PREFS_GROUP = "facepay_config";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_RENDER_MODE = "render_mode";
    public static final String KEY_TRIGGER_MODE = "trigger_mode";
    public static final String KEY_POSITION_MODE = "position_mode";
    public static final String KEY_NATIVE_CAMERA_FACE_ENABLED = "native_camera_face_enabled";
    public static final String KEY_HIDE_NATIVE_ICON_PURE_FACE = "hide_native_icon_pure_face";
    public static final String KEY_SILENT_HIDE_FACE_PAY_DIALOG = "silent_hide_face_pay_dialog";
    public static final String KEY_TIMEOUT_MS = "timeout_ms";
    public static final String KEY_CONFIG_VERSION = "config_version";

    // 旧版敏感/废弃键名（仅用于升级同步时主动擦除远端与本地遗留，不再读取业务含义）
    public static final String LEGACY_KEY_WECHAT_FACE_PAY = "wechat_face_pay_enabled";
    public static final String LEGACY_KEY_WECHAT_PWD_ENVELOPE = "wechat_pwd_envelope";
    public static final String LEGACY_KEY_PREFER_ASTRA_NATIVE = "prefer_astraflow_native";
    public static final String LEGACY_KEY_FADE_ASTRA_ON_WRAP = "fade_astra_on_wrap";
    public static final String LEGACY_KEY_SILENT_HIDE_SYSTEM_DIALOG = "silent_hide_system_dialog";
    public static final String LEGACY_KEY_SILENT_HIDE_ALL = "silent_hide_all_face_pay_dialog";

    public enum RenderMode {
        /** 默认推荐：优先使用星河岛官方公开 SDK 0.1.3 投岛，未安装/未就绪/未授权时自动回退独立自绘。 */
        OFFICIAL_SDK_WITH_FALLBACK("official_sdk_with_fallback"),
        /** 仅使用星河岛官方公开 SDK 0.1.3 投岛（不挂载 SystemUI 自绘浮层）。 */
        OFFICIAL_SDK_ONLY("official_sdk_only"),
        /** 仅使用基于系统 DisplayCutout 的独立自绘 60/120fps Face ID 动效卡片。 */
        OVERLAY_ONLY("overlay_only");

        public final String wireValue;

        RenderMode(String wireValue) {
            this.wireValue = wireValue;
        }

        public static RenderMode fromWire(String raw) {
            if (OFFICIAL_SDK_ONLY.wireValue.equalsIgnoreCase(raw)) {
                return OFFICIAL_SDK_ONLY;
            }
            if (OVERLAY_ONLY.wireValue.equalsIgnoreCase(raw)) {
                return OVERLAY_ONLY;
            }
            return OFFICIAL_SDK_WITH_FALLBACK;
        }
    }

    public enum TriggerMode {
        /** 支付优先模式（默认）：命中主流支付/银行包名或 PromptInfo 支付关键词。 */
        PAYMENT_FIRST("payment_first"),
        /** 全非系统应用模式：除系统与锁屏外所有用户应用的人脸 BiometricPrompt 均触发。 */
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
        /** 摄像头下方居中展开（默认，避免遮挡前置挖孔与顶部状态带）。 */
        BELOW_CUTOUT("below_cutout"),
        /** 居中包孔模式（包裹前置摄像头挖孔，不修改任何第三方窗口透明度）。 */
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
    public final RenderMode renderMode;
    public final TriggerMode triggerMode;
    public final PositionMode positionMode;
    public final boolean nativeCameraFaceEnabled;
    public final boolean hideNativeIconPureFace;
    public final boolean silentHideFacePayDialog;
    public final long timeoutMs;
    public final long configVersion;

    public FacePayConfig(boolean enabled,
                         RenderMode renderMode,
                         TriggerMode triggerMode,
                         PositionMode positionMode,
                         boolean nativeCameraFaceEnabled,
                         boolean hideNativeIconPureFace,
                         boolean silentHideFacePayDialog,
                         long timeoutMs,
                         long configVersion) {
        this.enabled = enabled;
        this.renderMode = renderMode == null ? RenderMode.OFFICIAL_SDK_WITH_FALLBACK : renderMode;
        this.triggerMode = triggerMode == null ? TriggerMode.PAYMENT_FIRST : triggerMode;
        this.positionMode = positionMode == null ? PositionMode.BELOW_CUTOUT : positionMode;
        this.nativeCameraFaceEnabled = nativeCameraFaceEnabled;
        this.hideNativeIconPureFace = hideNativeIconPureFace;
        this.silentHideFacePayDialog = silentHideFacePayDialog;
        this.timeoutMs = clampTimeout(timeoutMs);
        this.configVersion = Math.max(0L, configVersion);
    }

    public static FacePayConfig defaults() {
        return new FacePayConfig(
                true,
                RenderMode.OFFICIAL_SDK_WITH_FALLBACK,
                TriggerMode.PAYMENT_FIRST,
                PositionMode.BELOW_CUTOUT,
                true,
                false,
                false,
                AuthConstants.DETECTING_TIMEOUT_MS,
                0L
        );
    }

    public FacePayConfig withEnabled(boolean v) {
        return new FacePayConfig(v, renderMode, triggerMode, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withRenderMode(RenderMode v) {
        return new FacePayConfig(enabled, v, triggerMode, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withTriggerMode(TriggerMode v) {
        return new FacePayConfig(enabled, renderMode, v, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withPositionMode(PositionMode v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, v,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withNativeCameraFaceEnabled(boolean v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, positionMode,
                v, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withHideNativeIconPureFace(boolean v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, positionMode,
                nativeCameraFaceEnabled, v,
                silentHideFacePayDialog, timeoutMs, configVersion);
    }

    public FacePayConfig withSilentHideFacePayDialog(boolean v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                v, timeoutMs, configVersion);
    }

    public FacePayConfig withTimeoutMs(long v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, v, configVersion);
    }

    public FacePayConfig withConfigVersion(long v) {
        return new FacePayConfig(enabled, renderMode, triggerMode, positionMode,
                nativeCameraFaceEnabled, hideNativeIconPureFace,
                silentHideFacePayDialog, timeoutMs, v);
    }

    private static long clampTimeout(long ms) {
        if (ms < 2000L) return 2000L;
        if (ms > 30000L) return 30000L;
        return ms;
    }

    @Override
    public String toString() {
        return "FacePayConfig{enabled=" + enabled
                + ", render=" + renderMode.wireValue
                + ", trigger=" + triggerMode.wireValue
                + ", pos=" + positionMode.wireValue
                + ", camFace=" + nativeCameraFaceEnabled
                + ", hidePureFace=" + hideNativeIconPureFace
                + ", silentDlg=" + silentHideFacePayDialog
                + ", timeoutMs=" + timeoutMs
                + ", ver=" + configVersion + "}";
    }
}
