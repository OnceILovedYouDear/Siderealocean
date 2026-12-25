package com.facepayisland.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import com.facepayisland.core.AuthConstants;

/**
 * 60/120fps 硬件加速原生 Canvas Face ID 支付动效卡片。
 *
 * 视觉与时间轴严格对齐星流 FACE_CARD 字节码实证基线（#9）：
 * - 卡片本体：120×96dp、26dp 圆角、纯黑底 #000000（四周预留透明抖动与弹性过冲安全边距）
 * - 弹性展开 / 收缩：OvershootInterpolator 映射 springBounce=55，contentFadeMs=120ms
 * - 扫描态：青蓝旋转光环 + 极简 Face ID 矢量四角框 + 呼吸人脸线条 + 微粒子点阵 + Help 轻提示
 * - 成功态：#30D158 绿色对勾 PathMeasure 逐段描边 670ms + 停留 240ms + 收缩 180ms（总计 1.09s）
 * - 失败态：#F18F9E 珊瑚粉 + 5 半周期阻尼正弦抖动 sin(t*5π)*10dp*(1-t)，时长 480ms
 * - 零 onDraw 内存分配，保证 120Hz 刷新率下丝滑无 GC 抖动。
 */
public final class FacePayOverlayView extends View {

    public static final float HORIZONTAL_PAD_DP = 14f;
    public static final float VERTICAL_PAD_DP = 8f;

    public interface Callback {
        void onSuccessAnimationFinished();
        void onDismissAnimationFinished();
    }

    private enum VisualMode {
        HIDDEN,
        DETECTING,
        SUCCESS,
        FAIL_RETRYABLE,
        SHAKE_DISMISSING,
        DISMISSING
    }

    private final float density;
    private final float cardWidthPx;
    private final float cardHeightPx;
    private final float cardCornerPx;
    private final float padXPx;
    private final float padYPx;
    private final float shakeAmplitudePx;

    // 预分配绘制工具（零 onDraw 分配）
    private final Paint cardBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint helpPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF ringRect = new RectF();
    private final Path tempPath = new Path();
    private final Path checkFullPath = new Path();
    private final Path checkSegmentPath = new Path();
    private final PathMeasure checkMeasure = new PathMeasure();
    private final Matrix sweepMatrix = new Matrix();
    private SweepGradient sweepGradient;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Callback callback;
    private boolean previewMode = false;

    private VisualMode mode = VisualMode.HIDDEN;
    private float expandScale = 0f;
    private float cardAlpha = 0f;
    private float contentAlpha = 0f;
    private float scanAngleDeg = 0f;
    private float pulsePhase = 0f;
    private float resultProgress = 0f;
    private float shakeOffsetPx = 0f;
    private float colorMix = 0f; // 0=detect, 1=resultColor
    private int activeAccentColor = AuthConstants.COLOR_DETECT_CYAN;

    private String helpText = null;
    private float helpAlpha = 0f;
    private final Runnable clearHelpTask = () -> {
        helpText = null;
        helpAlpha = 0f;
        invalidate();
    };

    private ValueAnimator expandAnimator;
    private ValueAnimator scanLoopAnimator;
    private ValueAnimator resultAnimator;
    private ValueAnimator shakeAnimator;
    private ValueAnimator dismissAnimator;
    private Runnable pendingHoldRunnable;

    public FacePayOverlayView(Context context) {
        this(context, AuthConstants.CARD_CORNER_DP);
    }

    public FacePayOverlayView(Context context, float cornerDp) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        this.cardWidthPx = AuthConstants.CARD_WIDTH_DP * density;
        this.cardHeightPx = AuthConstants.CARD_HEIGHT_DP * density;
        this.cardCornerPx = Math.max(16f, cornerDp) * density;
        this.padXPx = HORIZONTAL_PAD_DP * density;
        this.padYPx = VERTICAL_PAD_DP * density;
        this.shakeAmplitudePx = AuthConstants.SHAKE_AMPLITUDE_DP * density;

