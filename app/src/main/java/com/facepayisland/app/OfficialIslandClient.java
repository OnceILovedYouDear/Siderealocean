package com.facepayisland.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.Log;

import com.astraisland.sdk.Capsule;
import com.astraisland.sdk.CapsuleTrailing;
import com.astraisland.sdk.DismissPolicy;
import com.astraisland.sdk.EndReason;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandCallback;
import com.astraisland.sdk.IslandClient;
import com.astraisland.sdk.IslandImage;
import com.astraisland.sdk.IslandResult;
import com.astraisland.sdk.LockScreenVisibility;
import com.astraisland.sdk.Outro;
import com.astraisland.sdk.Priority;
import com.astraisland.sdk.StatusCard;
import com.astraisland.sdk.StatusValue;
import com.facepayisland.BuildConfig;
import com.facepayisland.core.AuthConstants;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 星河岛官方公开 SDK 0.1.3 接入客户端（仅运行在 com.facepayisland App 进程）。
 *
 * 合规承诺：
 * - 100% 仅调用 com.astraisland.sdk.* 官方公开 API（https://astraflow.cc/island/）；
 * - 不读取任何星流私有文件、不扫描星流 DEX、不反射任何星流内部/混淆类、不修改星流窗口透明度；
 * - 全部 start()/update()/end() 均在后台线程调用，绝不阻塞主线程，并遵守 SDK 每秒 10 次节流约束。
 */
public final class OfficialIslandClient {

    private static final String TAG = BuildConfig.DEBUG ? "OfficialIslandSdk" : "System";
    private static final long CONNECT_WAIT_TIMEOUT_MS = 280L;
    private static final long HELP_MIN_INTERVAL_MS = 260L;

    public static final class DispatchOutcome {
        public final boolean accepted;
        public final String stateName;
        public final String resultName;

        public DispatchOutcome(boolean accepted, String stateName, String resultName) {
            this.accepted = accepted;
            this.stateName = stateName;
            this.resultName = resultName;
        }
    }

    private static volatile OfficialIslandClient sInstance;

