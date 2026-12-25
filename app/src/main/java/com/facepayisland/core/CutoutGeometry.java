package com.facepayisland.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 挖孔与卡片几何计算（纯 Java，零 Android 依赖）。
 *
 * 兼容两路几何来源：
 * 1. 解析星流 /data/data/com.astraflow.tool/shared_prefs/island_app.xml 中的
 *    feature_status_style（复用 IslandGeometry 同款字段）；
 * 2. 无星流或文件不可读时，基于系统 DisplayCutout 坐标（或屏宽居中）优雅回退。
 *
 * 卡片基线来自星流 Lax0 字节码实证：120×96dp、26dp 圆角、纯黑底 #000000。
 */
public final class CutoutGeometry {

    public static final int OBSERVED_BAND_PX = 164;
    public static final int OBSERVED_SCREEN_W = 1264;
    public static final int OBSERVED_SCREEN_H = 2780;

    private static final Pattern XML_STYLE_PATTERN = Pattern.compile(
            "<string\\s+name=\"feature_status_style\"[^>]*>(.*?)</string>",
            Pattern.DOTALL
    );

    public final int screenW;
    public final int screenH;
    public final float density;
    public final float cardCornerDp;
    public final float cutoutCenterXFrac;
    public final float cutoutTopFrac;
    public final float cutoutBottomFrac;
    public final boolean fromAstraPrefs;

    public static final class CardBounds {
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final int cornerRadiusPx;
        public final boolean landscape;

        public CardBounds(int x, int y, int width, int height, int cornerRadiusPx, boolean landscape) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.cornerRadiusPx = cornerRadiusPx;
            this.landscape = landscape;
        }

