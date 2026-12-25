package com.facepayisland.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.astraisland.sdk.IslandClient;
import com.facepayisland.BuildConfig;
import com.facepayisland.R;
import com.facepayisland.core.AccentPreset;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.CardSizePreset;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.core.OverlayTheme;
import com.facepayisland.ui.FacePayOverlayView;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import io.github.libxposed.service.IXposedScopeCallback;

/**
 * Siderealocean v1.4.0 高活力原生工作台与 20 套原创版式实时预览页。
 *
 * 设计与合规要点：
 * - 零第三方 UI 依赖、全自绘矢量图标与微缩版式预览、事件驱动弹簧微交互、静置 0% GPU 空转；
 * - 20 套原创版式分「经典方卡 (11) / 多元异形 (9) / 全部 (20)」直选 + 灵感随缘换款；
 * - 完整保持 v1.1.0+ 合规红线：仅作用域 com.android.systemui、无 INTERNET、零密码托管、零星流逆向。
 */
public final class MainActivity extends Activity {

    // ── Vibrant Ocean Studio 色板 ──
    private static final int BG_PAGE = 0xFFEEF4FB;
    private static final int BG_CARD = 0xFFFFFFFF;
    private static final int BORDER_CARD = 0xFFDDE7F5;
    private static final int BG_SUBTLE = 0xFFF4F8FE;
    private static final int TEXT_PRIMARY = 0xFF0C192C;
    private static final int TEXT_SECONDARY = 0xFF3E526B;
    private static final int TEXT_MUTED = 0xFF647991;

    private static final int ACCENT = 0xFF0284C7;
    private static final int ACCENT_DEEP = 0xFF0369A1;
    private static final int ACCENT_SOFT = 0xFFE0F2FE;
    private static final int CORAL = 0xFFF43F5E;
    private static final int CORAL_SOFT = 0xFFFFE4E6;
    private static final int OK = 0xFF15803D;
    private static final int OK_DOT = 0xFF22C55E;
    private static final int OK_SOFT = 0xFFDCFCE7;
    private static final int WARN = 0xFFB45309;
    private static final int WARN_DOT = 0xFFF59E0B;
    private static final int WARN_SOFT = 0xFFFEF3C7;

    private enum FilterTab {
        CLASSIC,
        DIVERSE,
        ALL
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Runnable> demoTasks = new ArrayList<>();
    private final Random random = new Random();
    private final Runnable serviceListener = () -> ui.post(this::refreshServiceStatusAndConfig);
    private final Runnable sdkStateListener = () -> ui.post(this::refreshOfficialSdkStatus);

    private FacePayConfig currentConfig = FacePayConfig.defaults();
    private FilterTab currentFilter = FilterTab.CLASSIC;
    private boolean bindingUi = false;
    private boolean sdkDemoRunning = false;
    private boolean disclosureExpanded = false;

    // 主滚动与锚点卡片
    private ScrollView rootScroll;
    private View engineCardView;

    // 顶部活力状态芯片
    private LinearLayout topXposedChip;
    private View topXposedDot;
    private TextView topXposedText;
    private LinearLayout topSdkChip;
    private View topSdkDot;
    private TextView topSdkText;

    // Hero 沉浸式舞台控件
    private VibrantStageBackdropView stageBackdrop;
    private TextView stageSpecBadge;
    private TextView demoStateLabel;
    private FacePayOverlayView previewOverlay;
    private LinearLayout shuffleBtn;

    // 20 套版式工坊控件
    private TextView filterClassicBtn;
    private TextView filterDiverseBtn;
    private TextView filterAllBtn;
    private TextView themeCountBadge;
    private LinearLayout themeGridContainer;
    private TextView themeDescText;
    private final Map<OverlayTheme, LinearLayout> themeTiles = new EnumMap<>(OverlayTheme.class);
    private final Map<OverlayTheme, TextView> themeTitleViews = new EnumMap<>(OverlayTheme.class);
    private final Map<OverlayTheme, TextView> themeSubViews = new EnumMap<>(OverlayTheme.class);
    private final Map<OverlayTheme, FrameLayout> themeCheckBadges = new EnumMap<>(OverlayTheme.class);

    // 色彩与物理手感控件
    private final Map<AccentPreset, FrameLayout> accentOrbFrames = new EnumMap<>(AccentPreset.class);
    private final Map<AccentPreset, View> accentOrbs = new EnumMap<>(AccentPreset.class);
    private final Map<AccentPreset, TextView> accentLabels = new EnumMap<>(AccentPreset.class);
    private TextView sizeCompactBtn;
    private TextView sizeStandardBtn;
    private TextView sizeLargeBtn;
    private TextView cornerValueText;
    private SeekBar cornerSeekBar;
    private TextView offsetYValueText;
    private SeekBar offsetYSeekBar;
    private Switch particlesSwitch;
    private Switch shakeSwitch;

    // 引擎、SDK 与连接中心控件
    private TextView statusBadge;
    private TextView statusDetail;
    private TextView syncDetail;
    private TextView requestScopeBtn;
    private TextView sdkBadge;
    private TextView sdkDetail;
    private LinearLayout testSdkBtn;
    private TextView testSdkBtnLabel;

    private Switch enabledSwitch;
    private TextView renderAutoBtn;
    private TextView renderSdkOnlyBtn;
    private TextView renderOverlayOnlyBtn;
    private TextView engineSummaryText;
    private Switch nativeCameraFaceSwitch;
    private TextView triggerPayBtn;
    private TextView triggerAllBtn;
    private TextView posBelowBtn;
    private TextView posWrapBtn;
    private Switch hidePureFaceSwitch;
    private Switch silentHideDialogSwitch;
    private Switch hideLauncherIconSwitch;

    // 折叠合规声明控件
    private TextView disclosureBody;
    private UiVectorIconView disclosureChevron;

    // 首屏入场动画目标
    private final List<View> entranceTargets = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentConfig = ConfigStore.loadForApp(this);
        currentFilter = currentConfig.overlayTheme.isClassicSquare()
                ? FilterTab.CLASSIC : FilterTab.DIVERSE;

        setContentView(buildContentView());
        configureWindow();
        bindConfigToUi(false);
        refreshStatus();
        refreshOfficialSdkStatus();
        playEntranceMotion();

        XposedServiceHolder.addListener(serviceListener);
        OfficialIslandClient.get(this).addStateListener(sdkStateListener);
        ui.postDelayed(this::refreshStatus, 600L);
        ui.postDelayed(this::refreshOfficialSdkStatus, 700L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceStatusAndConfig();
        if (!sdkDemoRunning) {
            refreshOfficialSdkStatus();
        }
    }

    @Override
    protected void onPause() {
        cancelDemoSequence();
        if (stageBackdrop != null) {
            stageBackdrop.cancelPulse();
        }
        if (previewOverlay != null) {
            previewOverlay.showStaticIdleForPreview();
        }
        if (demoStateLabel != null) {
            demoStateLabel.setText("轻触卡片试播");
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        XposedServiceHolder.removeListener(serviceListener);
        OfficialIslandClient.get(this).removeStateListener(sdkStateListener);
        cancelDemoSequence();
        if (stageBackdrop != null) {
            stageBackdrop.cancelPulse();
        }
        if (previewOverlay != null) {
            previewOverlay.destroy();
        }
        super.onDestroy();
    }

    private void configureWindow() {
        Window w = getWindow();
        if (w == null) return;
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(BG_PAGE);
        w.setNavigationBarColor(BG_PAGE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            View decor = w.getDecorView();
            if (decor != null) {
                decor.post(() -> {
                    try {
                        WindowInsetsController ctrl = w.getInsetsController();
                        if (ctrl != null) {
                            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                            ctrl.setSystemBarsAppearance(mask, mask);
                        }
                    } catch (Throwable ignored) {
                    }
                });
            }
        }
    }

    /** 开屏一次性轻盈交错入场（260ms 后彻底结束，0 常驻 GPU）。 */
    private void playEntranceMotion() {
        for (int i = 0; i < entranceTargets.size(); i++) {
            View v = entranceTargets.get(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(12));
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(i * 42L)
                    .setDuration(240L)
                    .setInterpolator(new DecelerateInterpolator(1.8f))
                    .start();
        }
    }

    // ═══════════════════════ 页面顶层组装 ═══════════════════════

    private View buildContentView() {
        rootScroll = new ScrollView(this);
        rootScroll.setBackgroundColor(BG_PAGE);
        rootScroll.setFillViewport(true);
        rootScroll.setFitsSystemWindows(true);
        rootScroll.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(32));
        rootScroll.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. 活力品牌头 + 双状态即时芯片
        View headerBlock = buildHeaderBlock();
        root.addView(headerBlock);
        addSpacer(root, 14);

        // 2. 沉浸式活力星海舞台（核心交互焦区）
        View heroStage = buildHeroStageCard();
        root.addView(heroStage);
        entranceTargets.add(heroStage);
        addSpacer(root, 14);

        // 3. 20 套原创版式视觉工坊
        View themeWorkshop = buildThemeWorkshopCard();
        root.addView(themeWorkshop);
        entranceTargets.add(themeWorkshop);
        addSpacer(root, 14);

        // 4. 活力调色盘与手感微调
        View tuneCard = buildPaletteAndTuneCard();
        root.addView(tuneCard);
        entranceTargets.add(tuneCard);
        addSpacer(root, 14);

        // 5. 引擎路由、星河岛官方 SDK 联调与策略设置
        engineCardView = buildEngineAndStrategyCard();
        root.addView(engineCardView);
        addSpacer(root, 14);

        // 6. 折叠式合规与风险披露手风琴卡片
        root.addView(buildCollapsibleDisclosureCard());
        addSpacer(root, 16);

        TextView footer = new TextView(this);
        footer.setText("Siderealocean v" + BuildConfig.VERSION_NAME
                + " · API 102 (protective) · 20 套原创版式 · 无联网权限");
        footer.setTextColor(TEXT_MUTED);
        footer.setTextSize(11.5f);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        return rootScroll;
    }

