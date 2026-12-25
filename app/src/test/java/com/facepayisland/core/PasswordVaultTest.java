package com.facepayisland.core;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * PasswordVault 单元测试：覆盖 AES-256-GCM 加解密、随机盐/IV、防篡改认证、格式校验与内存清零。
 */
public class PasswordVaultTest {

    @Test
    public void encryptDecryptRoundTripAndRandomSaltIv() {
        char[] pin1 = "123456".toCharArray();
        char[] pin2 = "123456".toCharArray();

        String env1 = PasswordVault.encrypt(pin1);
        String env2 = PasswordVault.encrypt(pin2);

        assertTrue(PasswordVault.isValidEnvelopeFormat(env1));
        assertTrue(PasswordVault.isValidEnvelopeFormat(env2));
        assertNotEquals("Same PIN must produce different ciphertexts due to random salt/IV", env1, env2);
        assertFalse("Ciphertext must not contain plaintext PIN", env1.contains("123456"));

        char[] dec1 = PasswordVault.decrypt(env1);
        char[] dec2 = PasswordVault.decrypt(env2);
        try {
            assertNotNull(dec1);
            assertNotNull(dec2);
            assertArrayEquals("123456".toCharArray(), dec1);
            assertArrayEquals("123456".toCharArray(), dec2);
        } finally {
            PasswordVault.wipe(dec1);
            PasswordVault.wipe(dec2);
            PasswordVault.wipe(pin1);
            PasswordVault.wipe(pin2);
        }
        assertArrayEquals(new char[6], dec1);
        assertArrayEquals(new char[6], pin1);
    }

    @Test
    public void tamperedOrCorruptedEnvelopeIsRejectedByGcmTag() {
        char[] pin = "654321".toCharArray();
        String env = PasswordVault.encrypt(pin);
        PasswordVault.wipe(pin);

        // 篡改密文段中任意 1 字符
        char last = env.charAt(env.length() - 2);
        char flipped = (last == 'A') ? 'B' : 'A';
        String tampered = env.substring(0, env.length() - 2) + flipped + env.charAt(env.length() - 1);
        assertNull("Tampered GCM ciphertext must fail auth tag verification",
                PasswordVault.decrypt(tampered));

        assertNull(PasswordVault.decrypt(null));
        assertNull(PasswordVault.decrypt(""));
        assertNull(PasswordVault.decrypt("fpv1:bad:data:here"));
        assertFalse(PasswordVault.isValidEnvelopeFormat("v2:aaa:bbb:ccc"));
    }

    @Test
    public void rejectsInvalidPinInputsAndConfigToStringNeverLeaksEnvelope() {
        String[] badPins = {"", "12345", "1234567", "12345a", "12 456"};
        for (String bad : badPins) {
            assertFalse(PasswordVault.isValidSixDigitPin(bad.toCharArray()));
            try {
                PasswordVault.encrypt(bad.toCharArray());
                fail("Should reject invalid PIN: " + bad);
            } catch (IllegalArgumentException expected) {
            }
        }

        String env = PasswordVault.encrypt("090807".toCharArray());
        FacePayConfig cfg = FacePayConfig.defaults()
                .withWechatFacePayEnabled(true)
                .withWechatPwdEnvelope(env);
        assertTrue(cfg.hasWeChatPassword());
        String s = cfg.toString();
        assertFalse("FacePayConfig.toString must NEVER leak envelope", s.contains(env));
        assertTrue(s.contains("hasWxPwd=true"));

        byte[] tmp = new byte[]{1, 2, 3, 4};
        PasswordVault.wipe(tmp);
        assertArrayEquals(new byte[]{0, 0, 0, 0}, tmp);
    }
}
