package com.facepayisland.ui;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SystemUI 侧调用本应用官方星河岛 SDK 0.1.3 桥接 Provider 的非阻塞客户端。
 *
 * 稳定性与性能保障：
 * 1. 全部跨进程调用在独立单线程 daemon 后台执行，绝不阻塞 SystemUI 主线程；
 * 2. 内置失败冷却缓存（10s）：若星流未安装、星河岛未启用或未授权外部应用，
 *    立刻熔断并在冷却期内零跨进程开销直接返回未受理，杜绝反复跨进程调用卡顿；
 * 3. 零星流内部类反射、零私有文件读取、零 DEX 扫描。
 */
public final class OfficialIslandIpcClient {

    private static final String TAG = BuildConfig.DEBUG ? "IslandSdkIpc" : "System";
    private static final Uri BRIDGE_URI =
            Uri.parse("content://" + AuthConstants.ISLAND_BRIDGE_AUTHORITY);
    private static final long FAILURE_COOLDOWN_MS = 10_000L;

    public interface StartCallback {
        void onResult(boolean accepted, String state);
    }

    private final Context appContext;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "facepay-island-ipc");
        t.setDaemon(true);
        return t;
    });

    private volatile long cooldownUntilUptimeMs = 0L;
    private volatile String lastFailureState = "UNKNOWN";

    public OfficialIslandIpcClient(Context systemUiContext) {
        this.appContext = systemUiContext.getApplicationContext() != null
                ? systemUiContext.getApplicationContext()
                : systemUiContext;
    }

    /** 检查当前是否处于失败冷却期（纯时间判断，零开销）。 */
    public boolean isInFailureCooldown() {
        return SystemClock.uptimeMillis() < cooldownUntilUptimeMs;
    }

    /** 主动重置冷却（例如用户切换渲染模式或热重载时）。 */
    public void resetCooldown() {
        cooldownUntilUptimeMs = 0L;
    }

    /** 在后台线程异步请求本应用通过官方星河岛 SDK 展示扫描卡片。 */
    public void startAsync(long sessionId,
                           String message,
                           long timeoutMs,
                           StartCallback callback) {
        if (isInFailureCooldown()) {
            notifyCallbackSafe(callback, false, lastFailureState);
            return;
        }
        try {
            worker.execute(() -> {
                Bundle out = invokeProviderSafe(
                        AuthConstants.BRIDGE_METHOD_START, sessionId, message, timeoutMs);
                boolean accepted = out != null
                        && out.getBoolean(AuthConstants.BRIDGE_RESULT_ACCEPTED, false);
                String state = out != null
                        ? out.getString(AuthConstants.BRIDGE_RESULT_STATE, "UNAVAILABLE")
                        : "UNAVAILABLE";
                if (accepted) {
                    cooldownUntilUptimeMs = 0L;
                } else if (shouldEnterCooldown(state)) {
                    lastFailureState = state;
                    cooldownUntilUptimeMs = SystemClock.uptimeMillis() + FAILURE_COOLDOWN_MS;
                }
                notifyCallbackSafe(callback, accepted, state);
            });
        } catch (Throwable t) {
            Log.w(TAG, "startAsync submit err: " + t.getMessage());
            notifyCallbackSafe(callback, false, "REJECTED_EXEC");
        }
    }

    /** 非阻塞发送后续状态事件（help / fail_retry / success / fail_dismiss / dismiss）。 */
    public void sendEventAsync(String method, long sessionId, String message, long timeoutMs) {
        if (method == null) return;
        try {
            worker.execute(() -> invokeProviderSafe(method, sessionId, message, timeoutMs));
        } catch (Throwable t) {
            Log.w(TAG, "sendEventAsync err: " + t.getMessage());
        }
    }

    public static boolean shouldEnterCooldown(String state) {
        if (state == null) return true;
        return "NOT_INSTALLED".equals(state)
                || "REJECTED".equals(state)
                || "UNAVAILABLE".equals(state)
                || "ERROR".equals(state);
    }

    private Bundle invokeProviderSafe(String method,
                                      long sessionId,
                                      String message,
                                      long timeoutMs) {
        try {
            ContentResolver cr = appContext.getContentResolver();
            if (cr == null) return null;
            Bundle extras = new Bundle();
            extras.putLong(AuthConstants.BRIDGE_EXTRA_SESSION_ID, sessionId);
            if (message != null && !message.isEmpty()) {
                String safe = message.length() > 48 ? message.substring(0, 48) : message;
                extras.putString(AuthConstants.BRIDGE_EXTRA_MESSAGE, safe);
            }
            extras.putLong(AuthConstants.BRIDGE_EXTRA_TIMEOUT_MS, timeoutMs);
            return cr.call(BRIDGE_URI, method, null, extras);
        } catch (Throwable t) {
            Log.w(TAG, "provider call " + method + " failed: " + t.getMessage());
            return null;
        }
    }

    private static void notifyCallbackSafe(StartCallback cb, boolean accepted, String state) {
        if (cb == null) return;
        try {
            cb.onResult(accepted, state);
        } catch (Throwable ignored) {
        }
    }
}
