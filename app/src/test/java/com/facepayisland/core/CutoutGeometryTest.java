package com.facepayisland.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * CutoutGeometry 与阻尼正弦曲线单测：
 * 覆盖星流 island_app.xml 解析、无星流 DisplayCutout 回退、竖屏包孔/下方模式、横屏防遮挡。
 */
public class CutoutGeometryTest {

    private static final String REAL_ASTRA_XML =
            "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
            + "<map>\n"
            + "    <string name=\"feature_status_style\">"
            + "v1;floor=0.71524614;thickness=0.8135826;text=13.0;radius=24.0;"
            + "icon=0.82500005;widthmax=0.8;cutout=1;speed=1.0;precisecutout=1;"
            + "camera=0.5,0.026618704,0.058544304,0.026618704,TOP;"
            + "legacy=0:1264x2780;rotation=0;role=SINGLE</string>\n"
            + "</map>\n";

    @Test
    public void parsesRealAstraXmlAndComputesPortraitBounds() {
        CutoutGeometry g = CutoutGeometry.fromAstraXmlOrFallback(
                REAL_ASTRA_XML, 1264, 2780, 3.0f, -1, -1, -1);

        assertTrue(g.fromAstraPrefs);
        assertEquals(632, g.cutoutCenterPx());
        assertEquals(74, g.cutoutTopPx());
        assertEquals(163, g.cutoutBottomPx());
        assertEquals(164, g.bandHeightPx());

        // 默认摄像头下方模式：卡片顶边应在 bandHeightPx + 10dp (= 164 + 30 = 194) 处居中
        CutoutGeometry.CardBounds below = g.computeCardBounds(FacePayConfig.PositionMode.BELOW_CUTOUT);
        assertFalse(below.landscape);
        assertEquals(360, below.width);  // 120dp * 3
        assertEquals(288, below.height); // 96dp * 3
        assertEquals(78, below.cornerRadiusPx); // 26dp * 3
        assertEquals(632 - 180, below.x);
        assertTrue("below cutout y should clear Astra band", below.y >= g.bandHeightPx() + 28);

        // 包孔模式：卡片顶边应明显高于摄像头下方模式，贴近挖孔顶部
        CutoutGeometry.CardBounds wrap = g.computeCardBounds(FacePayConfig.PositionMode.WRAP_CUTOUT);
        assertTrue("wrap cutout y should be above below-cutout y", wrap.y < below.y);
        assertEquals(632 - 180, wrap.x);
    }

    @Test
    public void fallsBackGracefullyWhenAstraXmlMissingOrCorrupted() {
        CutoutGeometry withCutout = CutoutGeometry.fromAstraXmlOrFallback(
                null, 1080, 2400, 3.0f, 540, 36, 108);
        assertFalse(withCutout.fromAstraPrefs);
        assertEquals(540, withCutout.cutoutCenterPx());
        assertEquals(36, withCutout.cutoutTopPx());
        assertEquals(108, withCutout.cutoutBottomPx());

        // Android 真实 DisplayCutout 矩形顶边通常为 0：必须保留 0 而非回退默认 12dp
        CutoutGeometry topZeroCutout = CutoutGeometry.fromAstraXmlOrFallback(
                null, 1080, 2400, 3.0f, 540, 0, 112);
        assertFalse(topZeroCutout.fromAstraPrefs);
        assertEquals(540, topZeroCutout.cutoutCenterPx());
        assertEquals(0, topZeroCutout.cutoutTopPx());
        assertEquals(112, topZeroCutout.cutoutBottomPx());

        CutoutGeometry corrupted = CutoutGeometry.fromAstraXmlOrFallback(
                "<map><string name=\"feature_status_style\">camera=bad,nan;radius=oops</string></map>",
                1080, 2400, 3.0f, -1, -1, -1);
        CutoutGeometry.CardBounds b = corrupted.computeCardBounds(FacePayConfig.PositionMode.BELOW_CUTOUT);
        assertNotNull(b);
        assertTrue(b.x >= 0 && b.x + b.width <= 1080);
        assertTrue(b.y >= 0 && b.y + b.height <= 2400);
    }

    @Test
    public void landscapeCentersNearTopToAvoidAuthContainerView() {
        CutoutGeometry g = CutoutGeometry.fromDisplayCutout(2780, 1264, 3.0f, 100, 50, 120);
        CutoutGeometry.CardBounds land = g.computeCardBounds(FacePayConfig.PositionMode.BELOW_CUTOUT);
        assertTrue(land.landscape);
        assertEquals(2780 / 2 - land.width / 2, land.x);
        assertEquals(36, land.y); // 12dp * 3
    }

    @Test
    public void dampedSineShakeCurveMatchesFiveHalfCycles() {
        float amp = 30f;
        assertEquals(0f, AuthConstants.computeShakeOffset(0f, amp), 0.001f);
        assertEquals(0f, AuthConstants.computeShakeOffset(1f, amp), 0.001f);
        // t=0.1 -> sin(0.5pi) = +1, offset = +30 * 0.9 = +27
        assertEquals(27f, AuthConstants.computeShakeOffset(0.1f, amp), 0.01f);
        // t=0.3 -> sin(1.5pi) = -1, offset = -30 * 0.7 = -21
        assertEquals(-21f, AuthConstants.computeShakeOffset(0.3f, amp), 0.01f);
        // 振幅单调衰减
        assertTrue(Math.abs(AuthConstants.computeShakeOffset(0.1f, amp))
                > Math.abs(AuthConstants.computeShakeOffset(0.5f, amp)));
        assertTrue(Math.abs(AuthConstants.computeShakeOffset(0.5f, amp))
                > Math.abs(AuthConstants.computeShakeOffset(0.9f, amp)));
    }
}
