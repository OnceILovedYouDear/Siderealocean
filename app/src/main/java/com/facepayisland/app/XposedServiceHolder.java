package com.facepayisland.app;

import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

import com.facepayisland.BuildConfig;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.libxposed.service.IXposedScopeCallback;
import io.github.libxposed.service.IXposedService;

/**
 * 持有 LSPosed 框架推送的 IXposedService binder。
 * 提供激活状态查询、作用域校验/申请以及 libxposed API 102 RemotePreferences 底层读写通道。
 */
public final class XposedServiceHolder {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayXposed" : "System";
    private static volatile IXposedService sService;
    private static final CopyOnWriteArrayList<Runnable> sListeners = new CopyOnWriteArrayList<>();

    private XposedServiceHolder() {}

    static void onBinder(IBinder binder) {
        if (binder == null) return;
        try {
            sService = IXposedService.Stub.asInterface(binder);
            Log.i(TAG, "XposedService connected");
            for (Runnable r : sListeners) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "XposedService binder fail", t);
        }
    }

    public static void addListener(Runnable listener) {
        if (listener != null) {
            sListeners.addIfAbsent(listener);
        }
    }

    public static void removeListener(Runnable listener) {
        if (listener != null) {
            sListeners.remove(listener);
        }
    }

    public static boolean available() {
        IXposedService svc = sService;
        return svc != null && svc.asBinder() != null && svc.asBinder().isBinderAlive();
    }

    public static String getFrameworkSummary() {
        IXposedService svc = sService;
        if (svc == null) return "未连接";
        try {
            return svc.getFrameworkName() + " " + svc.getFrameworkVersion()
                    + " (API " + svc.getApiVersion() + ")";
        } catch (Throwable t) {
            return "连接异常";
        }
    }

    public static List<String> getScope() {
        IXposedService svc = sService;
        if (svc == null) return Collections.emptyList();
        try {
            List<String> list = svc.getScope();
            return list == null ? Collections.emptyList() : list;
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    public static boolean isSystemUiInScope() {
        return getScope().contains("com.android.systemui");
    }

    public static boolean isWeChatInScope() {
        return getScope().contains("com.tencent.mm");
    }

    public static void requestSystemUiScope(IXposedScopeCallback callback) {
        requestPackagesScope(Collections.singletonList("com.android.systemui"), callback);
    }

    public static void requestPackagesScope(List<String> packages, IXposedScopeCallback callback) {
        IXposedService svc = sService;
        if (svc == null) throw new IllegalStateException("XposedService not connected");
        try {
            svc.requestScope(packages, callback);
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /**
     * 读取 libxposed API 102 RemotePreferences（LSPosed 2.2.2 实证线协议：
     * requestRemotePreferences(group) → Bundle.getSerializable("map")）。
     */
    @SuppressWarnings({"unchecked", "deprecation"})
    public static Map<String, Object> readRemotePreferences(String group) {
        IXposedService svc = sService;
        if (svc == null) return null;
        try {
            Bundle b = svc.requestRemotePreferences(group);
            if (b == null) return null;
            Object raw = b.getSerializable("map");
            if (raw instanceof Map) {
                Map<?, ?> m = (Map<?, ?>) raw;
                Map<String, Object> copy = new HashMap<>();
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (e.getKey() instanceof String) {
                        copy.put((String) e.getKey(), e.getValue());
                    }
                }
                return copy;
            }
            return Collections.emptyMap();
        } catch (Throwable t) {
            Log.w(TAG, "readRemotePreferences fail: " + t.getMessage());
            return null;
        }
    }

    /**
     * 写入 libxposed API 102 RemotePreferences（LSPosed 2.2.2 实证线协议：
     * Bundle diff.putSerializable("put", HashMap) → updateRemotePreferences(group, diff)）。
     */
    public static boolean writeRemotePreferences(String group, HashMap<String, Object> values) {
        IXposedService svc = sService;
        if (svc == null || values == null) return false;
        try {
            Bundle diff = new Bundle();
            diff.putSerializable("put", values);
            svc.updateRemotePreferences(group, diff);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "writeRemotePreferences fail: " + t.getMessage());
            return false;
        }
    }
}