    private View buildHeaderBlock() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);

        // 顶栏：发光品牌图标 + 标题 + 版本渐变胶囊
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconFrame = new FrameLayout(this);
        GradientDrawable frameBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF38BDF8, 0xFF6366F1});
        frameBg.setCornerRadius(dp(15));
        iconFrame.setBackground(frameBg);
        iconFrame.setPadding(dp(2), dp(2), dp(2), dp(2));
        iconFrame.setElevation(dp(4));

        ImageView brandIcon = new ImageView(this);
        brandIcon.setImageResource(R.drawable.ic_brand);
        brandIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        brandIcon.setContentDescription("Siderealocean");
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setCornerRadius(dp(13));
        clipBg.setColor(0xFF0A1426);
        brandIcon.setBackground(clipBg);
        brandIcon.setClipToOutline(true);
        iconFrame.addView(brandIcon, new FrameLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        iconLp.rightMargin = dp(12);
        topRow.addView(iconFrame, iconLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameLine = new LinearLayout(this);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Siderealocean");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        nameLine.addView(title);

        TextView verPill = new TextView(this);
        verPill.setText("v" + BuildConfig.VERSION_NAME);
        verPill.setTextColor(Color.WHITE);
        verPill.setTextSize(10.5f);
        verPill.setTypeface(Typeface.DEFAULT_BOLD);
        verPill.setPadding(dp(8), dp(2), dp(8), dp(2));
        GradientDrawable verBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0284C7, 0xFF6366F1});
        verBg.setCornerRadius(dp(99));
        verPill.setBackground(verBg);
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(8);
        nameLine.addView(verPill, verLp);
        titleCol.addView(nameLine);

        TextView sub = new TextView(this);
        sub.setText("20 套原创人脸动效 · 星河岛官方 SDK · 仅 SystemUI");
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(3), 0, 0);
        titleCol.addView(sub);

        topRow.addView(titleCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        container.addView(topRow);

        // 双态快速健康芯片条（点击可平滑滚动到引擎与连接中心）
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipRowLp.topMargin = dp(12);

        topXposedChip = makeTopStatusChip();
        topXposedDot = topXposedChip.getChildAt(0);
        topXposedText = (TextView) topXposedChip.getChildAt(1);
        topXposedChip.setOnClickListener(v -> scrollToEngineCard());
        attachSpringTouch(topXposedChip);

        topSdkChip = makeTopStatusChip();
        topSdkDot = topSdkChip.getChildAt(0);
        topSdkText = (TextView) topSdkChip.getChildAt(1);
        topSdkChip.setOnClickListener(v -> scrollToEngineCard());
        attachSpringTouch(topSdkChip);

        LinearLayout.LayoutParams leftChipLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        leftChipLp.rightMargin = dp(5);
        LinearLayout.LayoutParams rightChipLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightChipLp.leftMargin = dp(5);
        chipRow.addView(topXposedChip, leftChipLp);
        chipRow.addView(topSdkChip, rightChipLp);
        container.addView(chipRow, chipRowLp);

        return container;
    }

    private LinearLayout makeTopStatusChip() {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(11), dp(8), dp(11), dp(8));

        View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.rightMargin = dp(7);
        chip.addView(dot, dotLp);

        TextView tv = new TextView(this);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        chip.addView(tv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return chip;
    }

    private void styleTopStatusChip(LinearLayout chip, View dot, TextView tv,
                                    String text, int fgColor, int bgColor, int dotColor) {
        tv.setText(text);
        tv.setTextColor(fgColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), withAlpha(dotColor, 0x45));
        chip.setBackground(bg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(dotColor);
        dot.setBackground(dotBg);
    }

    // ═══════════════════════ Hero 沉浸式活力动态舞台 ═══════════════════════

    private View buildHeroStageCard() {
        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setElevation(dp(6));

        // 1. 底层星海动态光波画布（待机 0% GPU）
        stageBackdrop = new VibrantStageBackdropView(this, 24f);
        wrapper.addView(stageBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. 前景内容叠层
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(14));
        wrapper.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 顶部元信息条：左规格胶囊 + 中拟真挖孔 + 右交互状态胶囊
        FrameLayout topBar = new FrameLayout(this);

        stageSpecBadge = new TextView(this);
        stageSpecBadge.setTextColor(0xFFE2E8F0);
        stageSpecBadge.setTextSize(11f);
        stageSpecBadge.setTypeface(Typeface.DEFAULT_BOLD);
        stageSpecBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable specBg = new GradientDrawable();
        specBg.setColor(0x26FFFFFF);
        specBg.setCornerRadius(dp(99));
        specBg.setStroke(dp(1), 0x22FFFFFF);
        stageSpecBadge.setBackground(specBg);
        FrameLayout.LayoutParams specLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        specLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        topBar.addView(stageSpecBadge, specLp);

        // 拟真前置摄像头挖孔
        View cameraHole = new View(this);
        GradientDrawable holeBg = new GradientDrawable();
        holeBg.setShape(GradientDrawable.OVAL);
        holeBg.setColor(0xFF030712);
        holeBg.setStroke(dp(1), 0xFF334155);
        cameraHole.setBackground(holeBg);
        FrameLayout.LayoutParams holeLp = new FrameLayout.LayoutParams(dp(14), dp(14));
        holeLp.gravity = Gravity.CENTER;
        topBar.addView(cameraHole, holeLp);

        demoStateLabel = new TextView(this);
        demoStateLabel.setText("轻触卡片试播");
        demoStateLabel.setTextColor(0xFF7DD3FC);
        demoStateLabel.setTextSize(11f);
        demoStateLabel.setTypeface(Typeface.DEFAULT_BOLD);
        demoStateLabel.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable stateBg = new GradientDrawable();
        stateBg.setColor(0x2838BDF8);
        stateBg.setCornerRadius(dp(99));
        stateBg.setStroke(dp(1), 0x4438BDF8);
        demoStateLabel.setBackground(stateBg);
        FrameLayout.LayoutParams stLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        topBar.addView(demoStateLabel, stLp);

        content.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 中央动效卡片展台（点击卡片直接触发成功试播）
        FrameLayout centerArena = new FrameLayout(this);
        centerArena.setMinimumHeight(dp(156));
        centerArena.setPadding(0, dp(10), 0, dp(10));

        previewOverlay = new FacePayOverlayView(this, currentConfig);
        previewOverlay.setPreviewMode(true);
        previewOverlay.showStaticIdleForPreview();
        FrameLayout.LayoutParams overlayLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        overlayLp.gravity = Gravity.CENTER;
        centerArena.addView(previewOverlay, overlayLp);

        centerArena.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            playDemoSuccess();
        });
        attachSpringTouch(centerArena);
        content.addView(centerArena, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 底部控制行 1：三枚微交互演练胶囊
        LinearLayout demoRow = new LinearLayout(this);
        demoRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams demoRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        demoRowLp.topMargin = dp(4);

        LinearLayout btnOk = makeStageGlassButton(
                UiVectorIconView.Kind.PLAY, "扫描成功", 0xFF34D399, 0x2610B981, 0x5534D399);
        btnOk.setOnClickListener(v -> playDemoSuccess());

        LinearLayout btnRetry = makeStageGlassButton(
                UiVectorIconView.Kind.RETRY, "失败重试", 0xFFFBBF24, 0x26F59E0B, 0x55FBBF24);
        btnRetry.setOnClickListener(v -> playDemoFailRetrySuccess());

        LinearLayout btnDismiss = makeStageGlassButton(
                UiVectorIconView.Kind.DISMISS_WAVE, "指纹收起", 0xFFCBD5E1, 0x20FFFFFF, 0x38FFFFFF);
        btnDismiss.setOnClickListener(v -> playDemoFingerprintDismiss());

        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = dp(4);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2.leftMargin = dp(4);
        p2.rightMargin = dp(4);
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p3.leftMargin = dp(4);

        demoRow.addView(btnOk, p1);
        demoRow.addView(btnRetry, p2);
        demoRow.addView(btnDismiss, p3);
        content.addView(demoRow, demoRowLp);

        // 底部控制行 2：灵感随缘换款活力主推条
        shuffleBtn = new LinearLayout(this);
        shuffleBtn.setOrientation(LinearLayout.HORIZONTAL);
        shuffleBtn.setGravity(Gravity.CENTER);
        shuffleBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable shBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0EA5E9, 0xFF6366F1, 0xFFEC4899});
        shBg.setCornerRadius(dp(13));
        shuffleBtn.setBackground(shBg);

        UiVectorIconView shIcon = new UiVectorIconView(this, UiVectorIconView.Kind.SPARKLE_DICE, Color.WHITE);
        LinearLayout.LayoutParams shIconLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        shIconLp.rightMargin = dp(7);
        shuffleBtn.addView(shIcon, shIconLp);

        TextView shText = new TextView(this);
        shText.setText("灵感随缘换款 · 随机探索原创版式");
        shText.setTextColor(Color.WHITE);
        shText.setTextSize(12.5f);
        shText.setTypeface(Typeface.DEFAULT_BOLD);
        shuffleBtn.addView(shText);

        shuffleBtn.setOnClickListener(v -> triggerShuffleTheme());
        attachSpringTouch(shuffleBtn);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = dp(8);
        content.addView(shuffleBtn, shLp);

        return wrapper;
    }

    private LinearLayout makeStageGlassButton(UiVectorIconView.Kind iconKind,
                                              String label,
                                              int fgColor,
                                              int bgColor,
                                              int borderColor) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(8), dp(9), dp(8), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), borderColor);
        btn.setBackground(bg);

        UiVectorIconView icon = new UiVectorIconView(this, iconKind, fgColor);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        iLp.rightMargin = dp(5);
        btn.addView(icon, iLp);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(fgColor);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        btn.addView(tv);

        attachSpringTouch(btn);
        return btn;
    }

    private void triggerShuffleTheme() {
        List<OverlayTheme> pool = getFilteredThemes();
        if (pool.size() <= 1) {
            pool = OverlayTheme.valuesByCategory(null);
        }
        OverlayTheme pick = currentConfig.overlayTheme;
        for (int tries = 0; tries < 8 && pick == currentConfig.overlayTheme; tries++) {
            pick = pool.get(random.nextInt(pool.size()));
        }
        updateConfigWithPulse(currentConfig.withOverlayTheme(pick));
        playQuickPreviewBurst();
    }

    // ═══════════════════════ 20 套原创版式视觉工坊 ═══════════════════════

    private View buildThemeWorkshopCard() {
        LinearLayout card = makeElevatedCard();

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView heading = makeSectionTitle("原创动效版式工坊");
        titleRow.addView(heading, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        themeCountBadge = new TextView(this);
        themeCountBadge.setTextColor(ACCENT_DEEP);
        themeCountBadge.setTextSize(11f);
        themeCountBadge.setTypeface(Typeface.DEFAULT_BOLD);
        themeCountBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable cntBg = new GradientDrawable();
        cntBg.setColor(ACCENT_SOFT);
        cntBg.setCornerRadius(dp(99));
        themeCountBadge.setBackground(cntBg);
        titleRow.addView(themeCountBadge);
        card.addView(titleRow);

        TextView sub = new TextView(this);
        sub.setText("经典方卡系列新增 10 套原创动效，全部按 120×96dp 基准精准定制；多元异形系列保留 9 种独立轮廓");
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(5), 0, dp(10));
        card.addView(sub);

        // 分类三段切换条：经典方卡 (11) / 多元异形 (9) / 全部 (20)
        LinearLayout filterBar = makeSegmentContainer();
        filterClassicBtn = makeSegmentButton("经典方卡 (11)");
        filterDiverseBtn = makeSegmentButton("多元异形 (9)");
        filterAllBtn = makeSegmentButton("全部 (20)");

        filterClassicBtn.setOnClickListener(v -> selectFilterTab(FilterTab.CLASSIC));
        filterDiverseBtn.setOnClickListener(v -> selectFilterTab(FilterTab.DIVERSE));
        filterAllBtn.setOnClickListener(v -> selectFilterTab(FilterTab.ALL));

        filterBar.addView(filterClassicBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        filterBar.addView(filterDiverseBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        filterBar.addView(filterAllBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(filterBar);

        // 预建 20 张自带微缩矢量缩略图的版式卡片
        for (OverlayTheme t : OverlayTheme.values()) {
            makeThemeVisualTile(t);
        }

        themeGridContainer = new LinearLayout(this);
        themeGridContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridLp.topMargin = dp(10);
        card.addView(themeGridContainer, gridLp);

        // 当前版式特征速览条
        themeDescText = new TextView(this);
        themeDescText.setTextColor(ACCENT_DEEP);
        themeDescText.setTextSize(12f);
        themeDescText.setLineSpacing(dp(2), 1.05f);
        themeDescText.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable descBg = new GradientDrawable();
        descBg.setColor(BG_SUBTLE);
        descBg.setCornerRadius(dp(12));
        descBg.setStroke(dp(1), BORDER_CARD);
        themeDescText.setBackground(descBg);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(10);
        card.addView(themeDescText, descLp);

        rebuildThemeGrid();
        return card;
    }

    private void selectFilterTab(FilterTab tab) {
        if (currentFilter == tab) return;
        currentFilter = tab;
        rebuildThemeGrid();
        updateFilterTabStyles();
    }

    private List<OverlayTheme> getFilteredThemes() {
        if (currentFilter == FilterTab.CLASSIC) {
            return OverlayTheme.valuesByCategory(OverlayTheme.ThemeCategory.CLASSIC_SQUARE);
        }
        if (currentFilter == FilterTab.DIVERSE) {
            return OverlayTheme.valuesByCategory(OverlayTheme.ThemeCategory.DIVERSE_SHAPE);
        }
        return OverlayTheme.valuesByCategory(null);
    }

    private void rebuildThemeGrid() {
        if (themeGridContainer == null) return;
        themeGridContainer.removeAllViews();

        List<OverlayTheme> items = getFilteredThemes();
        if (themeCountBadge != null) {
            String label = currentFilter == FilterTab.CLASSIC ? "11 套经典方卡"
                    : (currentFilter == FilterTab.DIVERSE ? "9 套多元异形" : "共 20 套");
            themeCountBadge.setText(label);
        }

        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = (i == 0) ? 0 : dp(8);

            LinearLayout left = themeTiles.get(items.get(i));
            detachFromParent(left);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lLp.rightMargin = dp(4);
            row.addView(left, lLp);

            if (i + 1 < items.size()) {
                LinearLayout right = themeTiles.get(items.get(i + 1));
                detachFromParent(right);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rLp.leftMargin = dp(4);
                row.addView(right, rLp);
            } else {
                View blank = new View(this);
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                bLp.leftMargin = dp(4);
                row.addView(blank, bLp);
            }
            themeGridContainer.addView(row, rowLp);
        }
    }

    private void makeThemeVisualTile(OverlayTheme t) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(8), dp(8), dp(8), dp(8));

        // 左侧 38×38dp 矢量微缩预览图标
        ThemeMiniIconView mini = new ThemeMiniIconView(this, t);
        LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        miniLp.rightMargin = dp(9);
        tile.addView(mini, miniLp);

        // 中间：上标题 + 下分类/NEW 标志
        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(t.displayName);
        title.setTextSize(13f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        textCol.addView(title);

        TextView sub = new TextView(this);
        sub.setText(t.isNewInV14 ? "NEW · 方卡" : t.layoutBadge);
        sub.setTextSize(10f);
        sub.setSingleLine(true);
        sub.setPadding(0, dp(2), 0, 0);
        textCol.addView(sub);

        tile.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右侧选中态实心对勾圆章
        FrameLayout checkBadge = new FrameLayout(this);
        UiVectorIconView checkIcon = new UiVectorIconView(this, UiVectorIconView.Kind.CHECK, Color.WHITE);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(dp(11), dp(11));
        cLp.gravity = Gravity.CENTER;
        checkBadge.addView(checkIcon, cLp);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        cbLp.leftMargin = dp(4);
        tile.addView(checkBadge, cbLp);

        tile.setOnClickListener(v -> updateConfigWithPulse(currentConfig.withOverlayTheme(t)));
        attachSpringTouch(tile);

        themeTiles.put(t, tile);
        themeTitleViews.put(t, title);
        themeSubViews.put(t, sub);
        themeCheckBadges.put(t, checkBadge);
    }

    private void styleThemeVisualTile(OverlayTheme t, boolean active) {
        LinearLayout tile = themeTiles.get(t);
        TextView title = themeTitleViews.get(t);
        TextView sub = themeSubViews.get(t);
        FrameLayout checkBadge = themeCheckBadges.get(t);
        if (tile == null || title == null || sub == null || checkBadge == null) return;

        int tint = t.defaultPrimaryColor == 0xFFFFFFFF ? ACCENT : t.defaultPrimaryColor;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (active) {
            bg.setColor(blendWithWhite(tint, 0.88f));
            bg.setStroke(dp(2), tint);
            title.setTextColor(darkenColor(tint, 0.35f));
            sub.setTextColor(darkenColor(tint, 0.25f));
            sub.setTypeface(Typeface.DEFAULT_BOLD);

            GradientDrawable cbBg = new GradientDrawable();
            cbBg.setShape(GradientDrawable.OVAL);
            cbBg.setColor(tint);
            checkBadge.setBackground(cbBg);
            checkBadge.setVisibility(View.VISIBLE);
        } else {
            bg.setColor(BG_SUBTLE);
            bg.setStroke(dp(1), BORDER_CARD);
            title.setTextColor(TEXT_PRIMARY);
            sub.setTextColor(t.isNewInV14 ? CORAL : TEXT_MUTED);
            sub.setTypeface(t.isNewInV14 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            checkBadge.setVisibility(View.INVISIBLE);
        }
        tile.setBackground(bg);
    }

    private void updateFilterTabStyles() {
        styleSegment(filterClassicBtn, currentFilter == FilterTab.CLASSIC);
        styleSegment(filterDiverseBtn, currentFilter == FilterTab.DIVERSE);
        styleSegment(filterAllBtn, currentFilter == FilterTab.ALL);
    }

    // ═══════════════════════ 活力调色盘与手感微调 ═══════════════════════

    private View buildPaletteAndTuneCard() {
        LinearLayout card = makeElevatedCard();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(makeSectionTitle("色彩调色盘与手感微调"), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 轻量“恢复默认”小胶囊
        LinearLayout resetPill = new LinearLayout(this);
        resetPill.setOrientation(LinearLayout.HORIZONTAL);
        resetPill.setGravity(Gravity.CENTER_VERTICAL);
        resetPill.setPadding(dp(9), dp(5), dp(10), dp(5));
        GradientDrawable rBg = new GradientDrawable();
        rBg.setColor(BG_SUBTLE);
        rBg.setCornerRadius(dp(99));
        rBg.setStroke(dp(1), BORDER_CARD);
        resetPill.setBackground(rBg);

        UiVectorIconView rIcon = new UiVectorIconView(this, UiVectorIconView.Kind.RESET, TEXT_SECONDARY);
        LinearLayout.LayoutParams riLp = new LinearLayout.LayoutParams(dp(12), dp(12));
        riLp.rightMargin = dp(4);
        resetPill.addView(rIcon, riLp);

        TextView rText = new TextView(this);
        rText.setText("重置外观");
        rText.setTextColor(TEXT_SECONDARY);
        rText.setTextSize(11f);
        rText.setTypeface(Typeface.DEFAULT_BOLD);
        resetPill.addView(rText);

        resetPill.setOnClickListener(v -> {
            if (currentFilter != FilterTab.CLASSIC) {
                currentFilter = FilterTab.CLASSIC;
                rebuildThemeGrid();
            }
            updateConfigWithPulse(currentConfig
                    .withOverlayTheme(OverlayTheme.OCEAN_PRISM)
                    .withAccentPreset(AccentPreset.THEME_DEFAULT)
                    .withCardSize(CardSizePreset.STANDARD)
                    .withCardCornerDp(0)
                    .withCardOffsetYDp(0)
                    .withParticlesEnabled(true)
                    .withShakeEnabled(true));
        });
        attachSpringTouch(resetPill);
        head.addView(resetPill);
        card.addView(head);

        // 1. 6 档双色渐变宝石色珠
        card.addView(makeOptionLabel("强调色系", "保留各版式原生双色，或混搭活力主题色板"));
        LinearLayout orbRow = new LinearLayout(this);
        orbRow.setOrientation(LinearLayout.HORIZONTAL);
        orbRow.setGravity(Gravity.CENTER);
        orbRow.setPadding(0, dp(4), 0, dp(4));

        for (AccentPreset p : AccentPreset.values()) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(2), dp(2), dp(2), dp(2));

            FrameLayout ringWrap = new FrameLayout(this);
            ringWrap.setPadding(dp(3), dp(3), dp(3), dp(3));

            View orb = new View(this);
            GradientDrawable orbBg;
            if (p == AccentPreset.THEME_DEFAULT) {
                orbBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFF38BDF8, 0xFF818CF8, 0xFFF472B6});
            } else {
                orbBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{p.primaryColor, p.secondaryColor});
            }
            orbBg.setShape(GradientDrawable.OVAL);
            orbBg.setStroke(dp(1), 0x260F172A);
            orb.setBackground(orbBg);
            FrameLayout.LayoutParams orbLp = new FrameLayout.LayoutParams(dp(28), dp(28));
            orbLp.gravity = Gravity.CENTER;
            ringWrap.addView(orb, orbLp);

            col.addView(ringWrap, new LinearLayout.LayoutParams(dp(36), dp(36)));

            TextView lbl = new TextView(this);
            lbl.setText(p.displayName);
            lbl.setTextSize(10.5f);
            lbl.setGravity(Gravity.CENTER);
            lbl.setPadding(0, dp(4), 0, 0);
            col.addView(lbl);

            col.setOnClickListener(v -> updateConfigWithPulse(currentConfig.withAccentPreset(p)));
            attachSpringTouch(col);

            accentOrbFrames.put(p, ringWrap);
            accentOrbs.put(p, orb);
            accentLabels.put(p, lbl);
            orbRow.addView(col, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(orbRow);

        // 2. 卡片尺寸 3 档
        card.addView(makeDivider());
        card.addView(makeOptionLabel("卡片尺寸档位", "经典方卡精确切换 108×84 / 120×96 / 142×112dp"));
        LinearLayout sizeSeg = makeSegmentContainer();
        sizeCompactBtn = makeSegmentButton("精致 0.88×");
        sizeStandardBtn = makeSegmentButton("标准 1.0×");
        sizeLargeBtn = makeSegmentButton("舒展 1.16×");
        sizeCompactBtn.setOnClickListener(v -> updateConfigWithPulse(
                currentConfig.withCardSize(CardSizePreset.COMPACT)));
        sizeStandardBtn.setOnClickListener(v -> updateConfigWithPulse(
                currentConfig.withCardSize(CardSizePreset.STANDARD)));
        sizeLargeBtn.setOnClickListener(v -> updateConfigWithPulse(
                currentConfig.withCardSize(CardSizePreset.LARGE)));
        sizeSeg.addView(sizeCompactBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sizeSeg.addView(sizeStandardBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sizeSeg.addView(sizeLargeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(sizeSeg);

        // 3. 圆角半径滑条
        card.addView(makeDivider());
        LinearLayout cornerHead = new LinearLayout(this);
        cornerHead.setOrientation(LinearLayout.HORIZONTAL);
        cornerHead.setGravity(Gravity.CENTER_VERTICAL);
        cornerHead.setPadding(0, dp(6), 0, dp(2));
        TextView cornerTitle = new TextView(this);
        cornerTitle.setText("卡片圆角半径");
        cornerTitle.setTextColor(TEXT_PRIMARY);
        cornerTitle.setTextSize(13.5f);
        cornerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cornerHead.addView(cornerTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cornerValueText = makeValueChip();
        cornerHead.addView(cornerValueText);
        card.addView(cornerHead);

        cornerSeekBar = makeVibrantSeekBar(
                AuthConstants.CARD_CORNER_MAX_DP - AuthConstants.CARD_CORNER_MIN_DP + 1);
        cornerSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || bindingUi) return;
                int dpVal = progress == 0 ? 0 : (AuthConstants.CARD_CORNER_MIN_DP + progress - 1);
                currentConfig = currentConfig.withCardCornerDp(dpVal);
                updateCornerLabel();
                if (previewOverlay != null) {
                    previewOverlay.applyStyle(currentConfig);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!bindingUi) persistCurrentConfig();
            }
        });
        card.addView(cornerSeekBar);

        // 4. 竖屏纵向偏移滑条
        card.addView(makeDivider());
        LinearLayout offHead = new LinearLayout(this);
        offHead.setOrientation(LinearLayout.HORIZONTAL);
        offHead.setGravity(Gravity.CENTER_VERTICAL);
        offHead.setPadding(0, dp(6), 0, dp(2));
        TextView offTitle = new TextView(this);
        offTitle.setText("竖屏纵向微调偏移");
        offTitle.setTextColor(TEXT_PRIMARY);
        offTitle.setTextSize(13.5f);
        offTitle.setTypeface(Typeface.DEFAULT_BOLD);
        offHead.addView(offTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        offsetYValueText = makeValueChip();
        offHead.addView(offsetYValueText);
        card.addView(offHead);

        offsetYSeekBar = makeVibrantSeekBar(
                AuthConstants.CARD_OFFSET_Y_MAX_DP - AuthConstants.CARD_OFFSET_Y_MIN_DP);
        offsetYSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || bindingUi) return;
                int dpOff = AuthConstants.CARD_OFFSET_Y_MIN_DP + progress;
                currentConfig = currentConfig.withCardOffsetYDp(dpOff);
                updateOffsetYLabel();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!bindingUi) persistCurrentConfig();
            }
        });
        card.addView(offsetYSeekBar);

        // 5. 动效细节开关
        card.addView(makeDivider());
        particlesSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("微粒、星云与柔和光晕",
                "关闭后仅保留纯净矢量线条与对勾描边，更克制省电", particlesSwitch));

        card.addView(makeDivider());
        shakeSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("识别失败阻尼抖动",
                "验证未匹配时播放 5 半周期阻尼正弦横向轻颤", shakeSwitch));

        particlesSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withParticlesEnabled(checked));
        });
        shakeSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withShakeEnabled(checked));
        });

        return card;
    }

    // ═══════════════════════ 引擎路由、官方 SDK 与策略中心 ═══════════════════════

    private View buildEngineAndStrategyCard() {
        LinearLayout card = makeElevatedCard();
        card.addView(makeSectionTitle("渲染引擎与系统集成"));

        enabledSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("启用人脸支付动画",
                "仅作用域 com.android.systemui，锁屏态始终不干扰原版解锁", enabledSwitch));

        card.addView(makeDivider());
        card.addView(makeOptionLabel("渲染引擎选择",
                "想随时展示上方 20 套原创版式请选「仅独立自绘」；官方 SDK 模式经星河岛 0.1.3 投岛"));
        LinearLayout renderSeg = makeSegmentContainer();
        renderAutoBtn = makeSegmentButton("官方 SDK 优先");
        renderSdkOnlyBtn = makeSegmentButton("仅官方 SDK");
        renderOverlayOnlyBtn = makeSegmentButton("仅独立自绘");
        renderAutoBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withRenderMode(FacePayConfig.RenderMode.OFFICIAL_SDK_WITH_FALLBACK)));
        renderSdkOnlyBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withRenderMode(FacePayConfig.RenderMode.OFFICIAL_SDK_ONLY)));
        renderOverlayOnlyBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withRenderMode(FacePayConfig.RenderMode.OVERLAY_ONLY)));
        renderSeg.addView(renderAutoBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        renderSeg.addView(renderSdkOnlyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        renderSeg.addView(renderOverlayOnlyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(renderSeg);

        engineSummaryText = new TextView(this);
        engineSummaryText.setTextColor(ACCENT_DEEP);
        engineSummaryText.setTextSize(12f);
        engineSummaryText.setPadding(0, dp(7), 0, dp(2));
        card.addView(engineSummaryText);

        // 星河岛官方公开 SDK 0.1.3 联调面板
        LinearLayout sdkBox = new LinearLayout(this);
        sdkBox.setOrientation(LinearLayout.VERTICAL);
        sdkBox.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable sdkBoxBg = new GradientDrawable();
        sdkBoxBg.setColor(BG_SUBTLE);
        sdkBoxBg.setCornerRadius(dp(14));
        sdkBoxBg.setStroke(dp(1), BORDER_CARD);
        sdkBox.setBackground(sdkBoxBg);
        LinearLayout.LayoutParams sdkBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sdkBoxLp.topMargin = dp(10);

        LinearLayout sdkHead = new LinearLayout(this);
        sdkHead.setOrientation(LinearLayout.HORIZONTAL);
        sdkHead.setGravity(Gravity.CENTER_VERTICAL);

        UiVectorIconView islIcon = new UiVectorIconView(this, UiVectorIconView.Kind.ISLAND_CAPSULE, ACCENT);
        LinearLayout.LayoutParams islLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        islLp.rightMargin = dp(7);
        sdkHead.addView(islIcon, islLp);

        TextView sdkTitle = new TextView(this);
        sdkTitle.setText("星河岛官方公开 SDK 0.1.3");
        sdkTitle.setTextColor(TEXT_PRIMARY);
        sdkTitle.setTextSize(13.5f);
        sdkTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sdkHead.addView(sdkTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sdkBadge = new TextView(this);
        sdkBadge.setTextSize(11f);
        sdkBadge.setTypeface(Typeface.DEFAULT_BOLD);
        sdkBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        sdkHead.addView(sdkBadge);
        sdkBox.addView(sdkHead);

        sdkDetail = new TextView(this);
        sdkDetail.setTextColor(TEXT_SECONDARY);
        sdkDetail.setTextSize(12f);
        sdkDetail.setLineSpacing(dp(2), 1.04f);
        sdkDetail.setPadding(0, dp(6), 0, 0);
        sdkBox.addView(sdkDetail);

        testSdkBtn = new LinearLayout(this);
        testSdkBtn.setOrientation(LinearLayout.HORIZONTAL);
        testSdkBtn.setGravity(Gravity.CENTER);
        testSdkBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable testBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0D9488, 0xFF0284C7});
        testBg.setCornerRadius(dp(12));
        testSdkBtn.setBackground(testBg);

        UiVectorIconView sendIcon = new UiVectorIconView(this, UiVectorIconView.Kind.PLAY, Color.WHITE);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(13), dp(13));
        siLp.rightMargin = dp(6);
        testSdkBtn.addView(sendIcon, siLp);

        testSdkBtnLabel = new TextView(this);
        testSdkBtnLabel.setText("发送官方星河岛测试卡片（留存 6 秒）");
        testSdkBtnLabel.setTextColor(Color.WHITE);
        testSdkBtnLabel.setTextSize(12.5f);
        testSdkBtnLabel.setTypeface(Typeface.DEFAULT_BOLD);
        testSdkBtn.addView(testSdkBtnLabel);

        testSdkBtn.setOnClickListener(v -> runOfficialSdkDemo());
        attachSpringTouch(testSdkBtn);
        LinearLayout.LayoutParams lpTest = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTest.topMargin = dp(9);
        sdkBox.addView(testSdkBtn, lpTest);
        card.addView(sdkBox, sdkBoxLp);

        // LSPosed 模块激活与同步详情
        card.addView(makeDivider());
        LinearLayout modRow = new LinearLayout(this);
        modRow.setOrientation(LinearLayout.HORIZONTAL);
        modRow.setGravity(Gravity.CENTER_VERTICAL);
        modRow.setPadding(0, dp(4), 0, 0);

        TextView modTitle = new TextView(this);
        modTitle.setText("LSPosed 作用域与同步状态");
        modTitle.setTextColor(TEXT_PRIMARY);
        modTitle.setTextSize(13.5f);
        modTitle.setTypeface(Typeface.DEFAULT_BOLD);
        modRow.addView(modTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusBadge = new TextView(this);
        statusBadge.setTextSize(11f);
        statusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        statusBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        modRow.addView(statusBadge);
        card.addView(modRow);

        statusDetail = new TextView(this);
        statusDetail.setTextColor(TEXT_SECONDARY);
        statusDetail.setTextSize(12f);
        statusDetail.setPadding(0, dp(5), 0, 0);
        card.addView(statusDetail);

        syncDetail = new TextView(this);
        syncDetail.setTextColor(TEXT_MUTED);
        syncDetail.setTextSize(11.5f);
        syncDetail.setPadding(0, dp(3), 0, 0);
        card.addView(syncDetail);

        requestScopeBtn = makeActionPill("申请 com.android.systemui 作用域", ACCENT, Color.WHITE);
        requestScopeBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpBtn.topMargin = dp(8);
        requestScopeBtn.setOnClickListener(v -> triggerRequestSystemUiScope());
        attachSpringTouch(requestScopeBtn);
        card.addView(requestScopeBtn, lpBtn);

        // 触发策略与高级选项
        card.addView(makeDivider());
        nativeCameraFaceSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("监听支付宝/微信/云闪付原生刷脸",
                "零侵入支付进程；仅在白名单应用开启前摄时按需核对顶层页，平时 0 查询",
                nativeCameraFaceSwitch));

        card.addView(makeDivider());
        card.addView(makeOptionLabel("BiometricPrompt 触发范围",
                "支付优先：命中主流支付/银行包名或支付关键词；始终排除系统与锁屏"));
        LinearLayout triggerSeg = makeSegmentContainer();
        triggerPayBtn = makeSegmentButton("仅支付优先（推荐）");
        triggerAllBtn = makeSegmentButton("全非系统应用");
        triggerPayBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withTriggerMode(FacePayConfig.TriggerMode.PAYMENT_FIRST)));
        triggerAllBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withTriggerMode(FacePayConfig.TriggerMode.ALL_NON_SYSTEM)));
        triggerSeg.addView(triggerPayBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        triggerSeg.addView(triggerAllBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(triggerSeg);

        card.addView(makeDivider());
        card.addView(makeOptionLabel("独立自绘展开位置",
                "摄像头下方：位于系统 DisplayCutout 与状态带下方；居中包孔：贴近前摄挖孔"));
        LinearLayout posSeg = makeSegmentContainer();
        posBelowBtn = makeSegmentButton("摄像头下方（默认）");
        posWrapBtn = makeSegmentButton("居中包孔");
        posBelowBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withPositionMode(FacePayConfig.PositionMode.BELOW_CUTOUT)));
        posWrapBtn.setOnClickListener(v -> updateConfig(
                currentConfig.withPositionMode(FacePayConfig.PositionMode.WRAP_CUTOUT)));
        posSeg.addView(posBelowBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        posSeg.addView(posWrapBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(posSeg);

        card.addView(makeDivider());
        hidePureFaceSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("纯人脸弹窗隐藏系统原生图标（高级·默认关）",
                "仅对纯人脸传感器弹窗隐藏 id/biometric_icon；指纹共存弹窗永不隐藏",
                hidePureFaceSwitch));

        card.addView(makeDivider());
        silentHideDialogSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("静默隐藏免确认人脸支付弹窗（高级·默认关）",
                "隐身免确认非凭据系统弹窗并抑制屏下指纹光斑；内置全错误码与硬超时防死锁",
                silentHideDialogSwitch));

        card.addView(makeDivider());
        hideLauncherIconSwitch = makeVibrantSwitch();
        card.addView(makeSwitchRow("隐藏桌面图标",
                "隐藏后仍可在 LSPosed 管理器模块列表中点击「Siderealocean」打开本页",
                hideLauncherIconSwitch));

        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withEnabled(checked));
        });
        nativeCameraFaceSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withNativeCameraFaceEnabled(checked));
        });
        hidePureFaceSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withHideNativeIconPureFace(checked));
        });
        silentHideDialogSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (bindingUi) return;
            if (checked) {
                confirmEnableSilentDialog();
            } else {
                updateConfig(currentConfig.withSilentHideFacePayDialog(false));
            }
        });
        hideLauncherIconSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) setLauncherIconHidden(checked);
        });

        return card;
    }

    // ═══════════════════════ 折叠式合规与风险披露手风琴 ═══════════════════════

    private View buildCollapsibleDisclosureCard() {
        LinearLayout card = makeElevatedCard();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        UiVectorIconView shield = new UiVectorIconView(this, UiVectorIconView.Kind.SHIELD, WARN);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        sLp.rightMargin = dp(8);
        header.addView(shield, sLp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("风险披露与合规说明");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);

        TextView brief = new TextView(this);
        brief.setText("仅作用域 SystemUI · 无联网 · 零星流逆向 · 点击展开全文");
        brief.setTextColor(TEXT_MUTED);
        brief.setTextSize(11.5f);
        col.addView(brief);

        header.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        disclosureChevron = new UiVectorIconView(this, UiVectorIconView.Kind.CHEVRON_DOWN, TEXT_MUTED);
        header.addView(disclosureChevron, new LinearLayout.LayoutParams(dp(18), dp(18)));

        header.setOnClickListener(v -> toggleDisclosure());
        card.addView(header);

        disclosureBody = new TextView(this);
        disclosureBody.setText(
                "1. 作用域与权限：本模块仅作用域 com.android.systemui，不注入任何支付 App，不读取、不保存、不自动输入任何支付密码；"
                        + "不申请 INTERNET 权限与任何危险权限，仅含星河岛官方公开 SDK 0.1.3 自动合并的普通投送权限 PUBLISH_ACTIVITY。\n"
                        + "2. 原创自绘与官方 SDK 合规边界：20 套版式（11 套经典方卡 + 9 套多元异形）均为 100% 原创矢量绘制，不逆向耦合星流内部类、"
                        + "不读取星流私有配置、不篡改星流窗口透明度；星河岛投岛均严格通过官方公开 SDK（https://astraflow.cc/island/）完成。\n"
                        + "3. SystemUI 反射风险：模块通过 LSPosed 在 SystemUI 内 Hook AuthController / AuthContainerView / "
                        + "IBiometricSysuiReceiver 并仅在前摄打开时按需核对顶层页。高级「静默隐藏弹窗」默认关闭，"
                        + "不同 Android/ROM 版本可能存在界面适配差异；模块已启用 exceptionMode=protective，"
                        + "如遇异常请在 LSPosed 禁用本模块并重启系统界面。");
        disclosureBody.setTextColor(0xFF78350F);
        disclosureBody.setTextSize(11.5f);
        disclosureBody.setLineSpacing(dp(2), 1.08f);
        disclosureBody.setPadding(dp(11), dp(10), dp(11), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(WARN_SOFT);
        bg.setCornerRadius(dp(11));
        disclosureBody.setBackground(bg);
        disclosureBody.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.addView(disclosureBody, lp);

        return card;
    }

    private void toggleDisclosure() {
        disclosureExpanded = !disclosureExpanded;
        disclosureBody.setVisibility(disclosureExpanded ? View.VISIBLE : View.GONE);
        disclosureChevron.animate()
                .rotation(disclosureExpanded ? 180f : 0f)
                .setDuration(180L)
                .start();
    }

    private void scrollToEngineCard() {
        if (rootScroll != null && engineCardView != null) {
            rootScroll.smoothScrollTo(0, Math.max(0, engineCardView.getTop() - dp(12)));
        }
    }

    // ═══════════════════════ 官方 SDK 实测与权限弹窗 ═══════════════════════

    private void runOfficialSdkDemo() {
        sdkDemoRunning = true;
        testSdkBtn.setEnabled(false);
        testSdkBtn.setAlpha(0.75f);
        testSdkBtnLabel.setText("正在通过官方 SDK 推送...");
        sdkDetail.setText("正在向星河岛提交测试卡片，请稍候...");

        OfficialIslandClient.get(this).runDemoFromUi(new OfficialIslandClient.DemoCallback() {
            @Override
            public void onStarted(OfficialIslandClient.DispatchOutcome out) {
                ui.post(() -> {
                    if (out != null && out.accepted) {
                        testSdkBtnLabel.setText("卡片已上岛（6 秒后自动播对勾收尾）");
                        sdkDetail.setText("推送成功（" + out.resultName + "）！若星流开启了默认的「进入对应应用时隐藏」，"
                                + "请现在切回桌面即可在顶部星河岛看到卡片（6 秒后自动播原生对勾收尾）。");
                    } else {
                        String code = out == null ? "UNKNOWN" : out.resultName;
                        String desc = (out != null && out.detail != null && !out.detail.isEmpty())
                                ? out.detail : "星河岛未受理本次提交";
                        sdkDetail.setText("推送未受理（" + code + "）：" + desc);
                    }
                });
            }

            @Override
            public void onFinished(OfficialIslandClient.DispatchOutcome endOut) {
                ui.post(() -> {
                    sdkDemoRunning = false;
                    testSdkBtn.setEnabled(true);
                    testSdkBtn.setAlpha(1f);
                    testSdkBtnLabel.setText("发送官方星河岛测试卡片（留存 6 秒）");
                    if (endOut != null && endOut.accepted) {
                        sdkDetail.setText("测试卡片已完成对勾收尾（" + endOut.resultName
                                + "）。支付场景下本应用不在前台，星河岛会直接正常弹出。");
                    }
                });
            }
        });
    }

    private void confirmEnableSilentDialog() {
        bindingUi = true;
        silentHideDialogSwitch.setChecked(false);
        bindingUi = false;

        new AlertDialog.Builder(this)
                .setTitle("确认开启高级静默隐身弹窗？")
                .setMessage("开启后，本模块会在命中支付人脸验证时反射修改 SystemUI AuthContainerView 布局参数以隐身底部系统弹窗，并抑制屏下指纹光斑。\n\n"
                        + "安全红线：纯指纹弹窗、需要点击“确认”的弹窗、以及允许切换设备凭据的弹窗均 100% 原样放行绝不隐身；"
                        + "任意报错或超时将自动关闭隐身弹窗（反射失败时强制恢复可见）。\n\n"
                        + "风险提示：跨版本定制 ROM 仍存在系统弹窗适配异常风险，请确认后再开启。")
                .setNegativeButton("取消", null)
                .setPositiveButton("已知晓风险并开启", (d, w) ->
                        updateConfig(currentConfig.withSilentHideFacePayDialog(true)))
                .show();
    }

    private ComponentName launcherAliasComponent() {
        return new ComponentName(this, getPackageName() + ".LauncherAlias");
    }

    private boolean isLauncherIconHidden() {
        try {
            int state = getPackageManager().getComponentEnabledSetting(launcherAliasComponent());
            return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void setLauncherIconHidden(boolean hidden) {
        try {
            getPackageManager().setComponentEnabledSetting(
                    launcherAliasComponent(),
                    hidden ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            syncDetail.setText(hidden
                    ? "已隐藏桌面图标（可随时从 LSPosed 模块列表点击打开本页）"
                    : "已恢复桌面图标显示");
        } catch (Throwable t) {
            syncDetail.setText("切换桌面图标失败：" + t.getMessage());
            bindingUi = true;
            hideLauncherIconSwitch.setChecked(isLauncherIconHidden());
            bindingUi = false;
        }
    }

    // ═══════════════════════ 状态与配置双向绑定 ═══════════════════════

    private void refreshServiceStatusAndConfig() {
        currentConfig = ConfigStore.loadForApp(this);
        bindConfigToUi(false);
        refreshStatus();
    }

    private void refreshStatus() {
        boolean connected = XposedServiceHolder.available();
        boolean sysUiInScope = connected && XposedServiceHolder.isSystemUiInScope();

        if (connected && sysUiInScope) {
            setBadge(statusBadge, "已激活", OK, OK_SOFT);
            styleTopStatusChip(topXposedChip, topXposedDot, topXposedText,
                    "已激活 · SystemUI", OK, OK_SOFT, OK_DOT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + " · SystemUI 作用域已授权");
            syncDetail.setText("配置同步：libxposed API 102 RemotePreferences 实时生效（免 Root）");
            requestScopeBtn.setVisibility(View.GONE);
        } else if (connected) {
            setBadge(statusBadge, "待授权作用域", WARN, WARN_SOFT);
            styleTopStatusChip(topXposedChip, topXposedDot, topXposedText,
                    "待授权 SystemUI", WARN, WARN_SOFT, WARN_DOT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + " · 尚未勾选 com.android.systemui 作用域");
            syncDetail.setText("请点击下方按钮或在 LSPosed 管理器中勾选「系统界面」");
            requestScopeBtn.setVisibility(View.VISIBLE);
        } else {
            setBadge(statusBadge, "本地回退", WARN, WARN_SOFT);
            styleTopStatusChip(topXposedChip, topXposedDot, topXposedText,
                    "未激活 · 本地保存", WARN, WARN_SOFT, WARN_DOT);
            statusDetail.setText("未收到 LSPosed 服务连接；离线改动将在重连后自动同步且不被覆盖");
            syncDetail.setText("配置同步：已安全保存至本地 SharedPreferences");
            requestScopeBtn.setVisibility(View.GONE);
        }
    }

    private void refreshOfficialSdkStatus() {
        OfficialIslandClient sdk = OfficialIslandClient.get(this);
        IslandClient.State st = sdk.getState();
        if (st == IslandClient.State.READY) {
            setBadge(sdkBadge, "已连接 READY", OK, OK_SOFT);
            styleTopStatusChip(topSdkChip, topSdkDot, topSdkText,
                    "星河岛 SDK 就绪", ACCENT_DEEP, ACCENT_SOFT, ACCENT);
            if (!sdkDemoRunning) {
                sdkDetail.setText("官方通信版本 7 已就绪；请确认星流「外部应用」页已开启 Siderealocean。"
                        + "提示：测试上岛后可切回桌面查看。");
                testSdkBtn.setEnabled(true);
                testSdkBtn.setAlpha(1f);
            }
        } else if (st == IslandClient.State.WAITING) {
            setBadge(sdkBadge, "等待连接", WARN, WARN_SOFT);
            styleTopStatusChip(topSdkChip, topSdkDot, topSdkText,
                    "星河岛等待连接", WARN, WARN_SOFT, WARN_DOT);
            if (!sdkDemoRunning) {
                sdkDetail.setText("等待星河岛响应（请检查星流是否启用）；未就绪时自动回退独立自绘。");
                testSdkBtn.setEnabled(true);
                testSdkBtn.setAlpha(0.85f);
            }
        } else if (st == IslandClient.State.REJECTED) {
            setBadge(sdkBadge, "连接被拒绝", WARN, WARN_SOFT);
            styleTopStatusChip(topSdkChip, topSdkDot, topSdkText,
                    "星河岛未授权", CORAL, CORAL_SOFT, CORAL);
            sdkDetail.setText("星河岛拒绝了连接，将按渲染策略回退纯系统独立自绘动效。");
            testSdkBtn.setEnabled(false);
            testSdkBtn.setAlpha(0.45f);
        } else {
            setBadge(sdkBadge, "未检测到星流", WARN, WARN_SOFT);
            styleTopStatusChip(topSdkChip, topSdkDot, topSdkText,
                    "仅独立自绘可用", TEXT_SECONDARY, 0xFFE2E8F0, TEXT_MUTED);
            sdkDetail.setText("未检测到支持通信版本 7 的星流宿主；可直接使用纯系统独立自绘 20 套原创版式。");
            testSdkBtn.setEnabled(false);
            testSdkBtn.setAlpha(0.45f);
        }
    }

    private void bindConfigToUi(boolean animateStage) {
        bindingUi = true;
        try {
            int pCol = currentConfig.accentPreset.resolvePrimary(currentConfig.overlayTheme);
            int sCol = currentConfig.accentPreset.resolveSecondary(currentConfig.overlayTheme);
            if (stageBackdrop != null) {
                if (animateStage) {
                    stageBackdrop.animatePalettePulse(pCol, sCol);
                } else {
                    stageBackdrop.setPaletteImmediate(pCol, sCol);
                }
            }
            if (previewOverlay != null) {
                previewOverlay.applyStyle(currentConfig);
            }
            if (stageSpecBadge != null) {
                stageSpecBadge.setText(currentConfig.overlayTheme.displayName
                        + " · " + Math.round(currentConfig.effectiveWidthDp())
                        + "×" + Math.round(currentConfig.effectiveHeightDp()) + "dp");
            }

            updateFilterTabStyles();
            for (OverlayTheme t : OverlayTheme.values()) {
                styleThemeVisualTile(t, t == currentConfig.overlayTheme);
            }
            themeDescText.setText(currentConfig.overlayTheme.displayName
                    + "（" + currentConfig.overlayTheme.layoutBadge + "，"
                    + Math.round(currentConfig.effectiveWidthDp()) + "×"
                    + Math.round(currentConfig.effectiveHeightDp()) + "dp）— "
                    + currentConfig.overlayTheme.description);

            // 6 档宝石色珠高亮
            for (AccentPreset p : AccentPreset.values()) {
                boolean active = (p == currentConfig.accentPreset);
                FrameLayout wrap = accentOrbFrames.get(p);
                View orb = accentOrbs.get(p);
                TextView lbl = accentLabels.get(p);
                if (wrap != null && orb != null && lbl != null) {
                    GradientDrawable ring = new GradientDrawable();
                    ring.setShape(GradientDrawable.OVAL);
                    ring.setColor(Color.TRANSPARENT);
                    if (active) {
                        int ringCol = p == AccentPreset.THEME_DEFAULT ? ACCENT
                                : (p == AccentPreset.PURE_WHITE ? 0xFF64748B : p.primaryColor);
                        ring.setStroke(dp(2), ringCol);
                        lbl.setTextColor(TEXT_PRIMARY);
                        lbl.setTypeface(Typeface.DEFAULT_BOLD);
                        orb.setScaleX(1.08f);
                        orb.setScaleY(1.08f);
                    } else {
                        ring.setStroke(dp(1), Color.TRANSPARENT);
                        lbl.setTextColor(TEXT_MUTED);
                        lbl.setTypeface(Typeface.DEFAULT);
                        orb.setScaleX(1.0f);
                        orb.setScaleY(1.0f);
                    }
                    wrap.setBackground(ring);
                }
            }

            styleSegment(sizeCompactBtn, currentConfig.cardSize == CardSizePreset.COMPACT);
            styleSegment(sizeStandardBtn, currentConfig.cardSize == CardSizePreset.STANDARD);
            styleSegment(sizeLargeBtn, currentConfig.cardSize == CardSizePreset.LARGE);

            boolean cornerEditable = currentConfig.overlayTheme.shapeKind == OverlayTheme.ShapeKind.ROUNDED_RECT;
            cornerSeekBar.setEnabled(cornerEditable);
            cornerSeekBar.setAlpha(cornerEditable ? 1f : 0.42f);
            int cornerProgress = currentConfig.cardCornerDp == 0
                    ? 0
                    : (currentConfig.cardCornerDp - AuthConstants.CARD_CORNER_MIN_DP + 1);
            cornerSeekBar.setProgress(Math.max(0, Math.min(cornerSeekBar.getMax(), cornerProgress)));
            updateCornerLabel();

            int offsetProgress = currentConfig.cardOffsetYDp - AuthConstants.CARD_OFFSET_Y_MIN_DP;
            offsetYSeekBar.setProgress(Math.max(0, Math.min(offsetYSeekBar.getMax(), offsetProgress)));
            updateOffsetYLabel();

            particlesSwitch.setChecked(currentConfig.particlesEnabled);
            shakeSwitch.setChecked(currentConfig.shakeEnabled);

            enabledSwitch.setChecked(currentConfig.enabled);
            nativeCameraFaceSwitch.setChecked(currentConfig.nativeCameraFaceEnabled);
            hidePureFaceSwitch.setChecked(currentConfig.hideNativeIconPureFace);
            silentHideDialogSwitch.setChecked(currentConfig.silentHideFacePayDialog);
            hideLauncherIconSwitch.setChecked(isLauncherIconHidden());

            FacePayConfig.RenderMode rm = currentConfig.renderMode;
            styleSegment(renderAutoBtn, rm == FacePayConfig.RenderMode.OFFICIAL_SDK_WITH_FALLBACK);
            styleSegment(renderSdkOnlyBtn, rm == FacePayConfig.RenderMode.OFFICIAL_SDK_ONLY);
            styleSegment(renderOverlayOnlyBtn, rm == FacePayConfig.RenderMode.OVERLAY_ONLY);

            if (rm == FacePayConfig.RenderMode.OFFICIAL_SDK_WITH_FALLBACK) {
                engineSummaryText.setText("当前策略：优先星河岛官方公开 SDK 0.1.3，未就绪自动回退独立自绘");
            } else if (rm == FacePayConfig.RenderMode.OFFICIAL_SDK_ONLY) {
                engineSummaryText.setText("当前策略：仅通过星河岛官方公开 SDK 0.1.3 投岛（不挂自绘浮层）");
            } else {
                engineSummaryText.setText("当前策略：始终使用原创独立自绘（当前版式："
                        + currentConfig.overlayTheme.displayName + "）");
            }

            boolean isPay = currentConfig.triggerMode == FacePayConfig.TriggerMode.PAYMENT_FIRST;
            styleSegment(triggerPayBtn, isPay);
            styleSegment(triggerAllBtn, !isPay);

            boolean isBelow = currentConfig.positionMode == FacePayConfig.PositionMode.BELOW_CUTOUT;
            styleSegment(posBelowBtn, isBelow);
            styleSegment(posWrapBtn, !isBelow);
        } finally {
            bindingUi = false;
        }
    }

    private void updateCornerLabel() {
        OverlayTheme.ShapeKind kind = currentConfig.overlayTheme.shapeKind;
        if (kind == OverlayTheme.ShapeKind.CIRCLE) {
            cornerValueText.setText("正圆固定");
        } else if (kind == OverlayTheme.ShapeKind.FULL_PILL) {
            cornerValueText.setText("药丸固定");
        } else if (kind == OverlayTheme.ShapeKind.CHAMFERED_HUD) {
            cornerValueText.setText("斜切自动");
        } else if (currentConfig.cardCornerDp == 0) {
            cornerValueText.setText("自动 " + Math.round(currentConfig.effectiveCornerDp()) + "dp");
        } else {
            cornerValueText.setText(currentConfig.cardCornerDp + "dp");
        }
    }

    private void updateOffsetYLabel() {
        int v = currentConfig.cardOffsetYDp;
        offsetYValueText.setText((v > 0 ? "+" : "") + v + "dp");
    }

    private void updateConfig(FacePayConfig next) {
        currentConfig = next;
        bindConfigToUi(false);
        persistCurrentConfig();
    }

    private void updateConfigWithPulse(FacePayConfig next) {
        currentConfig = next;
        bindConfigToUi(true);
        persistCurrentConfig();
    }

    private void persistCurrentConfig() {
        ConfigStore.SaveResult res = ConfigStore.saveForApp(this, currentConfig);
        if (res.remoteSynced) {
            syncDetail.setText("配置已实时同步至 LSPosed RemotePreferences（SystemUI 即刻生效）");
        } else if (res.localSaved) {
            syncDetail.setText("已离线保存至本地，LSPosed 连接后将优先推送本次改动");
        }
    }

    private void triggerRequestSystemUiScope() {
        try {
            XposedServiceHolder.requestSystemUiScope(new IXposedScopeCallback.Stub() {
                @Override
                public void onScopeRequestApproved(List<String> approved) {
                    ui.post(() -> {
                        syncDetail.setText("SystemUI 作用域已获批：" + approved);
                        refreshStatus();
                    });
                }

                @Override
                public void onScopeRequestFailed(String message) {
                    ui.post(() -> syncDetail.setText("作用域申请未通过：" + message));
                }
            });
        } catch (Throwable t) {
            syncDetail.setText("请在 LSPosed 管理器中手动勾选「系统界面」作用域");
        }
    }

    // ═══════════════════════ 动效预览编排 ═══════════════════════

    /** 灵感随缘换款后播一次短促轻快的动态演示并平滑停回静态待机（零常驻 GPU）。 */
    private void playQuickPreviewBurst() {
        cancelDemoSequence();
        demoStateLabel.setText(currentConfig.overlayTheme.displayName + " · 预览中");
        previewOverlay.showDetecting();

        scheduleDemo(950L, () -> {
            demoStateLabel.setText("验证通过");
            previewOverlay.playSuccess();
        });
        scheduleDemo(2200L, () -> {
            demoStateLabel.setText("轻触卡片试播");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoSuccess() {
        cancelDemoSequence();
        demoStateLabel.setText(currentConfig.overlayTheme.displayName + " · 扫描中");
        previewOverlay.showDetecting();

        scheduleDemo(650L, () -> {
            demoStateLabel.setText("Help 提示");
            previewOverlay.showHelp("请正对屏幕");
        });
        scheduleDemo(1350L, () -> {
            demoStateLabel.setText("验证成功");
            previewOverlay.playSuccess();
        });
        scheduleDemo(2750L, () -> {
            demoStateLabel.setText("轻触卡片试播");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFailRetrySuccess() {
        cancelDemoSequence();
        demoStateLabel.setText(currentConfig.overlayTheme.displayName + " · 扫描中");
        previewOverlay.showDetecting();

        scheduleDemo(900L, () -> {
            demoStateLabel.setText(currentConfig.shakeEnabled ? "未匹配 · 抖动" : "未匹配");
            previewOverlay.playFailRetryable();
        });
        scheduleDemo(1850L, () -> {
            demoStateLabel.setText("重试扫描");
            previewOverlay.resumeDetecting();
        });
        scheduleDemo(2950L, () -> {
            demoStateLabel.setText("重试成功");
            previewOverlay.playSuccess();
        });
        scheduleDemo(4350L, () -> {
            demoStateLabel.setText("轻触卡片试播");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFingerprintDismiss() {
        cancelDemoSequence();
        demoStateLabel.setText("扫描中");
        previewOverlay.showDetecting();

        scheduleDemo(1050L, () -> {
            demoStateLabel.setText("指纹静默收起");
            previewOverlay.dismissSmooth();
        });
        scheduleDemo(1650L, () -> {
            demoStateLabel.setText("轻触卡片试播");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void scheduleDemo(long delayMs, Runnable task) {
        demoTasks.add(task);
        ui.postDelayed(task, delayMs);
    }

    private void cancelDemoSequence() {
        for (Runnable r : demoTasks) {
            ui.removeCallbacks(r);
        }
        demoTasks.clear();
    }

    // ═══════════════════════ 轻盈高质感纯代码 UI 构建器 ═══════════════════════

    private LinearLayout makeElevatedCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG_CARD);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), BORDER_CARD);
        card.setBackground(bg);
        card.setElevation(dp(3));
        return card;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeValueChip() {
        TextView tv = new TextView(this);
        tv.setTextColor(ACCENT_DEEP);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT_SOFT);
        bg.setCornerRadius(dp(99));
        tv.setBackground(bg);
        return tv;
    }

    private SeekBar makeVibrantSeekBar(int max) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFCBD5E1));
        return bar;
    }

    private Switch makeVibrantSwitch() {
        Switch sw = new Switch(this);
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        sw.setThumbTintList(new ColorStateList(states, new int[]{0xFF0284C7, 0xFFF8FAFC}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{0xFF7DD3FC, 0xFFCBD5E1}));
        return sw;
    }

    private View makeSwitchRow(String title, String subtitle, Switch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(6));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(13.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(TEXT_MUTED);
        s.setTextSize(11.5f);
        s.setPadding(0, dp(2), dp(10), 0);
        texts.addView(s);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        return row;
    }

    private View makeOptionLabel(String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(6));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(13.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(TEXT_MUTED);
        s.setTextSize(11.5f);
        s.setPadding(0, dp(2), 0, 0);
        box.addView(s);
        return box;
    }

    private LinearLayout makeSegmentContainer() {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFE9F0FA);
        bg.setCornerRadius(dp(13));
        seg.setBackground(bg);
        return seg;
    }

    private TextView makeSegmentButton(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(12f);
        tv.setPadding(dp(6), dp(9), dp(6), dp(9));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        attachSpringTouch(tv);
        return tv;
    }

    private void styleSegment(TextView tv, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (active) {
            bg.setColor(BG_CARD);
            bg.setStroke(dp(1), 0xFF7DD3FC);
            tv.setTextColor(ACCENT_DEEP);
            tv.setElevation(dp(2));
        } else {
            bg.setColor(Color.TRANSPARENT);
            tv.setTextColor(TEXT_SECONDARY);
            tv.setElevation(0f);
        }
        tv.setBackground(bg);
    }

    private TextView makeActionPill(String text, int bgColor, int textColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(12));
        tv.setBackground(bg);
        return tv;
    }

    private void setBadge(TextView tv, String text, int fg, int bg) {
        tv.setText(text);
        tv.setTextColor(fg);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(99));
        tv.setBackground(d);
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(0xFFE6EEF8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(9);
        lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private void addSpacer(LinearLayout parent, int heightDp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
    }

    /** 物理弹簧按压微交互（仅在触摸期间运行，140ms 精准归位，待机 0% GPU）。 */
    private void attachSpringTouch(View target) {
        target.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                v.animate().cancel();
                v.animate().scaleX(0.955f).scaleY(0.955f).setDuration(90L).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(new OvershootInterpolator(1.8f))
                        .start();
            }
            return false;
        });
    }

    private static void detachFromParent(View v) {
        if (v == null) return;
        if (v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private static int blendWithWhite(int color, float whiteRatio) {
        float inv = 1f - whiteRatio;
        int r = Math.round(Color.red(color) * inv + 255f * whiteRatio);
        int g = Math.round(Color.green(color) * inv + 255f * whiteRatio);
        int b = Math.round(Color.blue(color) * inv + 255f * whiteRatio);
        return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
    }

    private static int darkenColor(int color, float factor) {
        float keep = Math.max(0f, 1f - factor);
        int r = Math.round(Color.red(color) * keep);
        int g = Math.round(Color.green(color) * keep);
        int b = Math.round(Color.blue(color) * keep);
        return Color.rgb(r, g, b);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
