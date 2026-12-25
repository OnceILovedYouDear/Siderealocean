package com.facepayisland.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.FacePayConfig;

import java.util.HashMap;
import java.util.Map;

/**
 * 配置存储与双端同步中心（App ↔ SystemUI / WeChat 无 Root 安全同步）。
 */
public final class ConfigStore {

    private static final String LOCAL_PREFS_NAME = FacePayConfig.PREFS_GROUP;

    public static final class SaveResult {
        public final boolean localSaved;
        public final boolean remoteSynced;

        public SaveResult(boolean localSaved, boolean remoteSynced) {
            this.localSaved = localSaved;
            this.remoteSynced = remoteSynced;
        }
    }

    private ConfigStore() {}

    /** App 侧加载配置：若 RemotePreferences 可用则优先合并远端值，否则读本地回退。 */
    public static FacePayConfig loadForApp(Context context) {
        FacePayConfig local = loadLocal(context);
        if (XposedServiceHolder.available()) {
            Map<String, Object> remoteMap =
                    XposedServiceHolder.readRemotePreferences(FacePayConfig.PREFS_GROUP);
            if (remoteMap != null && !remoteMap.isEmpty()) {
                FacePayConfig remote = fromMap(remoteMap);
                saveLocal(context, remote);
                return remote;
            }
            XposedServiceHolder.writeRemotePreferences(FacePayConfig.PREFS_GROUP, toMap(local));
        }
        return local;
    }

    /** App 侧保存配置：始终写本地，若 IXposedService 已连接则实时推送 RemotePreferences。 */
    public static SaveResult saveForApp(Context context, FacePayConfig config) {
        FacePayConfig safe = config == null ? FacePayConfig.defaults() : config;
        boolean localOk = saveLocal(context, safe);
        boolean remoteOk = false;
        if (XposedServiceHolder.available()) {
            remoteOk = XposedServiceHolder.writeRemotePreferences(
                    FacePayConfig.PREFS_GROUP, toMap(safe));
        }
        return new SaveResult(localOk, remoteOk);
    }

    /** SystemUI / WeChat 侧（或本地）从 SharedPreferences 读取不可变配置。 */
    public static FacePayConfig fromSharedPreferences(SharedPreferences sp) {
        if (sp == null) return FacePayConfig.defaults();
        FacePayConfig def = FacePayConfig.defaults();
        boolean enabled = sp.getBoolean(FacePayConfig.KEY_ENABLED, def.enabled);
        String triggerRaw = sp.getString(FacePayConfig.KEY_TRIGGER_MODE, def.triggerMode.wireValue);
        String posRaw = sp.getString(FacePayConfig.KEY_POSITION_MODE, def.positionMode.wireValue);
        boolean hidePureFace = sp.getBoolean(
                FacePayConfig.KEY_HIDE_NATIVE_ICON_PURE_FACE, def.hideNativeIconPureFace);
        boolean fadeAstra = sp.getBoolean(
                FacePayConfig.KEY_FADE_ASTRA_ON_WRAP, def.fadeAstraIslandOnWrap);
        long timeoutMs = sp.getLong(FacePayConfig.KEY_TIMEOUT_MS, AuthConstants.DETECTING_TIMEOUT_MS);
        boolean preferAstra = sp.getBoolean(
                FacePayConfig.KEY_PREFER_ASTRAFLOW_NATIVE, def.preferAstraFlowNative);
        boolean camFace = sp.getBoolean(
                FacePayConfig.KEY_NATIVE_CAMERA_FACE_ENABLED, def.nativeCameraFaceEnabled);
        boolean silentDlg = sp.getBoolean(
                FacePayConfig.KEY_SILENT_HIDE_SYSTEM_DIALOG, def.silentHideSystemDialog);
        boolean silentAll = sp.getBoolean(
                FacePayConfig.KEY_SILENT_HIDE_ALL_FACE_PAY_DIALOG, def.silentHideAllFacePayDialog);
        boolean wxFace = sp.getBoolean(
                FacePayConfig.KEY_WECHAT_FACE_PAY_ENABLED, def.wechatFacePayEnabled);
        String wxPwd = sp.getString(FacePayConfig.KEY_WECHAT_PWD_ENVELOPE, def.wechatPwdEnvelope);
        return new FacePayConfig(
                enabled,
                FacePayConfig.TriggerMode.fromWire(triggerRaw),
                FacePayConfig.PositionMode.fromWire(posRaw),
                hidePureFace,
                fadeAstra,
                timeoutMs,
                preferAstra,
                camFace,
                silentDlg,
                silentAll,
                wxFace,
                wxPwd
        );
    }