    private final Context appContext;
    private final Object lock = new Object();
    private final CopyOnWriteArrayList<Runnable> stateListeners = new CopyOnWriteArrayList<>();
    private final ExecutorService demoExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "island-sdk-demo");
        t.setDaemon(true);
        return t;
    });

    private IslandClient client;
    private volatile IslandClient.State currentState = IslandClient.State.WAITING;
    private volatile CountDownLatch readyLatch = new CountDownLatch(1);
    private volatile Bitmap cachedFaceGlyphBitmap;
    private long activeSessionId = -1L;
    private long lastHelpUpdateAtMs = 0L;

    private OfficialIslandClient(Context context) {
        this.appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
    }

    public static OfficialIslandClient get(Context context) {
        OfficialIslandClient inst = sInstance;
        if (inst != null) return inst;
        synchronized (OfficialIslandClient.class) {
            if (sInstance == null) {
                sInstance = new OfficialIslandClient(context);
            }
            return sInstance;
        }
    }

    public void addStateListener(Runnable listener) {
        if (listener != null) {
            stateListeners.addIfAbsent(listener);
        }
    }

    public void removeStateListener(Runnable listener) {
        if (listener != null) {
            stateListeners.remove(listener);
        }
    }

    public IslandClient.State getState() {
        ensureClientConnected();
        return currentState;
    }

    public boolean isHostInstalled() {
        try {
            ensureClientConnected();
            IslandClient c = client;
            return c != null && c.isHostInstalled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 探测星河岛官方 SDK 连接状态（在调用方线程安全执行）。 */
    public DispatchOutcome ping() {
        try {
            ensureClientConnected();
            waitBrieflyIfWaiting(180L);
            IslandClient.State st = currentState;
            return new DispatchOutcome(st == IslandClient.State.READY, st.name(), "PING");
        } catch (Throwable t) {
            Log.w(TAG, "ping err: " + t.getMessage());
            return new DispatchOutcome(false, "ERROR", "ERROR");
        }
    }

    /** 在后台线程触发官方星河岛扫描卡片（调用方应处于 Binder/后台线程）。 */
    public DispatchOutcome startOrResume(long sessionId, String subtitle, long timeoutMs) {
        try {
            ensureClientConnected();
            if (!waitBrieflyIfWaiting(CONNECT_WAIT_TIMEOUT_MS)) {
                return new DispatchOutcome(false, currentState.name(), "NOT_READY");
            }
            IslandClient c = client;
            if (c == null || !c.isReady()) {
                return new DispatchOutcome(false, currentState.name(), "NOT_CONNECTED");
            }

            long safeTimeout = clampTimeout(timeoutMs);
            String safeSub = sanitizeShort(subtitle, "正在进行面容识别", 48);
            IslandImage glyph = IslandImage.glyph(getOrCreateFaceGlyph());

            Capsule capsule = new Capsule.Builder(glyph)
                    .setLabel("面容验证")
                    .setLeadingTint(AuthConstants.COLOR_DETECT_CYAN)
                    .setBreathing(true)
                    .setTrailing(CapsuleTrailing.busy(AuthConstants.COLOR_DETECT_CYAN))
                    .build();

            StatusCard card = new StatusCard.Builder("面容验证")
                    .setSubtitle(safeSub)
                    .setImage(glyph)
                    .setValue(StatusValue.text("识别中"))
                    .build();

            IslandActivity activity = new IslandActivity.Builder(
                    AuthConstants.ISLAND_ACTIVITY_ID, capsule, card)
                    .setPriority(Priority.HIGH)
                    .setAlertOnStart(true)
                    .setAlertOnUpdate(false)
                    .setLockScreenVisibility(LockScreenVisibility.HIDDEN)
                    .setAccentColor(AuthConstants.COLOR_DETECT_CYAN)
                    .setDismissPolicy(DismissPolicy.afterMillis(safeTimeout))
                    .setLandscapeText("面容验证")
                    .setContentDescription("面容支付验证中")
                    .build();

            IslandResult result = c.start(activity);
            boolean ok = isAccepted(result);
            synchronized (lock) {
                if (ok) {
                    activeSessionId = sessionId;
                    lastHelpUpdateAtMs = 0L;
                }
            }
            return new DispatchOutcome(ok, currentState.name(),
                    result == null ? "NULL" : result.name());
        } catch (Throwable t) {
            Log.w(TAG, "startOrResume err: " + t.getMessage());
            return new DispatchOutcome(false, currentState.name(), "EXCEPTION");
        }
    }

    /** 轻提示更新（受 260ms 最小节流保护，遵守官方 SDK 10 次/秒上限）。 */
    public DispatchOutcome updateHelp(long sessionId, String helpText) {
        try {
            synchronized (lock) {
                if (activeSessionId != sessionId) {
                    return new DispatchOutcome(false, currentState.name(), "STALE");
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastHelpUpdateAtMs < HELP_MIN_INTERVAL_MS) {
                    return new DispatchOutcome(true, currentState.name(), "THROTTLED");
                }
                lastHelpUpdateAtMs = now;
            }

            IslandClient c = client;
            if (c == null || !c.isReady()) {
                return new DispatchOutcome(false, currentState.name(), "NOT_CONNECTED");
            }

            String safeHelp = sanitizeShort(helpText, "请正对屏幕", 48);
            IslandImage glyph = IslandImage.glyph(getOrCreateFaceGlyph());
            Capsule capsule = new Capsule.Builder(glyph)
                    .setLabel("面容验证")
                    .setLeadingTint(AuthConstants.COLOR_DETECT_CYAN)
                    .setBreathing(true)
                    .setTrailing(CapsuleTrailing.busy(AuthConstants.COLOR_DETECT_CYAN))
                    .build();
            StatusCard card = new StatusCard.Builder("面容验证")
                    .setSubtitle(safeHelp)
                    .setImage(glyph)
                    .setValue(StatusValue.text("识别中"))
                    .build();
            IslandActivity activity = new IslandActivity.Builder(
                    AuthConstants.ISLAND_ACTIVITY_ID, capsule, card)
                    .setPriority(Priority.HIGH)
                    .setAlertOnStart(false)
                    .setAlertOnUpdate(false)
                    .setLockScreenVisibility(LockScreenVisibility.HIDDEN)
                    .setAccentColor(AuthConstants.COLOR_DETECT_CYAN)
                    .setDismissPolicy(DismissPolicy.afterMillis(AuthConstants.DETECTING_TIMEOUT_MS))
                    .setLandscapeText("面容验证")
                    .build();

            IslandResult result = c.update(activity);
            return new DispatchOutcome(isAccepted(result), currentState.name(),
                    result == null ? "NULL" : result.name());
        } catch (Throwable t) {
            Log.w(TAG, "updateHelp err: " + t.getMessage());
            return new DispatchOutcome(false, currentState.name(), "EXCEPTION");
        }
    }

    /** 可重试失败状态更新。 */
    public DispatchOutcome showFailRetry(long sessionId, String msg) {
        try {
            synchronized (lock) {
                if (activeSessionId != sessionId) {
                    return new DispatchOutcome(false, currentState.name(), "STALE");
                }
            }
            IslandClient c = client;
            if (c == null || !c.isReady()) {
                return new DispatchOutcome(false, currentState.name(), "NOT_CONNECTED");
            }

            String safeSub = sanitizeShort(msg, "请正对屏幕重试", 48);
            IslandImage glyph = IslandImage.glyph(getOrCreateFaceGlyph());
            Capsule capsule = new Capsule.Builder(glyph)
                    .setLabel("面容未匹配")
                    .setLeadingTint(AuthConstants.COLOR_FAIL_PINK)
                    .setBreathing(false)
                    .setTrailing(CapsuleTrailing.text("请重试", AuthConstants.COLOR_FAIL_PINK))
                    .build();
            StatusCard card = new StatusCard.Builder("面容未匹配")
                    .setSubtitle(safeSub)
                    .setImage(glyph)
                    .setValue(StatusValue.text("请重试"))
                    .build();
            IslandActivity activity = new IslandActivity.Builder(
                    AuthConstants.ISLAND_ACTIVITY_ID, capsule, card)
                    .setPriority(Priority.HIGH)
                    .setAlertOnStart(false)
                    .setAlertOnUpdate(false)
                    .setLockScreenVisibility(LockScreenVisibility.HIDDEN)
                    .setAccentColor(AuthConstants.COLOR_FAIL_PINK)
                    .setDismissPolicy(DismissPolicy.afterMillis(AuthConstants.DETECTING_TIMEOUT_MS))
                    .setLandscapeText("请重试")
                    .build();

            IslandResult result = c.update(activity);
            return new DispatchOutcome(isAccepted(result), currentState.name(),
                    result == null ? "NULL" : result.name());
        } catch (Throwable t) {
            Log.w(TAG, "showFailRetry err: " + t.getMessage());
            return new DispatchOutcome(false, currentState.name(), "EXCEPTION");
        }
    }

    /** 验证通过：调用官方 Outro(true) 播星河岛原生对勾收尾。 */
    public DispatchOutcome endSuccess(long sessionId) {
        return endInternal(sessionId, new Outro(true, "验证通过"));
    }

    /** 锁定/最终失败：调用官方 Outro(false) 播星河岛原生叉号收尾。 */
    public DispatchOutcome endFailDismiss(long sessionId) {
        return endInternal(sessionId, new Outro(false, "验证未通过"));
    }

    /** 取消/指纹接管/前摄关闭/锁屏：安静收起无收尾。 */
    public DispatchOutcome endSilent(long sessionId) {
        return endInternal(sessionId, null);
    }

    /** 设置页手动测试按钮：在后台线程发送一次演示卡片并于 1.4s 后播对勾收尾。 */
    public void runDemoFromUi(Runnable onDoneOnCaller) {
        demoExecutor.execute(() -> {
            long demoSid = -SystemClock.uptimeMillis();
            try {
                DispatchOutcome r = startOrResume(demoSid, "官方 SDK 0.1.3 演示卡片", 5000L);
                if (r.accepted) {
                    try {
                        Thread.sleep(1400L);
                    } catch (InterruptedException ignored) {
                    }
                    endSuccess(demoSid);
                }
            } catch (Throwable ignored) {
            } finally {
                if (onDoneOnCaller != null) {
                    try {
                        onDoneOnCaller.run();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    private DispatchOutcome endInternal(long sessionId, Outro outro) {
        try {
            synchronized (lock) {
                if (sessionId >= 0L && activeSessionId >= 0L && activeSessionId != sessionId) {
                    return new DispatchOutcome(false, currentState.name(), "STALE");
                }
                activeSessionId = -1L;
            }
            IslandClient c = client;
            if (c == null || !c.isReady()) {
                return new DispatchOutcome(false, currentState.name(), "NOT_CONNECTED");
            }
            IslandResult result = c.end(AuthConstants.ISLAND_ACTIVITY_ID, outro);
            return new DispatchOutcome(isAccepted(result), currentState.name(),
                    result == null ? "NULL" : result.name());
        } catch (Throwable t) {
            Log.w(TAG, "endInternal err: " + t.getMessage());
            return new DispatchOutcome(false, currentState.name(), "EXCEPTION");
        }
    }

    private void ensureClientConnected() {
        synchronized (lock) {
            if (client != null) {
                if (currentState == IslandClient.State.NOT_INSTALLED) {
                    // 星流可能刚被安装或启用，重新探一次
                    if (client.isHostInstalled()) {
                        readyLatch = new CountDownLatch(1);
                        currentState = IslandClient.State.WAITING;
                        client.connect();
                    }
                }
                return;
            }
            try {
                IslandClient c = new IslandClient(appContext);
                c.setCallback(new IslandCallback() {
                    @Override
                    public void onStateChanged(IslandClient.State state) {
                        currentState = state == null ? IslandClient.State.WAITING : state;
                        if (currentState == IslandClient.State.READY
                                || currentState == IslandClient.State.NOT_INSTALLED
                                || currentState == IslandClient.State.REJECTED) {
                            readyLatch.countDown();
                        }
                        if (currentState != IslandClient.State.READY) {
                            synchronized (lock) {
                                activeSessionId = -1L;
                            }
                        }
                        notifyListeners();
                    }

                    @Override
                    public void onEnded(String activityId, EndReason reason) {
                        if (AuthConstants.ISLAND_ACTIVITY_ID.equals(activityId)) {
                            synchronized (lock) {
                                activeSessionId = -1L;
                            }
                        }
                    }
                });
                client = c;
                readyLatch = new CountDownLatch(1);
                c.connect();
                currentState = c.getState();
                if (currentState == IslandClient.State.READY
                        || currentState == IslandClient.State.NOT_INSTALLED
                        || currentState == IslandClient.State.REJECTED) {
                    readyLatch.countDown();
                }
            } catch (Throwable t) {
                Log.w(TAG, "IslandClient init err: " + t.getMessage());
                currentState = IslandClient.State.NOT_INSTALLED;
                readyLatch.countDown();
            }
        }
    }

    private boolean waitBrieflyIfWaiting(long maxWaitMs) {
        IslandClient.State st = currentState;
        if (st == IslandClient.State.READY) return true;
        if (st == IslandClient.State.NOT_INSTALLED || st == IslandClient.State.REJECTED) {
            return false;
        }
        try {
            readyLatch.await(maxWaitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return currentState == IslandClient.State.READY;
    }

    private void notifyListeners() {
        for (Runnable r : stateListeners) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isAccepted(IslandResult result) {
        return result == IslandResult.OK || result == IslandResult.IMAGE_REJECTED;
    }

    private static long clampTimeout(long ms) {
        if (ms < 2000L) return 2000L;
        if (ms > 30000L) return 30000L;
        return ms;
    }

    private static String sanitizeShort(String raw, String fallback, int maxChars) {
        if (raw == null) return fallback;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return fallback;
        if (trimmed.length() > maxChars) {
            return trimmed.substring(0, maxChars);
        }
        return trimmed;
    }

    /** 64×64 纯白色单色极简 Face ID 矢量图标（满足 SDK 1..2048px、<8MB 规范）。 */
    private Bitmap getOrCreateFaceGlyph() {
        Bitmap bmp = cachedFaceGlyphBitmap;
        if (bmp != null && !bmp.isRecycled()) {
            return bmp;
        }
        synchronized (lock) {
            if (cachedFaceGlyphBitmap != null && !cachedFaceGlyphBitmap.isRecycled()) {
                return cachedFaceGlyphBitmap;
            }
            int size = 64;
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4.5f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);

            float m = 10f;
            float arm = 12f;
            float cr = 7f;
            float r = size - m;

            // 四角框
            Path box = new Path();
            box.moveTo(m, m + arm);
            box.lineTo(m, m + cr);
            box.quadTo(m, m, m + cr, m);
            box.lineTo(m + arm, m);

            box.moveTo(r - arm, m);
            box.lineTo(r - cr, m);
            box.quadTo(r, m, r, m + cr);
            box.lineTo(r, m + arm);

            box.moveTo(r, r - arm);
            box.lineTo(r, r - cr);
            box.quadTo(r, r, r - cr, r);
            box.lineTo(r - arm, r);

            box.moveTo(m + arm, r);
            box.lineTo(m + cr, r);
            box.quadTo(m, r, m, r - cr);
            box.lineTo(m, r - arm);
            canvas.drawPath(box, p);

            // 双眼
            canvas.drawLine(23f, 22f, 23f, 29f, p);
            canvas.drawLine(41f, 22f, 41f, 29f, p);

            // 鼻梁与微笑弧线
            Path face = new Path();
            face.moveTo(32f, 23f);
            face.lineTo(32f, 35f);
            face.lineTo(29f, 35f);
            canvas.drawPath(face, p);

            Path mouth = new Path();
            mouth.moveTo(23f, 42f);
            mouth.quadTo(32f, 48f, 41f, 42f);
            canvas.drawPath(mouth, p);

            cachedFaceGlyphBitmap = out;
            return out;
        }
    }
}
