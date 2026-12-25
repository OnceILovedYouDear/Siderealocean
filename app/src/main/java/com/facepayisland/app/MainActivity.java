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
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.facepayisland.BuildConfig;
import com.facepayisland.R;
import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.FacePayConfig;
import com.facepayisland.core.PasswordVault;
import com.facepayisland.ui.FacePayOverlayView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.libxposed.service.IXposedScopeCallback;

/**
 * FacePayIsland v0.3.0 设置、微信纯面部支付配置与本地动效预览页。
 * 零第三方 UI 依赖、待机 0% GPU 空转、零 INTERNET 权限。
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
    private static final int DANGER = 0xFFDC2626;
    private static final int DANGER_SOFT = 0xFFFEE2E2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Runnable> demoTasks = new ArrayList<>();
    private final Runnable serviceListener = () -> ui.post(this::refreshServiceStatusAndConfig);

    private FacePayConfig currentConfig = FacePayConfig.defaults();
    private boolean bindingUi = false;

    private TextView statusBadge;
    private TextView statusDetail;
    private TextView syncDetail;
    private TextView requestScopeBtn;
    private TextView demoStateLabel;
    private FacePayOverlayView previewOverlay;

    // 微信纯面部支付卡片控件
    private Switch wechatFacePaySwitch;
    private TextView wechatPwdBadge;
    private TextView wechatPwdHint;
    private TextView setPwdBtn;
    private TextView clearPwdBtn;
    private TextView requestWxScopeBtn;

    // 静默隐身与渲染配置控件
    private Switch enabledSwitch;
    private Switch preferAstraSwitch;
    private Switch silentHideDialogSwitch;
    private Switch silentHideAllSwitch;
    private Switch nativeCameraFaceSwitch;
    private Switch hidePureFaceSwitch;
    private Switch fadeAstraSwitch;
    private Switch hideLauncherIconSwitch;
    private TextView engineSummaryText;
    private TextView triggerPayBtn;
    private TextView triggerAllBtn;
    private TextView posBelowBtn;
    private TextView posWrapBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentConfig = ConfigStore.loadForApp(this);
        setContentView(buildContentView());
        configureWindow();
        bindConfigToUi();
        refreshStatus();
        XposedServiceHolder.addListener(serviceListener);
        ui.postDelayed(this::refreshStatus, 600L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceStatusAndConfig();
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

        // 品牌顶栏（图标 + Siderealocean 标题）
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
        sub.setText("星流原生人脸大卡片 · 静默无弹窗 0 指纹光斑 · 微信纯面部支付 · 零联网");
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(3), 0, 0);
        titleBox.addView(sub);

        header.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        // 1. 模块状态与作用域卡片
        root.addView(buildStatusCard());
        addSpacer(root, 12);

        // 2. 微信纯面部支付卡片（v0.3.0 新增）
        root.addView(buildWeChatFacePayCard());
        addSpacer(root, 12);

        // 3. 沉浸式本地动效预览舞台（默认静态 0% GPU）
        root.addView(buildPreviewCard());
        addSpacer(root, 12);

        // 4. 策略与视觉配置卡片
        root.addView(buildSettingsCard());
        addSpacer(root, 14);

        // 底部版本与安全边界
        TextView footer = new TextView(this);
        footer.setText("Siderealocean v" + BuildConfig.VERSION_NAME
                + " · API 102 · 作用域 systemui + 微信(可选) · 0 权限无联网");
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

        TextView cardTitle = makeSectionTitle("模块运行状态");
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
        requestScopeBtn.setOnClickListener(v -> triggerRequestScope(
                Arrays.asList("com.android.systemui", AuthConstants.WECHAT_PACKAGE_NAME)));
        card.addView(requestScopeBtn, lpBtn);

        return card;
    }

    private View buildWeChatFacePayCard() {
        LinearLayout card = makeCard();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = makeSectionTitle("微信纯面部支付");
        topRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        wechatPwdBadge = new TextView(this);
        wechatPwdBadge.setTextSize(11.5f);
        wechatPwdBadge.setTypeface(Typeface.DEFAULT_BOLD);
        wechatPwdBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        topRow.addView(wechatPwdBadge);
        card.addView(topRow);

        wechatFacePaySwitch = new Switch(this);
        card.addView(makeSwitchRow("启用微信纯面部支付",
                "仅刷脸不亮屏下指纹，通过后拟人化间隔自动输入 6 位密码，失败即退回手输",
                wechatFacePaySwitch));

        wechatPwdHint = new TextView(this);
        wechatPwdHint.setTextColor(TEXT_SECONDARY);
        wechatPwdHint.setTextSize(12f);
        wechatPwdHint.setPadding(0, dp(4), 0, dp(8));
        card.addView(wechatPwdHint);

        // 密码录入 / 修改 + 一键清除按钮行
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        setPwdBtn = makeActionPill("录入 6 位支付密码", ACCENT, Color.WHITE);
        setPwdBtn.setOnClickListener(v -> showSetPinDialog());

        clearPwdBtn = makeActionPill("一键清除密码", DANGER_SOFT, DANGER);
        clearPwdBtn.setOnClickListener(v -> confirmClearPassword());

        LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpLeft.rightMargin = dp(6);
        LinearLayout.LayoutParams lpRight = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpRight.leftMargin = dp(6);
        btnRow.addView(setPwdBtn, lpLeft);
        btnRow.addView(clearPwdBtn, lpRight);
        card.addView(btnRow);

        requestWxScopeBtn = makeActionPill("在 LSPosed 申请勾选微信作用域", 0xFF0F766E, Color.WHITE);
        requestWxScopeBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpWxBtn = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpWxBtn.topMargin = dp(8);
        requestWxScopeBtn.setOnClickListener(v -> triggerRequestScope(
                Arrays.asList(AuthConstants.WECHAT_PACKAGE_NAME)));
        card.addView(requestWxScopeBtn, lpWxBtn);

        // 醒目冲突与前置提示框
        TextView notice = new TextView(this);
        notice.setText("使用提示：① 启用前请在 LSPosed 勾选「微信」作用域，并关闭旧 BioPay 的微信作用域以防撞车；"
                + "② 请保持 FaceBiometricFix（系统框架作用域）启用以放行本机 2D 人脸；"
                + "③ 密码采用 AES-256-GCM 密文信封存入 LSPosed 隔离配置，本应用无联网权限，可随时一键清除。");
        notice.setTextColor(0xFF92400E);
        notice.setTextSize(11.5f);
        notice.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable noticeBg = new GradientDrawable();
        noticeBg.setColor(WARN_SOFT);
        noticeBg.setCornerRadius(dp(10));
        notice.setBackground(noticeBg);
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noticeLp.topMargin = dp(10);
        card.addView(notice, noticeLp);

        wechatFacePaySwitch.setOnCheckedChangeListener((b, checked) -> {
            if (bindingUi) return;
            if (checked && !currentConfig.hasWeChatPassword()) {
                // 未录密时自动弹出密码录入框
                bindingUi = true;
                wechatFacePaySwitch.setChecked(false);
                bindingUi = false;
                showSetPinDialog();
                return;
            }
            updateConfig(currentConfig.withWechatFacePayEnabled(checked));
        });

        return card;
    }

    private View buildPreviewCard() {
        LinearLayout card = makeCard();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = makeSectionTitle("本地动效实时预览");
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
        card.addView(makeSectionTitle("SystemUI 动效与弹窗静默配置"));

        // 1. 总开关
        enabledSwitch = new Switch(this);
        card.addView(makeSwitchRow("启用人脸支付动画",
                "仅在 SystemUI 渲染动效，锁屏态始终优先让路星流原版锁屏解锁", enabledSwitch));

        // 1.1 优先复用星流原生人脸动画
        card.addView(makeDivider());
        preferAstraSwitch = new Switch(this);
        card.addView(makeSwitchRow("优先使用星流原生动画（推荐）",
                "直驱星流当前 31 套原生人脸主题并必展 FACE_CARD 大卡片，不可用自动降级自绘",
                preferAstraSwitch));

        engineSummaryText = new TextView(this);
        engineSummaryText.setTextColor(ACCENT);
        engineSummaryText.setTextSize(12f);
        engineSummaryText.setPadding(0, dp(2), 0, dp(4));
        card.addView(engineSummaryText);

        // 1.2 静默隐身系统底部原生弹窗（v0.3.0 新增）
        card.addView(makeDivider());
        silentHideDialogSwitch = new Switch(this);
        card.addView(makeSwitchRow("隐身系统原生人脸弹窗（0 指纹光斑）",
                "隐藏 Siderealocean 微信面部支付底部系统弹窗并封堵屏下指纹绿光，失败自动退回键盘；纯指纹永不受影响",
                silentHideDialogSwitch));

        // 1.3 高级：对所有支付含人脸弹窗均隐身（默认关）
        card.addView(makeDivider());
        silentHideAllSwitch = new Switch(this);
        card.addView(makeSwitchRow("对所有支付人脸弹窗均隐身（高级）",
                "开启后对第三方 BioPay / 银行 App 等所有命中支付策略的含人脸弹窗一并隐身与禁亮指纹",
                silentHideAllSwitch));

        // 1.4 监听支付宝/微信原生刷脸（触发源 B）
        card.addView(makeDivider());
        nativeCameraFaceSwitch = new Switch(this);
        card.addView(makeSwitchRow("监听支付宝/微信原生刷脸（零侵入）",
                "监听前摄 + FaceXActivity / Toyger / WalletFaceIdAuthUI 等白名单，离顶即收起",
                nativeCameraFaceSwitch));

        // 2. 触发模式分段开关
        card.addView(makeDivider());
        card.addView(makeOptionLabel("触发模式",
                "支付优先：命中主流支付/银行包名或 BioPay/支付/付款/交易/免密 关键词；始终排除锁屏"));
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

        // 3. 位置模式分段开关
        card.addView(makeDivider());
        card.addView(makeOptionLabel("自绘降级展开位置",
                "摄像头下方：避让星流宽歌词胶囊零露边；居中包孔：包裹前摄挖孔"));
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

        // 4. 非静默纯人脸隐藏原生图标开关
        card.addView(makeDivider());
        hidePureFaceSwitch = new Switch(this);
        card.addView(makeSwitchRow("非静默纯人脸弹窗隐藏原生图标",
                "仅纯人脸 [4] 弹窗将 id/biometric_icon 置 alpha=0f；指纹共存 [1,4] 永不隐藏",
                hidePureFaceSwitch));

        // 5. 包孔模式淡隐星流宽胶囊
        card.addView(makeDivider());
        fadeAstraSwitch = new Switch(this);
        card.addView(makeSwitchRow("包孔模式自动淡隐星流宽胶囊",
                "仅自绘包孔模式下定位 AstraIsland 临时 alpha=0f，退场/超时 100% 恢复 1f",
                fadeAstraSwitch));

        // 6. 隐藏桌面启动图标（支持从 LSPosed 模块列表点开设置页）
        card.addView(makeDivider());
        hideLauncherIconSwitch = new Switch(this);
        card.addView(makeSwitchRow("隐藏桌面图标",
                "隐藏后仍可在 LSPosed 管理器模块列表中点击「Siderealocean」打开本设置页",
                hideLauncherIconSwitch));

        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withEnabled(checked));
        });
        preferAstraSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withPreferAstraFlowNative(checked));
        });
        silentHideDialogSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withSilentHideSystemDialog(checked));
        });
        silentHideAllSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withSilentHideAllFacePayDialog(checked));
        });
        nativeCameraFaceSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withNativeCameraFaceEnabled(checked));
        });
        hidePureFaceSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withHideNativeIconPureFace(checked));
        });
        fadeAstraSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) updateConfig(currentConfig.withFadeAstraIslandOnWrap(checked));
        });
        hideLauncherIconSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!bindingUi) setLauncherIconHidden(checked);
        });

        return card;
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

    // ───────────────────── 6 位支付密码掩码录入与一键清除 ─────────────────────

    private void showSetPinDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(6));

        TextView tip = new TextView(this);
        tip.setText("请输入微信 6 位数字支付密码（本地 AES-256-GCM 加密保存，不联网）：");
        tip.setTextColor(TEXT_SECONDARY);
        tip.setTextSize(13f);
        box.addView(tip);

        EditText input1 = makePinEditText("6 位数字支付密码");
        EditText input2 = makePinEditText("再次确认 6 位支付密码");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = dp(10);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        box.addView(input1, lp1);
        box.addView(input2, lp2);

        TextView errText = new TextView(this);
        errText.setTextColor(DANGER);
        errText.setTextSize(12f);
        errText.setPadding(0, dp(6), 0, 0);
        errText.setVisibility(View.GONE);
        box.addView(errText);

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(currentConfig.hasWeChatPassword() ? "修改微信支付密码" : "录入微信支付密码")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("加密保存", null)
                .create();

        dlg.setOnShowListener(d -> {
            View pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            pos.setOnClickListener(v -> {
                char[] p1 = extractChars(input1);
                char[] p2 = extractChars(input2);
                try {
                    if (!PasswordVault.isValidSixDigitPin(p1)) {
                        errText.setText("请输入恰好 6 位纯数字密码");
                        errText.setVisibility(View.VISIBLE);
                        return;
                    }
                    if (!Arrays.equals(p1, p2)) {
                        errText.setText("两次输入的密码不一致，请重新核对");
                        errText.setVisibility(View.VISIBLE);
                        return;
                    }
                    String envelope = PasswordVault.encrypt(p1);
                    input1.setText("");
                    input2.setText("");
                    updateConfig(currentConfig
                            .withWechatPwdEnvelope(envelope)
                            .withWechatFacePayEnabled(true));
                    dlg.dismiss();
                } catch (Throwable t) {
                    errText.setText("加密失败：" + t.getMessage());
                    errText.setVisibility(View.VISIBLE);
                } finally {
                    PasswordVault.wipe(p1);
                    PasswordVault.wipe(p2);
                }
            });
        });
        dlg.show();
    }

    private void confirmClearPassword() {
        if (!currentConfig.hasWeChatPassword()) return;
        new AlertDialog.Builder(this)
                .setTitle("清除已加密的支付密码？")
                .setMessage("清除后将同时关闭微信纯面部支付，所有配置中的密文信封将被立即清空。")
                .setNegativeButton("取消", null)
                .setPositiveButton("立即清除", (d, w) -> updateConfig(
                        currentConfig.withWechatPwdEnvelope("").withWechatFacePayEnabled(false)))
                .show();
    }

    private EditText makePinEditText(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setTransformationMethod(PasswordTransformationMethod.getInstance());
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PasswordVault.PIN_LENGTH)});
        et.setTextSize(16f);
        return et;
    }

    private static char[] extractChars(EditText et) {
        int len = et.length();
        char[] out = new char[len];
        if (len > 0 && et.getText() != null) {
            et.getText().getChars(0, len, out, 0);
        }
        return out;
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
        boolean wxInScope = connected && XposedServiceHolder.isWeChatInScope();

        if (connected && sysUiInScope) {
            setBadge(statusBadge, "已激活", OK, OK_SOFT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + "\nSystemUI 作用域：已授权  |  微信作用域：" + (wxInScope ? "已授权" : "未勾选"));
            syncDetail.setText("配置同步：libxposed API 102 RemotePreferences 实时生效（免 Root）");
            requestScopeBtn.setVisibility(View.GONE);
            requestWxScopeBtn.setVisibility(wxInScope ? View.GONE : View.VISIBLE);
        } else if (connected) {
            setBadge(statusBadge, "待授权作用域", WARN, WARN_SOFT);
            statusDetail.setText("框架：" + XposedServiceHolder.getFrameworkSummary()
                    + "\n尚未勾选 com.android.systemui 作用域");
            syncDetail.setText("请点击下方按钮或在 LSPosed 管理器中勾选「系统界面」（及可选「微信」）");
            requestScopeBtn.setVisibility(View.VISIBLE);
            requestWxScopeBtn.setVisibility(View.GONE);
        } else {
            setBadge(statusBadge, "未激活（本地回退）", WARN, WARN_SOFT);
            statusDetail.setText("未收到 LSPosed 服务连接；可在下方预置配置并预览本地动效");
            syncDetail.setText("配置同步：当前保存至本地 SharedPreferences，模块激活后自动推送");
            requestScopeBtn.setVisibility(View.GONE);
            requestWxScopeBtn.setVisibility(View.GONE);
        }
    }

    private void bindConfigToUi() {
        bindingUi = true;
        try {
            enabledSwitch.setChecked(currentConfig.enabled);
            preferAstraSwitch.setChecked(currentConfig.preferAstraFlowNative);
            silentHideDialogSwitch.setChecked(currentConfig.silentHideSystemDialog);
            silentHideAllSwitch.setChecked(currentConfig.silentHideAllFacePayDialog);
            nativeCameraFaceSwitch.setChecked(currentConfig.nativeCameraFaceEnabled);
            hidePureFaceSwitch.setChecked(currentConfig.hideNativeIconPureFace);
            fadeAstraSwitch.setChecked(currentConfig.fadeAstraIslandOnWrap);
            hideLauncherIconSwitch.setChecked(isLauncherIconHidden());

            boolean hasPwd = currentConfig.hasWeChatPassword();
            wechatFacePaySwitch.setChecked(currentConfig.wechatFacePayEnabled && hasPwd);
            if (hasPwd) {
                setBadge(wechatPwdBadge, "已安全加密", OK, OK_SOFT);
                wechatPwdHint.setText("密码状态：已以 AES-256-GCM 随机盐信封加密存储（仅 6 位掩码，不落明文）");
                setPwdBtn.setText("修改支付密码");
                clearPwdBtn.setEnabled(true);
                clearPwdBtn.setAlpha(1f);
            } else {
                setBadge(wechatPwdBadge, "未设置密码", WARN, WARN_SOFT);
                wechatPwdHint.setText("密码状态：未录入。微信进程在未启用或无密码时严格保持 0 Hook 零侵入。");
                setPwdBtn.setText("录入 6 位支付密码");
                clearPwdBtn.setEnabled(false);
                clearPwdBtn.setAlpha(0.45f);
            }

            engineSummaryText.setText(currentConfig.preferAstraFlowNative
                    ? "当前渲染策略：星流原生 FACE_CARD 大卡片优先 → 异常自动降级自绘"
                    : "当前渲染策略：独立自绘 60/120fps Face ID 顶岛卡片");

            boolean isPay = currentConfig.triggerMode == FacePayConfig.TriggerMode.PAYMENT_FIRST;
            styleSegment(triggerPayBtn, isPay);
            styleSegment(triggerAllBtn, !isPay);

            boolean isBelow = currentConfig.positionMode == FacePayConfig.PositionMode.BELOW_CUTOUT;
            styleSegment(posBelowBtn, isBelow);
            styleSegment(posWrapBtn, !isBelow);
            fadeAstraSwitch.setEnabled(!isBelow);
        } finally {
            bindingUi = false;
        }
    }

    private void updateConfig(FacePayConfig next) {
        currentConfig = next;
        bindConfigToUi();
        ConfigStore.SaveResult res = ConfigStore.saveForApp(this, next);
        if (res.remoteSynced) {
            syncDetail.setText("配置已实时同步至 LSPosed RemotePreferences（重启微信生效微信 Hook）");
        } else {
            syncDetail.setText("配置已保存到本地（LSPosed 未连接，激活后自动同步）");
        }
    }

    private void triggerRequestScope(List<String> packages) {
        try {
            XposedServiceHolder.requestPackagesScope(packages, new IXposedScopeCallback.Stub() {
                @Override
                public void onScopeRequestApproved(List<String> approved) {
                    ui.post(() -> {
                        refreshStatus();
                        syncDetail.setText("已授权作用域：" + approved + "，重启对应进程后生效");
                    });
                }

                @Override
                public void onScopeRequestFailed(String message) {
                    ui.post(() -> syncDetail.setText("作用域请求失败：" + message));
                }
            });
        } catch (Throwable t) {
            syncDetail.setText("申请作用域异常：" + t.getMessage());
        }
    }

    // ───────────────────── 交互式 3 场景本地动效演示 ─────────────────────

    private void playDemoSuccess() {
        cancelDemoSequence();
        demoStateLabel.setText("DETECTING · 扫描中");
        previewOverlay.showDetecting();

        scheduleDemo(900L, () -> {
            demoStateLabel.setText("HELP · 轻提示");
            previewOverlay.showHelp("正在识别面容");
        });
        scheduleDemo(1700L, () -> {
            demoStateLabel.setText("SUCCESS · 绿色对勾 1.09s");
            previewOverlay.playSuccess();
        });
        scheduleDemo(3050L, () -> {
            demoStateLabel.setText("完成 · 静态待机");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFailRetrySuccess() {
        cancelDemoSequence();
        demoStateLabel.setText("DETECTING · 扫描中");
        previewOverlay.showDetecting();

        scheduleDemo(1000L, () -> {
            demoStateLabel.setText("FAIL_RETRYABLE · 5半周期阻尼抖动");
            previewOverlay.playFailRetryable();
        });
        scheduleDemo(2100L, () -> {
            demoStateLabel.setText("RETRY → DETECTING · 重试扫脸");
            previewOverlay.resumeDetecting();
        });
        scheduleDemo(3200L, () -> {
            demoStateLabel.setText("SUCCESS · 验证通过");
            previewOverlay.playSuccess();
        });
        scheduleDemo(4550L, () -> {
            demoStateLabel.setText("完成 · 静态待机");
            previewOverlay.showStaticIdleForPreview();
        });
    }

    private void playDemoFingerprintDismiss() {
        cancelDemoSequence();
        demoStateLabel.setText("DETECTING · 共存弹窗 [1,4] 扫脸中");
        previewOverlay.showDetecting();

        scheduleDemo(1100L, () -> {
            demoStateLabel.setText("DISMISS_SILENT · 指纹通过静默收起");
            previewOverlay.dismissSmooth();
        });
        scheduleDemo(1950L, () -> {
            demoStateLabel.setText("完成 · 静态待机");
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

    // ───────────────────── UI 组件工厂 ─────────────────────

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG_CARD);
        bg.setCornerRadius(dp(18));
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

    private void setBadge(TextView target, String text, int fg, int bgColor) {
        target.setText(text);
        target.setTextColor(fg);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(99));
        target.setBackground(gd);
    }

    private TextView makeActionPill(String label, int bgColor, int fgColor) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(fgColor);
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(12));
        btn.setBackground(gd);
        return btn;
    }

    private LinearLayout makeSwitchRow(String title, String subtitle, Switch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(6));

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
        s.setPadding(0, dp(2), dp(12), 0);
        texts.addView(s);

        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        return row;
    }

    private View makeOptionLabel(String title, String desc) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(8));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextColor(TEXT_MUTED);
        d.setTextSize(12f);
        d.setPadding(0, dp(2), 0, 0);
        box.addView(d);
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
        tv.setTextSize(13f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(9), dp(8), dp(9));
        return tv;
    }

    private void styleSegment(TextView tv, boolean selected) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(9));
        if (selected) {
            gd.setColor(ACCENT_SOFT);
            gd.setStroke(dp(1), ACCENT);
            tv.setTextColor(ACCENT);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            gd.setColor(Color.TRANSPARENT);
            tv.setTextColor(TEXT_SECONDARY);
            tv.setTypeface(Typeface.DEFAULT);
        }
        tv.setBackground(gd);
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(0xFFF1F5F9);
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