        @Override
        public String toString() {
            return "CardBounds{x=" + x + ", y=" + y + ", w=" + width
                    + ", h=" + height + ", r=" + cornerRadiusPx + ", land=" + landscape + "}";
        }
    }

    private CutoutGeometry(int screenW, int screenH, float density,
                           float cardCornerDp,
                           float cutoutCenterXFrac, float cutoutTopFrac, float cutoutBottomFrac,
                           boolean fromAstraPrefs) {
        this.screenW = Math.max(1, screenW);
        this.screenH = Math.max(1, screenH);
        this.density = density <= 0f ? 3f : density;
        this.cardCornerDp = cardCornerDp;
        this.cutoutCenterXFrac = clamp01(cutoutCenterXFrac);
        this.cutoutTopFrac = clamp01(cutoutTopFrac);
        this.cutoutBottomFrac = clamp01(cutoutBottomFrac);
        this.fromAstraPrefs = fromAstraPrefs;
    }

    /** 从星流 island_app.xml 完整文本提取并解析几何；解析失败回退到 DisplayCutout / 屏宽居中。 */
    public static CutoutGeometry fromAstraXmlOrFallback(String xmlContent,
                                                        int screenW, int screenH, float density,
                                                        int fallbackCutoutCenterX,
                                                        int fallbackCutoutTop,
                                                        int fallbackCutoutBottom) {
        String style = extractFeatureStatusStyle(xmlContent);
        if (style != null && !style.isEmpty()) {
            return parseStyle(style, screenW, screenH, density);
        }
        return fromDisplayCutout(screenW, screenH, density,
                fallbackCutoutCenterX, fallbackCutoutTop, fallbackCutoutBottom);
    }

    /** 从 island_app.xml 内容提取 feature_status_style 字符串值。 */
    public static String extractFeatureStatusStyle(String xmlContent) {
        if (xmlContent == null || xmlContent.isEmpty()) return null;
        Matcher m = XML_STYLE_PATTERN.matcher(xmlContent);
        if (!m.find()) return null;
        String raw = m.group(1);
        if (raw == null) return null;
        return raw.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .trim();
    }

    /** 解析星流 feature_status_style 串。 */
    public static CutoutGeometry parseStyle(String style, int screenW, int screenH, float density) {
        float cornerDp = AuthConstants.CARD_CORNER_DP;
        float cutX = 0.5f;
        float cutTop = 0.026618704f;
        float cutBottom = 0.058544304f;
        boolean parsedAny = false;

        if (style != null && !style.isEmpty()) {
            for (String kv : style.split(";")) {
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String k = kv.substring(0, eq).trim();
                String v = kv.substring(eq + 1).trim();
                try {
                    if ("camera".equals(k) || "automatic".equals(k)) {
                        // camera=0.5,0.0266,0.0585,0.0266,TOP
                        String[] p = v.split(",");
                        if (p.length >= 3) {
                            cutX = Float.parseFloat(p[0]);
                            cutTop = Float.parseFloat(p[1]);
                            cutBottom = Float.parseFloat(p[2]);
                            parsedAny = true;
                        } else if (p.length == 2) {
                            cutX = Float.parseFloat(p[0]);
                            cutTop = Float.parseFloat(p[1]);
                            cutBottom = Math.min(0.12f, cutTop + 0.032f);
                            parsedAny = true;
                        }
                    } else if ("radius".equals(k)) {
                        float r = Float.parseFloat(v);
                        if (r >= 16f && r <= 36f) {
                            // 卡片圆角保持接近 26dp 的星流 FACE_CARD 视觉比例
                            cornerDp = Math.max(AuthConstants.CARD_CORNER_DP, r);
                        }
                    }
                } catch (NumberFormatException ignored) {
                    // 单字段损坏忽略，保持安全默认
                }
            }
        }

        return new CutoutGeometry(screenW, screenH, density, cornerDp,
                cutX, cutTop, Math.max(cutTop, cutBottom), parsedAny);
    }

    /** 无星流时的优雅回退：使用系统 DisplayCutout 坐标（<=0 时默认居中与安全顶距）。 */
    public static CutoutGeometry fromDisplayCutout(int screenW, int screenH, float density,
                                                   int cutoutCenterXPx,
                                                   int cutoutTopPx,
                                                   int cutoutBottomPx) {
        int safeW = Math.max(1, screenW);
        int safeH = Math.max(1, screenH);
        float d = density <= 0f ? 3f : density;

        float cxFrac = cutoutCenterXPx > 0
                ? (float) cutoutCenterXPx / safeW
                : 0.5f;
        float topFrac = cutoutTopPx >= 0
                ? (float) cutoutTopPx / safeH
                : (12f * d) / safeH;
        int baseTop = Math.max(0, cutoutTopPx);
        float botFrac = cutoutBottomPx > baseTop
                ? (float) cutoutBottomPx / safeH
                : (36f * d) / safeH;

        return new CutoutGeometry(safeW, safeH, d, AuthConstants.CARD_CORNER_DP,
                cxFrac, topFrac, botFrac, false);
    }

    public int cutoutCenterPx() {
        return Math.round(screenW * cutoutCenterXFrac);
    }

    public int cutoutTopPx() {
        return Math.round(screenH * cutoutTopFrac);
    }

    public int cutoutBottomPx() {
        return Math.round(screenH * cutoutBottomFrac);
    }

    /** 估算星流状态带高度（1264x2780 → 164px，同比缩放并保底 52dp）。 */
    public int bandHeightPx() {
        float ratio = (float) OBSERVED_BAND_PX / OBSERVED_SCREEN_H;
        int byRatio = Math.round(Math.max(screenW, screenH) * ratio);
        int minPx = Math.round(density * 52f);
        return Math.max(minPx, byRatio);
    }

    /**
     * 计算支付人脸卡片最终位置与尺寸（单位 px）。
     *
     * - 竖屏 BELOW_CUTOUT（默认）：居中于挖孔下方（bandHeightPx + 10dp），彻底避免与宽歌词胶囊露边。
     * - 竖屏 WRAP_CUTOUT：居中包裹摄像头挖孔顶部。
     * - 横屏（screenW > screenH）：固定顶部居中，顶距 12dp，避免遮挡底部 AuthContainerView。
     */
    public CardBounds computeCardBounds(FacePayConfig.PositionMode positionMode) {
        int cardW = Math.round(AuthConstants.CARD_WIDTH_DP * density);
        int cardH = Math.round(AuthConstants.CARD_HEIGHT_DP * density);
        int cornerPx = Math.round(cardCornerDp * density);
        int marginPx = Math.round(8f * density);
        boolean landscape = screenW > screenH;

        int centerX;
        int topY;

        if (landscape) {
            centerX = screenW / 2;
            topY = Math.round(12f * density);
        } else {
            centerX = cutoutCenterPx();
            FacePayConfig.PositionMode mode = positionMode == null
                    ? FacePayConfig.PositionMode.BELOW_CUTOUT
                    : positionMode;
            if (mode == FacePayConfig.PositionMode.WRAP_CUTOUT) {
                topY = Math.max(Math.round(4f * density),
                        cutoutTopPx() - Math.round(6f * density));
            } else {
                int gapPx = Math.round(10f * density);
                int belowBand = bandHeightPx() + gapPx;
                int belowCutout = cutoutBottomPx() + gapPx;
                int minTop = Math.round(AuthConstants.CARD_TOP_DP * density);
                topY = Math.max(minTop, Math.max(belowBand, belowCutout));
            }
        }

        int x = centerX - cardW / 2;
        int maxX = Math.max(marginPx, screenW - cardW - marginPx);
        if (x < marginPx) x = marginPx;
        if (x > maxX) x = maxX;

        int maxY = Math.max(marginPx, screenH - cardH - marginPx);
        if (topY < marginPx) topY = marginPx;
        if (topY > maxY) topY = maxY;

        return new CardBounds(x, topY, cardW, cardH, cornerPx, landscape);
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0.5f;
        if (v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }
}
