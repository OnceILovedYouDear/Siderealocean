package com.facepayisland.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * WeChatPayGuard 单元测试：覆盖微信支付密码页白名单、单窗去重防重入与拟人化按键间隔。
 */
public class WeChatPayGuardTest {

    @Test
    public void matchesKnownWeChatPaymentActivitiesAndRejectsOthers() {
        String[] allowed = {
                "com.tencent.mm.plugin.wallet.pay.ui.WalletPayUI",
                "com.tencent.mm.plugin.wallet.pay.ui.WalletPayCustomUI",
                "com.tencent.mm.plugin.remittance.ui.RemittanceUI",
                "com.tencent.mm.plugin.remittance.ui.RemittanceBusiUI",
                "com.tencent.mm.plugin.wallet_core.ui.WalletCheckPwdUI",
                "com.tencent.mm.plugin.wallet_core.ui.WalletCheckPwdNewUI",
                "com.tencent.mm.plugin.wallet.balance.ui.WalletBalanceFetchPwdInputUI",
                "com.tencent.mm.plugin.wallet.balance.ui.lqt.WalletLqtCheckPwdInputDialogUI",
                "com.tencent.mm.plugin.lite.ui.WxaLiteAppPayTransparentLiteUI"
        };
        for (String cls : allowed) {
            assertTrue("Expected match: " + cls, WeChatPayGuard.isWeChatPayPasswordActivity(cls));
        }

        assertFalse(WeChatPayGuard.isWeChatPayPasswordActivity("com.tencent.mm.ui.LauncherUI"));
        assertFalse(WeChatPayGuard.isWeChatPayPasswordActivity("com.tencent.mm.ui.chatting.ChattingUI"));
        assertTrue(WeChatPayGuard.isExcludedSetupPasswordActivity(
                "com.tencent.mm.plugin.wallet_core.ui.WalletSetPasswordUI"));
        assertTrue(WeChatPayGuard.isExcludedSetupPasswordActivity(
                "com.tencent.mm.plugin.wallet_pwd.ui.WalletForgetPwdUI"));
        assertFalse(WeChatPayGuard.isWeChatPayPasswordActivity(
                "com.tencent.mm.plugin.wallet_core.ui.WalletSetPasswordUI"));
        assertFalse(WeChatPayGuard.isWeChatPayPasswordActivity(null));
        assertFalse(WeChatPayGuard.isWeChatPayPasswordActivity(""));
    }

    @Test
    public void windowTokenPreventsDuplicatePromptsPerPaymentWindow() {
        WeChatPayGuard guard = new WeChatPayGuard();
        assertTrue(guard.tryAcquireWindowToken(1001));
        assertTrue(guard.isWindowConsumed(1001));
        // 同一支付窗失败退回手输后绝不可再次自动拉起
        assertFalse(guard.tryAcquireWindowToken(1001));

        // 新的支付窗可正常拉起
        assertTrue(guard.tryAcquireWindowToken(1002));
        guard.releaseWindowToken(1001);
        assertFalse(guard.isWindowConsumed(1001));
        assertTrue(guard.tryAcquireWindowToken(1001));
    }

    @Test
    public void humanKeyDelaysFallWithinAntiRiskWindow() {
        int[] delays = WeChatPayGuard.generateHumanKeyDelays(6);
        assertEquals(6, delays.length);
        for (int d : delays) {
            assertTrue("Delay out of [55,110]: " + d,
                    d >= AuthConstants.HUMAN_KEY_DELAY_MIN_MS
                            && d <= AuthConstants.HUMAN_KEY_DELAY_MAX_MS);
        }
    }
}
