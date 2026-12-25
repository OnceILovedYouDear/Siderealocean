package com.facepayisland.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.astraisland.sdk.IslandClient;
import com.facepayisland.BuildConfig;
import com.facepayisland.R;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.ui.FacePayOverlayView;

import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.service.IXposedScopeCallback;

/**
 * Siderealocean v1.1.0 设置与本地动效预览页。
 *
 * 合规特性：
 * - 零第三方 UI 依赖、待机 0% GPU 空转、无 INTERNET 权限；
 * - 仅作用域 com.android.systemui，彻底不包含支付密码存储或自动代填功能；
 * - 实时显示星河岛官方公开 SDK 0.1.3 连接状态并支持一键测试官方卡片。
 */
public final class MainActivity extends Activity {

    private static final int BG_PAGE = 0xFFF4F7FB;
    private static final int BG_CARD = 0xFFFFFFFF;
    private static final int BORDER_CARD = 0xFFE2E8F0;
    private static final int BG_STAGE = 0xFF0B1220;
    private static final int TEXT_PRIMARY = 0xFF0F172A;
    private static final int TEXT_SECONDARY = 0xFF475569;
    private static final int TEXT_MUTED = 0xFF64748B;
    private static final int ACCENT = 0xFF0284C7;
    private static final int ACCENT_SOFT = 0xFFE0F2FE;
    private static final int OK = 0xFF16A34A;
    private static final int OK_SOFT = 0xFFDCFCE7;
    private static final int WARN = 0xFFD97706;
    private static final int WARN_SOFT = 0xFFFEF3C7;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Runnable> demoTasks = new ArrayList<>();
    private final Runnable serviceListener = () -> ui.post(this::refreshServiceStatusAndConfig);
    private final Runnable sdkStateListener = () -> ui.post(this::refreshOfficialSdkStatus);

    private FacePayConfig currentConfig = FacePayConfig.defaults();
    private boolean bindingUi = false;

    private TextView statusBadge;
    private TextView statusDetail;
    private TextView syncDetail;
    private TextView requestScopeBtn;

    private TextView sdkBadge;
    private TextView sdkDetail;
    private TextView testSdkBtn;

    private TextView demoStateLabel;
    private FacePayOverlayView previewOverlay;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentConfig = ConfigStore.loadForApp(this);
        setContentView(buildContentView());
        configureWindow();
        bindConfigToUi();
        refreshStatus();
        refreshOfficialSdkStatus();
        XposedServiceHolder.addListener(serviceListener);
        OfficialIslandClient.get(this).addStateListener(sdkStateListener);
        ui.postDelayed(this::refreshStatus, 600L);
        ui.postDelayed(this::refreshOfficialSdkStatus, 700L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceStatusAndConfig();
        refreshOfficialSdkStatus();
    }

