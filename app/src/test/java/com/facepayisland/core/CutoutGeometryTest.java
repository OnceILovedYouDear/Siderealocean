package com.facepayisland.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * CutoutGeometry（纯系统 DisplayCutout 几何计算）与阻尼正弦曲线单测。
 */
public class CutoutGeometryTest {

    @Test
    public void computesPortraitBelowAndWrapBoundsFromSystemDisplayCutout() {
        CutoutGeometry g = CutoutGeometry.fromDisplayCutout(1264, 2780, 3.0f, 632, 74, 163);

        assertEquals(632, g.cutoutCenterPx());
        assertEquals(74, g.cutoutTopPx());
        assertEquals(163, g.cutoutBottomPx());
        assertEquals(164, g.bandHeightPx());

        CutoutGeometry.CardBounds below = g.computeCardBounds(FacePayConfig.PositionMode.BELOW_CUTOUT);
        assertFalse(below.landscape);
        assertEquals(360, below.width);  // 120dp * 3
        assertEquals(288, below.height); // 96dp * 3
        assertEquals(78, below.cornerRadiusPx); // 26dp * 3
        assertEquals(632 - 180, below.x);
        assertTrue("below cutout y should clear top band", below.y >= g.bandHeightPx() + 28);

        CutoutGeometry.CardBounds wrap = g.computeCardBounds(FacePayConfig.PositionMode.WRAP_CUTOUT);
        assertTrue("wrap cutout y should be above below-cutout y", wrap.y < below.y);
        assertEquals(632 - 180, wrap.x);
    }

    @Test
    public void preservesZeroTopCutoutAndHandlesMissingCutoutSafely() {
        // Android 真实 DisplayCutout 矩形顶边通常为 0：必须保留 0 而非回退默认 12dp
        CutoutGeometry topZeroCutout = CutoutGeometry.fromDisplayCutout(1080, 2400, 3.0f, 540, 0, 112);
        assertEquals(540, topZeroCutout.cutoutCenterPx());
        assertEquals(0, topZeroCutout.cutoutTopPx());
        assertEquals(112, topZeroCutout.cutoutBottomPx());

        CutoutGeometry missing = CutoutGeometry.fromDisplayCutout(1080, 2400, 3.0f, -1, -1, -1);
        assertEquals(540, missing.cutoutCenterPx());
        CutoutGeometry.CardBounds b = missing.computeCardBounds(FacePayConfig.PositionMode.BELOW_CUTOUT);
        assertNotNull(b);
        assertTrue(b.x >= 0 && b.x + b.width <= 1080);
        assertTrue(b.y >= 0 && b.y + b.height <= 2400);
    }

    @Test
    public void landscapeCentersNearTopToAvoidBottomAuthDialog() {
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
        assertEquals(27f, AuthConstants.computeShakeOffset(0.1f, amp), 0.01f);
        assertEquals(-21f, AuthConstants.computeShakeOffset(0.3f, amp), 0.01f);
        assertTrue(Math.abs(AuthConstants.computeShakeOffset(0.1f, amp))
                > Math.abs(AuthConstants.computeShakeOffset(0.5f, amp)));
        assertTrue(Math.abs(AuthConstants.computeShakeOffset(0.5f, amp))
                > Math.abs(AuthConstants.computeShakeOffset(0.9f, amp)));
    }
}