        setLayerType(LAYER_TYPE_HARDWARE, null);
        setWillNotDraw(false);
        initPaints();
    }

    private void initPaints() {
        cardBgPaint.setStyle(Paint.Style.FILL);
        cardBgPaint.setColor(AuthConstants.COLOR_CARD_BG);

        cardBorderPaint.setStyle(Paint.Style.STROKE);
        cardBorderPaint.setStrokeWidth(1.0f * density);
        cardBorderPaint.setColor(0x28FFFFFF);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2.6f * density);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(5.5f * density);
        glowPaint.setColor(0x3038BDF8);

        bracketPaint.setStyle(Paint.Style.STROKE);
        bracketPaint.setStrokeWidth(2.6f * density);
        bracketPaint.setStrokeCap(Paint.Cap.ROUND);
        bracketPaint.setStrokeJoin(Paint.Join.ROUND);
        bracketPaint.setColor(AuthConstants.COLOR_DETECT_CYAN);

        facePaint.setStyle(Paint.Style.STROKE);
        facePaint.setStrokeWidth(2.3f * density);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        facePaint.setStrokeJoin(Paint.Join.ROUND);
        facePaint.setColor(AuthConstants.COLOR_DETECT_WHITE);

        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeWidth(3.2f * density);
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
        checkPaint.setColor(AuthConstants.COLOR_SUCCESS_GREEN);

        particlePaint.setStyle(Paint.Style.FILL);
        particlePaint.setColor(AuthConstants.COLOR_DETECT_CYAN);

        helpPaint.setColor(0xDDF1F5F9);
        helpPaint.setTextSize(9.5f * density);
        helpPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void setPreviewMode(boolean previewMode) {
        this.previewMode = previewMode;
    }

    public int getRecommendedWidthPx() {
        return Math.round(cardWidthPx + padXPx * 2f);
    }

    public int getRecommendedHeightPx() {
        return Math.round(cardHeightPx + padYPx * 2f);
    }

    public int getHorizontalPadPx() {
        return Math.round(padXPx);
    }

    public int getVerticalPadPx() {
        return Math.round(padYPx);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredW = getRecommendedWidthPx();
        int desiredH = getRecommendedHeightPx();
        int w = resolveSize(desiredW, widthMeasureSpec);
        int h = resolveSize(desiredH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    /** 进入扫描态：弹性展开（含 springBounce=55 过冲）+ 120ms 内容淡入 + 青蓝光环旋转。 */
    public void showDetecting() {
        cancelAllAnimators();
        mode = VisualMode.DETECTING;
        activeAccentColor = AuthConstants.COLOR_DETECT_CYAN;
        resultProgress = 0f;
        shakeOffsetPx = 0f;
        colorMix = 0f;
        helpText = null;
        helpAlpha = 0f;

        // springBounce = 55 → 映射到适中弹性张力 (~1.35f)
        final float tension = Math.min(1.6f, Math.max(0.8f, AuthConstants.SPRING_BOUNCE / 42f));
        expandAnimator = ValueAnimator.ofFloat(0f, 1f);
        expandAnimator.setDuration(260L);
        expandAnimator.setInterpolator(new OvershootInterpolator(tension));
        expandAnimator.addUpdateListener(anim -> {
            float v = (Float) anim.getAnimatedValue();
            float frac = anim.getAnimatedFraction();
            expandScale = 0.42f + 0.58f * v;
            cardAlpha = Math.min(1f, frac * 2.2f);
            // contentFadeMs = 120ms
            float fadeFrac = Math.min(1f, (frac * 260f) / AuthConstants.CONTENT_FADE_MS);
            contentAlpha = Math.max(0f, fadeFrac);
            invalidate();
        });
        expandAnimator.start();

        startScanLoop();
    }

    /** 从失败等待态恢复扫描态（不重新入场缩放，无缝转回青蓝光环）。 */
    public void resumeDetecting() {
        cancelTransitionAnimators();
        mode = VisualMode.DETECTING;
        activeAccentColor = AuthConstants.COLOR_DETECT_CYAN;
        expandScale = 1f;
        cardAlpha = 1f;
        contentAlpha = 1f;
        shakeOffsetPx = 0f;
        resultProgress = 0f;
        colorMix = 0f;
        helpText = null;
        helpAlpha = 0f;
        startScanLoop();
        invalidate();
    }

    /** 展示轻微 Help 引导提示（例如“请正对屏幕”），1.4s 后自动淡隐。 */
    public void showHelp(String message) {
        if (mode != VisualMode.DETECTING || message == null || message.trim().isEmpty()) {
            return;
        }
        mainHandler.removeCallbacks(clearHelpTask);
        float maxW = cardWidthPx - 18f * density;
        CharSequence ellipsized = TextUtils.ellipsize(
                message.trim(), helpPaint, maxW, TextUtils.TruncateAt.END);
        helpText = ellipsized.toString();
        helpAlpha = 1f;
        invalidate();
        mainHandler.postDelayed(clearHelpTask, 1400L);
    }

    /**
     * 播放绿色对勾成功动画：670ms 逐段描边 + 240ms 停留 + 180ms 收缩（共 1.09s）。
     */
    public void playSuccess() {
        cancelAllAnimators();
        mode = VisualMode.SUCCESS;
        activeAccentColor = AuthConstants.COLOR_SUCCESS_GREEN;
        expandScale = 1f;
        cardAlpha = 1f;
        contentAlpha = 1f;
        shakeOffsetPx = 0f;
        helpText = null;
        helpAlpha = 0f;

        resultAnimator = ValueAnimator.ofFloat(0f, 1f);
        resultAnimator.setDuration(AuthConstants.RESULT_DURATION_MS);
        resultAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        resultAnimator.addUpdateListener(anim -> {
            resultProgress = (Float) anim.getAnimatedValue();
            colorMix = Math.min(1f, resultProgress * 2.5f);
            // 微弹性脉冲：描边完成后轻轻呼吸回弹
            float bump = (float) Math.sin(resultProgress * Math.PI) * 0.045f;
            expandScale = 1f + bump;
            invalidate();
        });
        resultAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) return;
                expandScale = 1f;
                resultProgress = 1f;
                colorMix = 1f;
                invalidate();
                // 停留 240ms 后执行 180ms 收缩收尾
                pendingHoldRunnable = () -> startShrinkOut(true);
                mainHandler.postDelayed(pendingHoldRunnable, AuthConstants.RESULT_HOLD_MS);
            }
        });
        resultAnimator.start();
    }

    /**
     * 播放可重试失败抖动：480ms / 10dp 5 半周期阻尼正弦波，播完后停留失败等待态。
     */
    public void playFailRetryable() {
        startShakeInternal(false);
    }

    /**
     * Lockout 失败抖动后自动退场（480ms 抖动 + 180ms 收缩）。
     */
    public void playShakeThenDismiss() {
        startShakeInternal(true);
    }

    /** 180ms 平滑静默收缩退场（共存指纹通过 / 取消 / 硬错误 / 超时）。 */
    public void dismissSmooth() {
        cancelAllAnimators();
        if (mode == VisualMode.HIDDEN && cardAlpha <= 0.01f) {
            notifyDismissFinished();
            return;
        }
        mode = VisualMode.DISMISSING;
        startShrinkOut(false);
    }

    /** 仅绘制一帧静态待机 Face ID 预览卡片（不启动循环动画，待机 GPU 消耗降至 0%）。 */
    public void showStaticIdleForPreview() {
        cancelAllAnimators();
        mode = VisualMode.DETECTING;
        activeAccentColor = AuthConstants.COLOR_DETECT_CYAN;
        expandScale = 1f;
        cardAlpha = 1f;
        contentAlpha = 1f;
        scanAngleDeg = 42f;
        pulsePhase = 0f;
        shakeOffsetPx = 0f;
        resultProgress = 0f;
        colorMix = 0f;
        helpText = null;
        helpAlpha = 0f;
        invalidate();
    }

    /** 清理全部动画并复位为动态扫描待机（按需手动启动时使用）。 */
    public void resetIdleForPreview() {
        cancelAllAnimators();
        mode = VisualMode.DETECTING;
        activeAccentColor = AuthConstants.COLOR_DETECT_CYAN;
        expandScale = 1f;
        cardAlpha = 1f;
        contentAlpha = 1f;
        shakeOffsetPx = 0f;
        resultProgress = 0f;
        colorMix = 0f;
        helpText = null;
        helpAlpha = 0f;
        startScanLoop();
        invalidate();
    }

    public void destroy() {
        cancelAllAnimators();
        callback = null;
        mode = VisualMode.HIDDEN;
        cardAlpha = 0f;
        expandScale = 0f;
    }

    private void startScanLoop() {
        if (scanLoopAnimator != null) {
            scanLoopAnimator.cancel();
        }
        scanLoopAnimator = ValueAnimator.ofFloat(0f, 360f);
        scanLoopAnimator.setDuration(1400L);
        scanLoopAnimator.setRepeatCount(ValueAnimator.INFINITE);
        scanLoopAnimator.setInterpolator(new LinearInterpolator());
        scanLoopAnimator.addUpdateListener(anim -> {
            scanAngleDeg = (Float) anim.getAnimatedValue();
            pulsePhase = (scanAngleDeg / 360f) * (float) (Math.PI * 2.0);
            invalidate();
        });
        scanLoopAnimator.start();
    }

    private void startShakeInternal(boolean dismissAfterShake) {
        cancelAllAnimators();
        mode = dismissAfterShake ? VisualMode.SHAKE_DISMISSING : VisualMode.FAIL_RETRYABLE;
        activeAccentColor = AuthConstants.COLOR_FAIL_PINK;
        expandScale = 1f;
        cardAlpha = 1f;
        contentAlpha = 1f;
        resultProgress = 1f;
        colorMix = 1f;
        helpText = null;
        helpAlpha = 0f;

        shakeAnimator = ValueAnimator.ofFloat(0f, 1f);
        shakeAnimator.setDuration(AuthConstants.SHAKE_DURATION_MS);
        shakeAnimator.setInterpolator(new LinearInterpolator());
        shakeAnimator.addUpdateListener(anim -> {
            float t = (Float) anim.getAnimatedValue();
            shakeOffsetPx = AuthConstants.computeShakeOffset(t, shakeAmplitudePx);
            invalidate();
        });
        shakeAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                shakeOffsetPx = 0f;
                invalidate();
                if (!cancelled && dismissAfterShake) {
                    startShrinkOut(false);
                }
            }
        });
        shakeAnimator.start();
    }

    private void startShrinkOut(boolean isSuccessOutro) {
        final float startScale = expandScale <= 0.1f ? 1f : expandScale;
        final float startAlpha = cardAlpha <= 0.05f ? 1f : cardAlpha;

        dismissAnimator = ValueAnimator.ofFloat(0f, 1f);
        dismissAnimator.setDuration(AuthConstants.DISMISS_CONTENT_MS);
        dismissAnimator.setInterpolator(new DecelerateInterpolator(1.5f));
        dismissAnimator.addUpdateListener(anim -> {
            float t = (Float) anim.getAnimatedValue();
            expandScale = startScale * (1f - 0.55f * t);
            cardAlpha = startAlpha * (1f - t);
            contentAlpha = Math.max(0f, 1f - t * 1.5f);
            invalidate();
        });
        dismissAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) return;
                if (!previewMode) {
                    mode = VisualMode.HIDDEN;
                }
                cardAlpha = 0f;
                contentAlpha = 0f;
                expandScale = 0.45f;
                invalidate();
                if (isSuccessOutro) {
                    notifySuccessFinished();
                } else {
                    notifyDismissFinished();
                }
            }
        });
        dismissAnimator.start();
    }

    private void notifySuccessFinished() {
        Callback cb = callback;
        if (cb != null) {
            cb.onSuccessAnimationFinished();
        }
    }

    private void notifyDismissFinished() {
        Callback cb = callback;
        if (cb != null) {
            cb.onDismissAnimationFinished();
        }
    }

    private void cancelTransitionAnimators() {
        if (pendingHoldRunnable != null) {
            mainHandler.removeCallbacks(pendingHoldRunnable);
            pendingHoldRunnable = null;
        }
        mainHandler.removeCallbacks(clearHelpTask);
        if (resultAnimator != null) {
            resultAnimator.cancel();
            resultAnimator = null;
        }
        if (shakeAnimator != null) {
            shakeAnimator.cancel();
            shakeAnimator = null;
        }
        if (dismissAnimator != null) {
            dismissAnimator.cancel();
            dismissAnimator = null;
        }
    }

    private void cancelAllAnimators() {
        cancelTransitionAnimators();
        if (expandAnimator != null) {
            expandAnimator.cancel();
            expandAnimator = null;
        }
        if (scanLoopAnimator != null) {
            scanLoopAnimator.cancel();
            scanLoopAnimator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAllAnimators();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (cardAlpha <= 0.005f || mode == VisualMode.HIDDEN) {
            return;
        }

        float cx = getWidth() * 0.5f + shakeOffsetPx;
        float cy = getHeight() * 0.5f;

        canvas.save();
        canvas.scale(expandScale, expandScale, cx, cy);

        // 1. 纯黑圆角卡片主体（120×96dp，26dp 圆角）
        float left = cx - cardWidthPx * 0.5f;
        float top = cy - cardHeightPx * 0.5f;
        float right = cx + cardWidthPx * 0.5f;
        float bottom = cy + cardHeightPx * 0.5f;
        cardRect.set(left, top, right, bottom);

        int bgAlpha = clamp255(Math.round(cardAlpha * 255f));
        cardBgPaint.setAlpha(bgAlpha);
        canvas.drawRoundRect(cardRect, cardCornerPx, cardCornerPx, cardBgPaint);

        // 精细高光描边（随状态微调色调）
        int borderColor = blendColor(0x2AFFFFFF, withAlpha(activeAccentColor, 0x55), colorMix);
        cardBorderPaint.setColor(withAlpha(borderColor, Math.round(Color.alpha(borderColor) * cardAlpha)));
        canvas.drawRoundRect(cardRect, cardCornerPx, cardCornerPx, cardBorderPaint);

        if (contentAlpha > 0.01f) {
            float iconSize = cardHeightPx * AuthConstants.ICON_SCALE; // 0.46f 基线
            float iconCy = (helpText != null && helpAlpha > 0.05f)
                    ? cy - 6.5f * density
                    : cy;
            float radius = iconSize * 0.52f;

            if (mode == VisualMode.DETECTING) {
                drawDetectingGlyph(canvas, cx, iconCy, radius);
            } else if (mode == VisualMode.SUCCESS) {
                drawSuccessGlyph(canvas, cx, iconCy, radius);
            } else if (mode == VisualMode.FAIL_RETRYABLE || mode == VisualMode.SHAKE_DISMISSING) {
                drawFailGlyph(canvas, cx, iconCy, radius);
            } else {
                // DISMISSING 时沿用当前配色柔和收缩
                if (activeAccentColor == AuthConstants.COLOR_SUCCESS_GREEN) {
                    drawSuccessGlyph(canvas, cx, iconCy, radius);
                } else if (activeAccentColor == AuthConstants.COLOR_FAIL_PINK) {
                    drawFailGlyph(canvas, cx, iconCy, radius);
                } else {
                    drawDetectingGlyph(canvas, cx, iconCy, radius);
                }
            }

            // 轻提示文案
            if (helpText != null && helpAlpha > 0.01f) {
                helpPaint.setAlpha(clamp255(Math.round(220f * helpAlpha * contentAlpha)));
                canvas.drawText(helpText, cx, bottom - 9f * density, helpPaint);
            }
        }

        canvas.restore();
    }

    private void drawDetectingGlyph(Canvas canvas, float cx, float cy, float r) {
        int alpha = clamp255(Math.round(255f * contentAlpha));
        float breath = 1f + 0.04f * (float) Math.sin(pulsePhase);

        // 青蓝旋转渐变光环
        if (sweepGradient == null) {
            sweepGradient = new SweepGradient(0f, 0f,
                    new int[]{
                            0x1538BDF8,
                            AuthConstants.COLOR_DETECT_CYAN,
                            AuthConstants.COLOR_DETECT_WHITE,
                            AuthConstants.COLOR_DETECT_BLUE,
                            0x1538BDF8
                    },
                    new float[]{0f, 0.25f, 0.42f, 0.65f, 1f});
        }
        sweepMatrix.reset();
        sweepMatrix.setRotate(scanAngleDeg);
        sweepMatrix.postTranslate(cx, cy);
        sweepGradient.setLocalMatrix(sweepMatrix);

        float ringR = r * 1.18f * breath;
        ringRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);

        glowPaint.setColor(withAlpha(AuthConstants.COLOR_DETECT_CYAN, clamp255(Math.round(46f * contentAlpha))));
        canvas.drawOval(ringRect, glowPaint);

        ringPaint.setShader(sweepGradient);
        ringPaint.setAlpha(alpha);
        canvas.drawOval(ringRect, ringPaint);
        ringPaint.setShader(null);

        // 微粒子点阵（星流 particlesEnabled 基线）
        for (int i = 0; i < 6; i++) {
            double rad = Math.toRadians(scanAngleDeg * 0.7f + i * 60.0);
            float orbit = ringR + (4.0f + 1.8f * (float) Math.sin(pulsePhase + i)) * density;
            float px = cx + (float) Math.cos(rad) * orbit;
            float py = cy + (float) Math.sin(rad) * orbit;
            float pAlpha = (0.35f + 0.45f * (0.5f + 0.5f * (float) Math.sin(pulsePhase + i * 1.2f))) * contentAlpha;
            particlePaint.setColor(withAlpha(AuthConstants.COLOR_DETECT_CYAN, clamp255(Math.round(pAlpha * 255f))));
            canvas.drawCircle(px, py, 1.4f * density, particlePaint);
        }

        // 四角 Face ID 扫描框
        bracketPaint.setColor(withAlpha(AuthConstants.COLOR_DETECT_CYAN, alpha));
        drawFaceBrackets(canvas, cx, cy, r * 0.84f);

        // 微笑人脸极简矢量线条
        facePaint.setColor(withAlpha(AuthConstants.COLOR_DETECT_WHITE, alpha));
        drawFaceFeatures(canvas, cx, cy, r * 0.84f, false);
    }

    private void drawSuccessGlyph(Canvas canvas, float cx, float cy, float r) {
        int alpha = clamp255(Math.round(255f * contentAlpha));
        float ringR = r * 1.08f;

        // 绿色柔光外圈 + 实心描边环
        glowPaint.setColor(withAlpha(AuthConstants.COLOR_SUCCESS_GREEN,
                clamp255(Math.round(62f * contentAlpha * colorMix))));
        canvas.drawCircle(cx, cy, ringR, glowPaint);

        ringPaint.setShader(null);
        ringPaint.setColor(withAlpha(AuthConstants.COLOR_SUCCESS_GREEN, alpha));
        canvas.drawCircle(cx, cy, ringR, ringPaint);

        // 绿色对勾逐段描边（PathMeasure）
        checkFullPath.reset();
        checkFullPath.moveTo(cx - r * 0.44f, cy + r * 0.03f);
        checkFullPath.lineTo(cx - r * 0.11f, cy + r * 0.36f);
        checkFullPath.lineTo(cx + r * 0.48f, cy - r * 0.31f);

        checkMeasure.setPath(checkFullPath, false);
        float totalLen = checkMeasure.getLength();
        checkSegmentPath.reset();
        float drawLen = totalLen * Math.max(0f, Math.min(1f, resultProgress));
        if (drawLen > 0.5f) {
            checkMeasure.getSegment(0f, drawLen, checkSegmentPath, true);
            checkPaint.setColor(withAlpha(AuthConstants.COLOR_SUCCESS_GREEN, alpha));
            canvas.drawPath(checkSegmentPath, checkPaint);
        }
    }

    private void drawFailGlyph(Canvas canvas, float cx, float cy, float r) {
        int alpha = clamp255(Math.round(255f * contentAlpha));
        float ringR = r * 1.08f;

        glowPaint.setColor(withAlpha(AuthConstants.COLOR_FAIL_PINK, clamp255(Math.round(52f * contentAlpha))));
        canvas.drawCircle(cx, cy, ringR, glowPaint);

        bracketPaint.setColor(withAlpha(AuthConstants.COLOR_FAIL_PINK, alpha));
        drawFaceBrackets(canvas, cx, cy, r * 0.84f);

        facePaint.setColor(withAlpha(AuthConstants.COLOR_FAIL_PINK, alpha));
        drawFaceFeatures(canvas, cx, cy, r * 0.84f, true);
    }

    private void drawFaceBrackets(Canvas canvas, float cx, float cy, float half) {
        float arm = half * 0.42f;
        float corner = half * 0.28f;
        tempPath.reset();

        // 左上
        tempPath.moveTo(cx - half, cy - half + arm);
        tempPath.lineTo(cx - half, cy - half + corner);
        tempPath.quadTo(cx - half, cy - half, cx - half + corner, cy - half);
        tempPath.lineTo(cx - half + arm, cy - half);

        // 右上
        tempPath.moveTo(cx + half - arm, cy - half);
        tempPath.lineTo(cx + half - corner, cy - half);
        tempPath.quadTo(cx + half, cy - half, cx + half, cy - half + corner);
        tempPath.lineTo(cx + half, cy - half + arm);

        // 右下
        tempPath.moveTo(cx + half, cy + half - arm);
        tempPath.lineTo(cx + half, cy + half - corner);
        tempPath.quadTo(cx + half, cy + half, cx + half - corner, cy + half);
        tempPath.lineTo(cx + half - arm, cy + half);

        // 左下
        tempPath.moveTo(cx - half + arm, cy + half);
        tempPath.lineTo(cx - half + corner, cy + half);
        tempPath.quadTo(cx - half, cy + half, cx - half, cy + half - corner);
        tempPath.lineTo(cx - half, cy + half - arm);

        canvas.drawPath(tempPath, bracketPaint);
    }

    private void drawFaceFeatures(Canvas canvas, float cx, float cy, float half, boolean sad) {
        float eyeX = half * 0.36f;
        float eyeTop = cy - half * 0.30f;
        float eyeBot = cy - half * 0.06f;

        // 左右眼
        canvas.drawLine(cx - eyeX, eyeTop, cx - eyeX, eyeBot, facePaint);
        canvas.drawLine(cx + eyeX, eyeTop, cx + eyeX, eyeBot, facePaint);

        // 鼻梁折线
        tempPath.reset();
        tempPath.moveTo(cx, cy - half * 0.24f);
        tempPath.lineTo(cx, cy + half * 0.14f);
        tempPath.lineTo(cx - half * 0.12f, cy + half * 0.14f);
        canvas.drawPath(tempPath, facePaint);

        // 嘴部（识别态微笑弧线 / 失败态反转轻皱）
        tempPath.reset();
        float mouthW = half * 0.38f;
        float mouthY = cy + half * 0.36f;
        if (!sad) {
            tempPath.moveTo(cx - mouthW, mouthY);
            tempPath.quadTo(cx, mouthY + half * 0.26f, cx + mouthW, mouthY);
        } else {
            tempPath.moveTo(cx - mouthW * 0.85f, mouthY + half * 0.12f);
            tempPath.quadTo(cx, mouthY - half * 0.12f, cx + mouthW * 0.85f, mouthY + half * 0.12f);
        }
        canvas.drawPath(tempPath, facePaint);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (clamp255(alpha) << 24);
    }

    private static int blendColor(int c1, int c2, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        float inv = 1f - r;
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * r);
        int red = Math.round(Color.red(c1) * inv + Color.red(c2) * r);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * r);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * r);
        return Color.argb(clamp255(a), clamp255(red), clamp255(g), clamp255(b));
    }
}