    @Override
    protected void onPause() {
        cancelDemoSequence();
        if (previewOverlay != null) {
            previewOverlay.showStaticIdleForPreview();
        }
        if (demoStateLabel != null) {
            demoStateLabel.setText("静态待机");
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        XposedServiceHolder.removeListener(serviceListener);
        OfficialIslandClient.get(this).removeStateListener(sdkStateListener);
        cancelDemoSequence();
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

    private View buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_PAGE);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(28));
        scroll.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 品牌顶栏
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(4), dp(4), dp(14));

        ImageView brandIcon = new ImageView(this);
        brandIcon.setImageResource(R.drawable.ic_brand);
        brandIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        brandIcon.setContentDescription("Siderealocean");
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        iconLp.rightMargin = dp(12);
        header.addView(brandIcon, iconLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("Siderealocean");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(title);

        TextView sub = new TextView(this);
        sub.setText("星河岛官方公开 SDK 0.1.3 · 独立自绘双引擎 · 仅 SystemUI · 零联网");
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(3), 0, 0);
        titleBox.addView(sub);

        header.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        // 1. 模块状态与星河岛官方 SDK 状态卡片
        root.addView(buildStatusCard());
        addSpacer(root, 12);

        // 2. 本地自绘动效实时预览（默认静态 0% GPU）
        root.addView(buildPreviewCard());
        addSpacer(root, 12);

        // 3. 渲染引擎与策略配置卡片
        root.addView(buildSettingsCard());
        addSpacer(root, 12);

        // 4. 风险与边界披露卡片
        root.addView(buildDisclosureCard());
        addSpacer(root, 14);

        TextView footer = new TextView(this);
        footer.setText("Siderealocean v" + BuildConfig.VERSION_NAME
                + " · API 102 (protective) · 仅作用域 SystemUI · 无联网权限");
        footer.setTextColor(TEXT_MUTED);
        footer.setTextSize(11.5f);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        return scroll;
    }

    private View buildStatusCard() {
        LinearLayout card = makeCard();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView cardTitle = makeSectionTitle("模块与官方 SDK 状态");
        topRow.addView(cardTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusBadge = new TextView(this);
        statusBadge.setTextSize(12f);
        statusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        statusBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        topRow.addView(statusBadge);
        card.addView(topRow);

        statusDetail = new TextView(this);
        statusDetail.setTextColor(TEXT_SECONDARY);
        statusDetail.setTextSize(13f);
        statusDetail.setPadding(0, dp(8), 0, 0);
        card.addView(statusDetail);

        syncDetail = new TextView(this);
        syncDetail.setTextColor(TEXT_MUTED);
        syncDetail.setTextSize(12f);
        syncDetail.setPadding(0, dp(4), 0, 0);
        card.addView(syncDetail);

        requestScopeBtn = makeActionPill("申请 com.android.systemui 作用域", ACCENT, Color.WHITE);
        requestScopeBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpBtn.topMargin = dp(10);
        requestScopeBtn.setOnClickListener(v -> triggerRequestSystemUiScope());
        card.addView(requestScopeBtn, lpBtn);

        card.addView(makeDivider());

        // 星河岛官方公开 SDK 0.1.3 状态行
        LinearLayout sdkRow = new LinearLayout(this);
        sdkRow.setOrientation(LinearLayout.HORIZONTAL);
        sdkRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView sdkTitle = new TextView(this);
        sdkTitle.setText("星河岛官方公开 SDK 0.1.3");
        sdkTitle.setTextColor(TEXT_PRIMARY);
        sdkTitle.setTextSize(14f);
        sdkTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sdkRow.addView(sdkTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sdkBadge = new TextView(this);
        sdkBadge.setTextSize(11.5f);
        sdkBadge.setTypeface(Typeface.DEFAULT_BOLD);
        sdkBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        sdkRow.addView(sdkBadge);
        card.addView(sdkRow);

        sdkDetail = new TextView(this);
        sdkDetail.setTextColor(TEXT_SECONDARY);
        sdkDetail.setTextSize(12f);
        sdkDetail.setPadding(0, dp(6), 0, 0);
        card.addView(sdkDetail);

        testSdkBtn = makeActionPill("发送一条官方星河岛测试卡片", 0xFF0F766E, Color.WHITE);
        LinearLayout.LayoutParams lpTest = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTest.topMargin = dp(8);
        testSdkBtn.setOnClickListener(v -> {
            testSdkBtn.setEnabled(false);
            testSdkBtn.setText("正在通过官方 SDK 推送...");
            OfficialIslandClient.get(this).runDemoFromUi(() -> ui.post(() -> {
                testSdkBtn.setEnabled(true);
                testSdkBtn.setText("发送一条官方星河岛测试卡片");
                refreshOfficialSdkStatus();
            }));
        });
        card.addView(testSdkBtn, lpTest);

        return card;
    }

    private View buildPreviewCard() {
        LinearLayout card = makeCard();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = makeSectionTitle("独立自绘动效实时预览");
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        demoStateLabel = new TextView(this);
        demoStateLabel.setText("静态待机");
        demoStateLabel.setTextColor(ACCENT);
        demoStateLabel.setTextSize(12f);
        demoStateLabel.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(demoStateLabel);
        card.addView(head);

        FrameLayout stage = new FrameLayout(this);
        GradientDrawable stageBg = new GradientDrawable();
        stageBg.setColor(BG_STAGE);
        stageBg.setCornerRadius(dp(18));
        stage.setBackground(stageBg);
        stage.setPadding(dp(12), dp(12), dp(12), dp(14));

        View cameraHole = new View(this);
        GradientDrawable holeBg = new GradientDrawable();
        holeBg.setShape(GradientDrawable.OVAL);
        holeBg.setColor(0xFF1E293B);
        holeBg.setStroke(dp(1), 0xFF334155);
        cameraHole.setBackground(holeBg);
        FrameLayout.LayoutParams holeLp = new FrameLayout.LayoutParams(dp(14), dp(14));
        holeLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        stage.addView(cameraHole, holeLp);

        previewOverlay = new FacePayOverlayView(this);
        previewOverlay.setPreviewMode(true);
        FrameLayout.LayoutParams overlayLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        overlayLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        overlayLp.topMargin = dp(22);
        stage.addView(previewOverlay, overlayLp);
        previewOverlay.showStaticIdleForPreview();

        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(148));
        stageLp.topMargin = dp(10);
        card.addView(stage, stageLp);

        LinearLayout btnRow1 = new LinearLayout(this);
        btnRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(10);

        TextView demoSuccess = makeActionPill("扫描 → 成功对勾", 0xFF0F766E, Color.WHITE);
        demoSuccess.setOnClickListener(v -> playDemoSuccess());

        TextView demoFailRetry = makeActionPill("失败抖动 → 重试成功", 0xFFB45309, Color.WHITE);
        demoFailRetry.setOnClickListener(v -> playDemoFailRetrySuccess());

        LinearLayout.LayoutParams halfLeft = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        halfLeft.rightMargin = dp(6);
        LinearLayout.LayoutParams halfRight = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        halfRight.leftMargin = dp(6);

        btnRow1.addView(demoSuccess, halfLeft);
        btnRow1.addView(demoFailRetry, halfRight);
        card.addView(btnRow1, rowLp);

        TextView demoFpDismiss = makeActionPill("指纹共存静默收起（modality=2）", 0xFF334155, Color.WHITE);
        demoFpDismiss.setOnClickListener(v -> playDemoFingerprintDismiss());
        LinearLayout.LayoutParams fullBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fullBtnLp.topMargin = dp(8);
        card.addView(demoFpDismiss, fullBtnLp);

        return card;
    }

    private View buildSettingsCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("渲染引擎与策略配置"));

        // 1. 总开关
        enabledSwitch = new Switch(this);
        card.addView(makeSwitchRow("启用人脸支付动画",
                "仅作用域 com.android.systemui，锁屏态始终不干扰原版锁屏解锁", enabledSwitch));

        // 2. 渲染引擎三档选择
        card.addView(makeDivider());
        card.addView(makeOptionLabel("渲染引擎（零星流内部逆向）",
                "官方 SDK 需在星流「外部应用」页允许 Siderealocean；独立自绘仅依据系统 DisplayCutout 定位"));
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
        engineSummaryText.setTextColor(ACCENT);
        engineSummaryText.setTextSize(12f);
        engineSummaryText.setPadding(0, dp(6), 0, dp(2));
        card.addView(engineSummaryText);

        // 3. 监听原生刷脸前摄（触发源 B，按需查询）
        card.addView(makeDivider());
        nativeCameraFaceSwitch = new Switch(this);
        card.addView(makeSwitchRow("监听支付宝/微信/云闪付原生刷脸",
                "零侵入支付进程；仅在白名单应用真正开启前摄时按需核对顶层页，日常 0 查询",
                nativeCameraFaceSwitch));

        // 4. 触发模式
        card.addView(makeDivider());
        card.addView(makeOptionLabel("BiometricPrompt 触发范围",
                "支付优先：命中主流支付/银行包名或支付相关提示词；始终排除系统与锁屏"));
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

        // 5. 独立自绘展开位置
        card.addView(makeDivider());
        card.addView(makeOptionLabel("独立自绘展开位置",
                "摄像头下方：位于系统 DisplayCutout 与状态带下方；居中包孔：贴近前摄挖孔（不修改星流窗口）"));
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

        // 6. 高级 SystemUI 视觉选项（默认全部关闭）
        card.addView(makeDivider());
        hidePureFaceSwitch = new Switch(this);
        card.addView(makeSwitchRow("纯人脸弹窗隐藏系统原生图标（高级·默认关）",
                "仅对纯人脸传感器弹窗隐藏 id/biometric_icon；指纹共存弹窗永不隐藏",
                hidePureFaceSwitch));

        card.addView(makeDivider());
        silentHideDialogSwitch = new Switch(this);
        card.addView(makeSwitchRow("静默隐藏免确认人脸支付弹窗（高级·默认关）",
                "开启后会反射隐身非需确认、非设备凭据的系统人脸弹窗并抑制屏下指纹光斑；内置全错误码与硬超时退回防死锁",
                silentHideDialogSwitch));

        // 7. 隐藏桌面启动图标
        card.addView(makeDivider());
        hideLauncherIconSwitch = new Switch(this);
        card.addView(makeSwitchRow("隐藏桌面图标",
                "隐藏后仍可在 LSPosed 管理器模块列表中点击「Siderealocean」打开本设置页",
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

    private View buildDisclosureCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("风险披露与合规说明"));

        TextView notice = new TextView(this);
        notice.setText(
                "1. 作用域与权限：本模块仅作用域 com.android.systemui，不注入任何支付 App，不读取、不保存、不自动输入任何支付密码；"
                        + "不申请 INTERNET 权限与任何危险权限，仅含星河岛官方公开 SDK 0.1.3 自动合并的普通投送权限 PUBLISH_ACTIVITY。\n"
                        + "2. 星河岛官方接入：不逆向耦合星流内部类、不读取星流私有配置、不篡改星流窗口透明度；"
                        + "星河岛展示均通过官方公开 SDK（https://astraflow.cc/island/）完成。\n"
                        + "3. SystemUI 反射风险：模块通过 LSPosed 在 SystemUI 内 Hook AuthController / AuthContainerView / "
                        + "IBiometricSysuiReceiver 并仅在前摄打开时按需核对顶层页。高级「静默隐藏弹窗」默认关闭，"
                        + "不同 Android/ROM 版本可能存在界面适配差异；模块已启用 exceptionMode=protective，"
                        + "如遇异常请在 LSPosed 禁用本模块并重启系统界面。");
        notice.setTextColor(0xFF78350F);
        notice.setTextSize(11.5f);
        notice.setLineSpacing(dp(2), 1.08f);
        notice.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(WARN_SOFT);
        bg.setCornerRadius(dp(10));
        notice.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        card.addView(notice, lp);

        return card;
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

    // ───────────────────── 状态与配置绑定 ─────────────────────

    private void refreshServiceStatusAndConfig() {
        currentConfig = ConfigStore.loadForApp(this);
        bindConfigToUi();
        refreshStatus();
    }

    private void refreshStatus() {
        boolean connected = XposedServiceHolder.available();
        boolean sysUiInScope = connected && XposedServiceHolder.isSystemUiInScope();

        if (connected && sysUiInScope) {
            setBadge(statusBadge, "已激活", OK, OK_SOFT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + "\nSystemUI 作用域：已授权（仅作用域系统界面，零侵入支付 App）");
            syncDetail.setText("配置同步：libxposed API 102 RemotePreferences 实时生效（免 Root）");
            requestScopeBtn.setVisibility(View.GONE);
        } else if (connected) {
            setBadge(statusBadge, "待授权作用域", WARN, WARN_SOFT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + "\n尚未勾选 com.android.systemui 作用域");
            syncDetail.setText("请点击下方按钮或在 LSPosed 管理器中勾选「系统界面」");
            requestScopeBtn.setVisibility(View.VISIBLE);
        } else {
            setBadge(statusBadge, "未激活（本地回退）", WARN, WARN_SOFT);
            statusDetail.setText("未收到 LSPosed 服务连接；离线修改的配置将在重连后自动同步且不被覆盖");
            syncDetail.setText("配置同步：已安全保存至本地 SharedPreferences");
            requestScopeBtn.setVisibility(View.GONE);
        }
    }

    private void refreshOfficialSdkStatus() {
        OfficialIslandClient sdk = OfficialIslandClient.get(this);
        IslandClient.State st = sdk.getState();
        if (st == IslandClient.State.READY) {
            setBadge(sdkBadge, "已连接 READY", OK, OK_SOFT);
            sdkDetail.setText("官方通信版本 7 已就绪；请确认在星流「外部应用」页已开启 Siderealocean。");
            testSdkBtn.setEnabled(true);
            testSdkBtn.setAlpha(1f);
        } else if (st == IslandClient.State.WAITING) {
            setBadge(sdkBadge, "等待连接 WAITING", WARN, WARN_SOFT);
            sdkDetail.setText("等待星河岛响应（请检查星流与星河岛是否启用）；未就绪时自动回退独立自绘。");
            testSdkBtn.setEnabled(true);
            testSdkBtn.setAlpha(0.85f);
        } else if (st == IslandClient.State.REJECTED) {
            setBadge(sdkBadge, "连接被拒绝", WARN, WARN_SOFT);
            sdkDetail.setText("星河岛拒绝了连接，将按渲染策略回退纯系统独立自绘动效。");
            testSdkBtn.setEnabled(false);
            testSdkBtn.setAlpha(0.45f);
        } else {
            setBadge(sdkBadge, "未安装/未启用星流", WARN, WARN_SOFT);
            sdkDetail.setText("未检测到支持通信版本 7 的星流宿主；可直接使用纯系统独立自绘 60/120fps 动效。");
            testSdkBtn.setEnabled(false);
            testSdkBtn.setAlpha(0.45f);
        }
    }

    private void bindConfigToUi() {
        bindingUi = true;
        try {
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
                engineSummaryText.setText("当前策略：优先星河岛官方公开 SDK 0.1.3 投岛，未就绪/未授权自动回退独立自绘");
            } else if (rm == FacePayConfig.RenderMode.OFFICIAL_SDK_ONLY) {
                engineSummaryText.setText("当前策略：仅通过星河岛官方公开 SDK 0.1.3 投岛（不挂 SystemUI 自绘浮层）");
            } else {
                engineSummaryText.setText("当前策略：仅使用基于系统 DisplayCutout 的独立自绘 60/120fps Face ID 动效");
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

    private void updateConfig(FacePayConfig next) {
        currentConfig = next;
        bindConfigToUi();
        ConfigStore.SaveResult res = ConfigStore.saveForApp(this, next);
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

    // ───────────────────── 动效预览编排 ─────────────────────

    private void playDemoSuccess() {
        cancelDemoSequence();
        demoStateLabel.setText("扫描中…");
        previewOverlay.showDetecting();

        scheduleDemo(650L, () -> {
            demoStateLabel.setText("Help 提示");
            previewOverlay.showHelp("请正对屏幕");
        });
        scheduleDemo(1350L, () -> {
            demoStateLabel.setText("验证成功（绿色对勾）");
            previewOverlay.playSuccess();
        });
        scheduleDemo(2750L, () -> {
            demoStateLabel.setText("静态待机");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFailRetrySuccess() {
        cancelDemoSequence();
        demoStateLabel.setText("扫描中…");
        previewOverlay.showDetecting();

        scheduleDemo(900L, () -> {
            demoStateLabel.setText("未匹配（阻尼抖动）");
            previewOverlay.playFailRetryable();
        });
        scheduleDemo(1850L, () -> {
            demoStateLabel.setText("重试恢复扫描");
            previewOverlay.resumeDetecting();
        });
        scheduleDemo(2950L, () -> {
            demoStateLabel.setText("重试成功（对勾）");
            previewOverlay.playSuccess();
        });
        scheduleDemo(4350L, () -> {
            demoStateLabel.setText("静态待机");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFingerprintDismiss() {
        cancelDemoSequence();
        demoStateLabel.setText("扫描中…");
        previewOverlay.showDetecting();

        scheduleDemo(1050L, () -> {
            demoStateLabel.setText("指纹通过 → 静默收起");
            previewOverlay.dismissSmooth();
        });
        scheduleDemo(1650L, () -> {
            demoStateLabel.setText("静态待机");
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

    // ───────────────────── 轻量纯代码 UI 构建器 ─────────────────────

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG_CARD);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), BORDER_CARD);
        card.setBackground(bg);
        return card;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(15.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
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
        t.setTextSize(14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(TEXT_MUTED);
        s.setTextSize(12f);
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
        t.setTextSize(14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(TEXT_MUTED);
        s.setTextSize(12f);
        s.setPadding(0, dp(2), 0, 0);
        box.addView(s);
        return box;
    }

    private LinearLayout makeSegmentContainer() {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF1F5F9);
        bg.setCornerRadius(dp(12));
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
        return tv;
    }

    private void styleSegment(TextView tv, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        if (active) {
            bg.setColor(BG_CARD);
            bg.setStroke(dp(1), 0xFFBAE6FD);
            tv.setTextColor(ACCENT);
        } else {
            bg.setColor(Color.TRANSPARENT);
            tv.setTextColor(TEXT_SECONDARY);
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
        bg.setCornerRadius(dp(11));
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
        v.setBackgroundColor(0xFFE2E8F0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private void addSpacer(LinearLayout parent, int heightDp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
