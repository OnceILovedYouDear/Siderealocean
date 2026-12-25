package com.facepayisland.app;

import com.facepayisland.core.AuthConstants;
import com.facepayisland.core.FacePayConfig;

import org.junit.Test;

import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * ConfigStore Map 往返序列化与 FacePayConfig 边界值单测。
 */
public class ConfigStoreTest {

    @Test
    public void defaultsMatchDesignSpec() {
        FacePayConfig def = FacePayConfig.defaults();
        assertTrue(def.enabled);
        assertEquals(FacePayConfig.TriggerMode.PAYMENT_FIRST, def.triggerMode);
        assertEquals(FacePayConfig.PositionMode.BELOW_CUTOUT, def.positionMode);
        assertFalse("Pure-face hide icon must default OFF", def.hideNativeIconPureFace);
        assertTrue(def.fadeAstraIslandOnWrap);
        assertTrue("Prefer AstraFlow native must default ON", def.preferAstraFlowNative);
        assertTrue("Native camera face monitor must default ON", def.nativeCameraFaceEnabled);
        assertTrue("Silent hide system dialog must default ON", def.silentHideSystemDialog);
        assertFalse("Silent hide all payment dialogs must default OFF", def.silentHideAllFacePayDialog);
        assertFalse("WeChat face pay must default OFF before PIN setup", def.wechatFacePayEnabled);
        assertFalse(def.hasWeChatPassword());
        assertEquals(AuthConstants.DETECTING_TIMEOUT_MS, def.timeoutMs);
    }

    @Test
    public void mapRoundTripPreservesAllFields() {
        String env = com.facepayisland.core.PasswordVault.encrypt("246810".toCharArray());
        FacePayConfig custom = new FacePayConfig(
                false,
                FacePayConfig.TriggerMode.ALL_NON_SYSTEM,
                FacePayConfig.PositionMode.WRAP_CUTOUT,
                true,
                false,
                12000L,
                false,
                false,
                false,
                true,
                true,
                env
        );
        HashMap<String, Object> wire = ConfigStore.toMap(custom);
        FacePayConfig restored = ConfigStore.fromMap(wire);

        assertFalse(restored.enabled);
        assertEquals(FacePayConfig.TriggerMode.ALL_NON_SYSTEM, restored.triggerMode);
        assertEquals(FacePayConfig.PositionMode.WRAP_CUTOUT, restored.positionMode);
        assertTrue(restored.hideNativeIconPureFace);
        assertFalse(restored.fadeAstraIslandOnWrap);
        assertFalse(restored.preferAstraFlowNative);
        assertFalse(restored.nativeCameraFaceEnabled);
        assertFalse(restored.silentHideSystemDialog);
        assertTrue(restored.silentHideAllFacePayDialog);
        assertTrue(restored.wechatFacePayEnabled);
        assertEquals(env, restored.wechatPwdEnvelope);
        assertEquals(12000L, restored.timeoutMs);
    }

    @Test
    public void timeoutClampsToSafeBoundsAndNullMapFallsBack() {
        FacePayConfig low = new FacePayConfig(true, null, null, false, true, 100L);
        assertEquals(2000L, low.timeoutMs);
        assertEquals(FacePayConfig.TriggerMode.PAYMENT_FIRST, low.triggerMode);
        assertEquals(FacePayConfig.PositionMode.BELOW_CUTOUT, low.positionMode);

        FacePayConfig high = new FacePayConfig(true, null, null, false, true, 999999L);
        assertEquals(30000L, high.timeoutMs);

        FacePayConfig fallback = ConfigStore.fromMap(null);
        assertTrue(fallback.enabled);
        assertEquals(AuthConstants.DETECTING_TIMEOUT_MS, fallback.timeoutMs);
    }
}
