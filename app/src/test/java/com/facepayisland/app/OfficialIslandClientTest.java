package com.facepayisland.app;

import com.astraisland.sdk.BuiltinSymbol;
import com.astraisland.sdk.Capsule;
import com.astraisland.sdk.CapsuleTrailing;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandImage;
import com.astraisland.sdk.IslandResult;
import com.facepayisland.core.AuthConstants;

import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 星河岛官方公开 SDK 0.1.3 卡片与胶囊构造防回归单测：
 * 真实执行 SDK Builder 规则校验，确保对非 BuiltinSymbol 图像绝不再触发
 * “只有内置符号可以设置颜色。” 异常。
 */
public class OfficialIslandClientTest {

    @Test
    public void capsuleBuilderOmitsTintForNonSymbolImagesAndAppliesForBuiltinSymbols() {
        // 非内置符号（isSymbol=false）不得设 leadingTint，否则 SDK 抛 IllegalArgumentException
        Capsule nonSymCap = OfficialIslandClient.buildCapsule(
                IslandImage.appIcon(), false, "面容验证", true,
                CapsuleTrailing.busy(AuthConstants.COLOR_DETECT_CYAN),
                AuthConstants.COLOR_DETECT_CYAN);
        assertNotNull(nonSymCap);
        assertNull(nonSymCap.getLeadingTint());

        // 内置符号（isSymbol=true）允许设 leadingTint
        Capsule symCap = OfficialIslandClient.buildCapsule(
                IslandImage.symbol(BuiltinSymbol.INFO), true, "面容验证", true,
                CapsuleTrailing.busy(AuthConstants.COLOR_DETECT_CYAN),
                AuthConstants.COLOR_DETECT_CYAN);
        assertNotNull(symCap);
        assertNotNull(symCap.getLeadingTint());
    }

    @Test
    public void officialSdkActivityBuildersPassValidation() {
        IslandActivity detectSym = OfficialIslandClient.buildDetectingActivity(null, "测试卡片", 9000L);
        assertNotNull(detectSym);
        IslandActivity helpSym = OfficialIslandClient.buildHelpActivity(null, "请正对屏幕");
        assertNotNull(helpSym);
        IslandActivity failSym = OfficialIslandClient.buildFailRetryActivity(null, "请重试");
        assertNotNull(failSym);
    }

    @Test
    public void explainResultCoversAllEnumValuesWithReadableMessages() {
        for (IslandResult r : IslandResult.values()) {
            String msg = OfficialIslandClient.explainResult(r);
            assertNotNull(msg);
            assertTrue("Message must not be empty for " + r, !msg.trim().isEmpty());
        }
        assertNotNull(OfficialIslandClient.explainResult(null));
    }
}
