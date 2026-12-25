package com.facepayisland.core;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 微信支付密码页识别、单窗防重入去重器与拟人化按键间隔生成器（纯 Java，零 Android 依赖）。
 */
public final class WeChatPayGuard {

    /** 微信 8.0.79 Manifest 实证支付密码宿主 Activity 简单类名白名单（#58）。 */
    private static final Set<String> PAY_ACTIVITY_SIMPLE_NAMES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "WalletPayUI",
                    "WalletPayCustomUI",
                    "RemittanceUI",
                    "RemittanceBusiUI",
                    "WalletCheckPwdUI",
                    "WalletCheckPwdNewUI",
                    "WalletBalanceFetchPwdInputUI",
                    "WalletLqtCheckPwdInputDialogUI",
                    "WxaLiteAppPayTransparentLiteUI"
            ))
    );

    /** 修改/重置/忘记/设置密码页关键词：严禁自动填入已有支付密码。 */
    private static final String[] EXCLUDED_SETUP_KEYWORDS = {
            "SetPassword",
            "ResetPwd",
            "ModifyPwd",
            "PwdConfirm",
            "ChangePwd",
            "ForgetPwd"
    };

    private static final int MAX_TRACKED_WINDOWS = 64;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final LinkedHashSet<Integer> triggeredTokens = new LinkedHashSet<>();

    public static boolean isExcludedSetupPasswordActivity(String activityClassName) {
        if (activityClassName == null || activityClassName.isEmpty()) return false;
        for (String kw : EXCLUDED_SETUP_KEYWORDS) {
            if (activityClassName.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isWeChatPayPasswordActivity(String activityClassName) {
        if (activityClassName == null || activityClassName.trim().isEmpty()) return false;
        if (isExcludedSetupPasswordActivity(activityClassName)) return false;
        String s = activityClassName.trim();
        int dot = s.lastIndexOf('.');
        String simple = dot >= 0 ? s.substring(dot + 1) : s;
        int dollar = simple.lastIndexOf('$');
        if (dollar >= 0) simple = simple.substring(0, dollar);
        return PAY_ACTIVITY_SIMPLE_NAMES.contains(simple);
    }

    /**
     * 单窗防重入令牌登记：同一支付键盘/宿主实例仅允许自动拉起一次面部支付；
     * 若失败/取消/超时退回手输，则本窗绝不再自动重复弹出。
     */
    public synchronized boolean tryAcquireWindowToken(int windowIdentityHash) {
        if (triggeredTokens.contains(windowIdentityHash)) {
            return false;
        }
        if (triggeredTokens.size() >= MAX_TRACKED_WINDOWS) {
            Integer oldest = triggeredTokens.iterator().next();
            triggeredTokens.remove(oldest);
        }
        triggeredTokens.add(windowIdentityHash);
        return true;
    }

    public synchronized void releaseWindowToken(int windowIdentityHash) {
        triggeredTokens.remove(windowIdentityHash);
    }

    public synchronized boolean isWindowConsumed(int windowIdentityHash) {
        return triggeredTokens.contains(windowIdentityHash);
    }

    public synchronized void clearAll() {
        triggeredTokens.clear();
    }

    /**
     * 生成 6 位拟人化逐位点击间隔（每步 55~110ms 随机，对抗机械 0ms 连击风控采集）。
     */
    public static int[] generateHumanKeyDelays(int count) {
        int n = Math.max(0, count);
        int[] delays = new int[n];
        int span = AuthConstants.HUMAN_KEY_DELAY_MAX_MS - AuthConstants.HUMAN_KEY_DELAY_MIN_MS + 1;
        for (int i = 0; i < n; i++) {
            delays[i] = AuthConstants.HUMAN_KEY_DELAY_MIN_MS + RANDOM.nextInt(span);
        }
        return delays;
    }
}