    /** 将 RemotePreferences 返回的 Map 反序列化为 FacePayConfig。 */
    public static FacePayConfig fromMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return FacePayConfig.defaults();
        FacePayConfig def = FacePayConfig.defaults();
        boolean enabled = readBool(map, FacePayConfig.KEY_ENABLED, def.enabled);
        String triggerRaw = readString(map, FacePayConfig.KEY_TRIGGER_MODE, def.triggerMode.wireValue);
        String posRaw = readString(map, FacePayConfig.KEY_POSITION_MODE, def.positionMode.wireValue);
        boolean hidePureFace = readBool(map,
                FacePayConfig.KEY_HIDE_NATIVE_ICON_PURE_FACE, def.hideNativeIconPureFace);
        boolean fadeAstra = readBool(map,
                FacePayConfig.KEY_FADE_ASTRA_ON_WRAP, def.fadeAstraIslandOnWrap);
        long timeoutMs = readLong(map, FacePayConfig.KEY_TIMEOUT_MS, def.timeoutMs);
        boolean preferAstra = readBool(map,
                FacePayConfig.KEY_PREFER_ASTRAFLOW_NATIVE, def.preferAstraFlowNative);
        boolean camFace = readBool(map,
                FacePayConfig.KEY_NATIVE_CAMERA_FACE_ENABLED, def.nativeCameraFaceEnabled);
        boolean silentDlg = readBool(map,
                FacePayConfig.KEY_SILENT_HIDE_SYSTEM_DIALOG, def.silentHideSystemDialog);
        boolean silentAll = readBool(map,
                FacePayConfig.KEY_SILENT_HIDE_ALL_FACE_PAY_DIALOG, def.silentHideAllFacePayDialog);
        boolean wxFace = readBool(map,
                FacePayConfig.KEY_WECHAT_FACE_PAY_ENABLED, def.wechatFacePayEnabled);
        String wxPwd = readString(map,
                FacePayConfig.KEY_WECHAT_PWD_ENVELOPE, def.wechatPwdEnvelope);
        return new FacePayConfig(
                enabled,
                FacePayConfig.TriggerMode.fromWire(triggerRaw),
                FacePayConfig.PositionMode.fromWire(posRaw),
                hidePureFace,
                fadeAstra,
                timeoutMs,
                preferAstra,
                camFace,
                silentDlg,
                silentAll,
                wxFace,
                wxPwd
        );
    }

    public static HashMap<String, Object> toMap(FacePayConfig config) {
        FacePayConfig c = config == null ? FacePayConfig.defaults() : config;
        HashMap<String, Object> m = new HashMap<>();
        m.put(FacePayConfig.KEY_ENABLED, c.enabled);
        m.put(FacePayConfig.KEY_TRIGGER_MODE, c.triggerMode.wireValue);
        m.put(FacePayConfig.KEY_POSITION_MODE, c.positionMode.wireValue);
        m.put(FacePayConfig.KEY_HIDE_NATIVE_ICON_PURE_FACE, c.hideNativeIconPureFace);
        m.put(FacePayConfig.KEY_FADE_ASTRA_ON_WRAP, c.fadeAstraIslandOnWrap);
        m.put(FacePayConfig.KEY_TIMEOUT_MS, c.timeoutMs);
        m.put(FacePayConfig.KEY_PREFER_ASTRAFLOW_NATIVE, c.preferAstraFlowNative);
        m.put(FacePayConfig.KEY_NATIVE_CAMERA_FACE_ENABLED, c.nativeCameraFaceEnabled);
        m.put(FacePayConfig.KEY_SILENT_HIDE_SYSTEM_DIALOG, c.silentHideSystemDialog);
        m.put(FacePayConfig.KEY_SILENT_HIDE_ALL_FACE_PAY_DIALOG, c.silentHideAllFacePayDialog);
        m.put(FacePayConfig.KEY_WECHAT_FACE_PAY_ENABLED, c.wechatFacePayEnabled);
        m.put(FacePayConfig.KEY_WECHAT_PWD_ENVELOPE, c.wechatPwdEnvelope);
        return m;
    }

    private static FacePayConfig loadLocal(Context context) {
        try {
            SharedPreferences sp = context.getSharedPreferences(LOCAL_PREFS_NAME, Context.MODE_PRIVATE);
            return fromSharedPreferences(sp);
        } catch (Throwable ignored) {
            return FacePayConfig.defaults();
        }
    }

    private static boolean saveLocal(Context context, FacePayConfig config) {
        try {
            SharedPreferences sp = context.getSharedPreferences(LOCAL_PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putBoolean(FacePayConfig.KEY_ENABLED, config.enabled)
                    .putString(FacePayConfig.KEY_TRIGGER_MODE, config.triggerMode.wireValue)
                    .putString(FacePayConfig.KEY_POSITION_MODE, config.positionMode.wireValue)
                    .putBoolean(FacePayConfig.KEY_HIDE_NATIVE_ICON_PURE_FACE, config.hideNativeIconPureFace)
                    .putBoolean(FacePayConfig.KEY_FADE_ASTRA_ON_WRAP, config.fadeAstraIslandOnWrap)
                    .putLong(FacePayConfig.KEY_TIMEOUT_MS, config.timeoutMs)
                    .putBoolean(FacePayConfig.KEY_PREFER_ASTRAFLOW_NATIVE, config.preferAstraFlowNative)
                    .putBoolean(FacePayConfig.KEY_NATIVE_CAMERA_FACE_ENABLED, config.nativeCameraFaceEnabled)
                    .putBoolean(FacePayConfig.KEY_SILENT_HIDE_SYSTEM_DIALOG, config.silentHideSystemDialog)
                    .putBoolean(FacePayConfig.KEY_SILENT_HIDE_ALL_FACE_PAY_DIALOG, config.silentHideAllFacePayDialog)
                    .putBoolean(FacePayConfig.KEY_WECHAT_FACE_PAY_ENABLED, config.wechatFacePayEnabled)
                    .putString(FacePayConfig.KEY_WECHAT_PWD_ENVELOPE, config.wechatPwdEnvelope)
                    .apply();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean readBool(Map<String, Object> m, String key, boolean fallback) {
        Object v = m.get(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    private static String readString(Map<String, Object> m, String key, String fallback) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : fallback;
    }

    private static long readLong(Map<String, Object> m, String key, long fallback) {
        Object v = m.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        return fallback;
    }
}
