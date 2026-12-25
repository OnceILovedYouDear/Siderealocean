package com.facepayisland.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * SilentDialogPolicy 单元测试（v0.3.1 结构化静默匹配）：
 * 验证纯指纹永不隐身红线、无特征标题结构化匹配、requireConfirmation/credentialAllowed 边界、
 * 高级全隐身开关、锁屏排除与失败退回 reason=2 判定。
 */
public class SilentDialogPolicyTest {

    @Test
    public void pureFingerprintDialogIsNeverSilencedUnderAnyConfig() {
        FacePayConfig aggressive = FacePayConfig.defaults()
                .withSilentHideSystemDialog(true)
                .withSilentHideAllFacePayDialog(true)
                .withWechatFacePayEnabled(true)
                .withTriggerMode(FacePayConfig.TriggerMode.ALL_NON_SYSTEM);

        // 纯指纹 [1] 弹窗：任何参数与标题下都必须 100% 原样放行！
        assertFalse("Pure fingerprint [1] must NEVER be silenced",
                SilentDialogPolicy.shouldSilenceDialog(
                        new int[]{1}, new int[]{4},
                        false, false,
                        AuthConstants.WECHAT_PACKAGE_NAME,
                        AuthConstants.WECHAT_FACE_PAY_PROMPT_TITLE,
                        null, null, aggressive));

        // 空 sensorIds 同样不隐身
        assertFalse(SilentDialogPolicy.shouldSilenceDialog(
                new int[0], new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                AuthConstants.WECHAT_FACE_PAY_PROMPT_TITLE,
                null, null, aggressive));
    }

    @Test
    public void defaultModeMatchesStructuredWeChatFacePayWithoutFeatureTitle() {
        FacePayConfig enabledWx = FacePayConfig.defaults().withWechatFacePayEnabled(true);

        // 使用中性系统标题 "面容验证"，无任何模块名特征，通过结构化参数精准命中
        assertEquals("面容验证", AuthConstants.WECHAT_FACE_PAY_PROMPT_TITLE);
        assertTrue(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                AuthConstants.WECHAT_FACE_PAY_PROMPT_TITLE,
                null, null, enabledWx));
        assertTrue(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{4}, new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                "面容验证", null, null, enabledWx));

        // requireConfirmation=true 或 credentialAllowed=true 时绝不误触发静默隐身
        assertFalse("requireConfirmation=true must NOT silence",
                SilentDialogPolicy.shouldSilenceDialog(
                        new int[]{1, 4}, new int[]{4},
                        false, true,
                        AuthConstants.WECHAT_PACKAGE_NAME,
                        "面容验证", null, null, enabledWx));
        assertFalse("credentialAllowed=true must NOT silence",
                SilentDialogPolicy.shouldSilenceDialog(
                        new int[]{1, 4}, new int[]{4},
                        true, false,
                        AuthConstants.WECHAT_PACKAGE_NAME,
                        "面容验证", null, null, enabledWx));

        // wechatFacePayEnabled=false 时中性标题不触发（避免误伤第三方模块）
        FacePayConfig disabledWx = FacePayConfig.defaults().withWechatFacePayEnabled(false);
        assertFalse(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                "面容验证", null, null, disabledWx));

        // 向下兼容旧标题标记
        assertTrue(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                "FacePayIsland 验证", null, null, disabledWx));

        // 关闭静默开关时不隐身
        assertFalse(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                AuthConstants.WECHAT_PACKAGE_NAME,
                "面容验证", null, null, enabledWx.withSilentHideSystemDialog(false)));
    }

    @Test
    public void hideAllFacePaySwitchSilencesMatchedPaymentAppsButNeverKeyguard() {
        FacePayConfig hideAll = FacePayConfig.defaults().withSilentHideAllFacePayDialog(true);

        assertTrue(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                "com.eg.android.AlipayGphone", "支付宝付款", null, null, hideAll));
        assertTrue(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                "com.tencent.mm", "身份验证", null, null, hideAll));

        // 非支付普通 App（PAYMENT_FIRST 模式下）不隐身
        assertFalse(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{1, 4}, new int[]{4},
                false, false,
                "com.example.notes", "解锁私密笔记", null, null, hideAll));

        // 锁屏/SystemUI 永远不隐身
        assertFalse(SilentDialogPolicy.shouldSilenceDialog(
                new int[]{4}, new int[]{4},
                false, false,
                "com.android.systemui", "面容验证", null, null, hideAll));
    }

    @Test
    public void silentFailureFallbackAndTimeoutCappingWorkCorrectly() {
        int[] fallbackCodes = {100, 3, 2, 16, 7, 9};
        for (int code : fallbackCodes) {
            assertTrue("Silent face error " + code + " must auto fallback",
                    SilentDialogPolicy.shouldAutoFallbackToPassword(true, AuthConstants.MODALITY_FACE, code));
            assertFalse("Non-silent mode must not auto close",
                    SilentDialogPolicy.shouldAutoFallbackToPassword(false, AuthConstants.MODALITY_FACE, code));
            assertFalse("Fingerprint error must not trigger face fallback",
                    SilentDialogPolicy.shouldAutoFallbackToPassword(true, AuthConstants.MODALITY_FINGERPRINT, code));
        }
        assertFalse(SilentDialogPolicy.shouldAutoFallbackToPassword(true, AuthConstants.MODALITY_FACE, 5));

        assertEquals(6000L, SilentDialogPolicy.effectiveScanTimeoutMs(true, FacePayConfig.defaults()));
        assertEquals(8000L, SilentDialogPolicy.effectiveScanTimeoutMs(false, FacePayConfig.defaults()));
    }
}
