package com.facepayisland.core;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 微信 6 位支付密码安全密文信封工具（纯 Java，零 Android 依赖）。
 *
 * 设计要点（按 #58 / #59 安全评审）：
 * - 规避本机 TEESimulator-RS 引发的 AndroidKeyStore UnrecoverableKeyException；
 * - 随机 16B Salt + PBKDF2WithHmacSHA256 (60,000 次迭代) + 随机 12B IV + AES-256-GCM/NoPadding
 *   (128-bit 认证标签 + 固定 AAD)，防密文篡改与跨上下文重放；
 * - 全程仅操作 char[] / byte[]，所有临时明文、派生密钥与 PBEKeySpec 在 finally 中强制归零；
 * - 密文信封存入 LSPosed RemotePreferences（0600 隔离），本应用坚持 0 INTERNET 权限。
 */
public final class PasswordVault {

    public static final int PIN_LENGTH = 6;
    private static final String ENVELOPE_PREFIX = "fpv1";
    private static final int SALT_LEN = 16;
    private static final int IV_LEN = 12;
    private static final int KEY_BITS = 256;
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 60_000;
    private static final byte[] AAD =
            "FacePayIsland:WeChatPwd:v1".getBytes(StandardCharsets.UTF_8);

    // 领域绑定派生素材（与每次加密的随机 16B salt 组合派生独立 256-bit AES 密钥）
    private static final char[] DOMAIN_SEED = new char[]{
            'F', 'P', 'I', '#', 'v', '3', ':', 'W', 'x', 'S', 'i', 'l', 'e', 'n', 't',
            '!', '9', '4', 'a', '7', 'C', 'e', '2', 'B', '$', 'k', 'M', '8', 'q', 'Z'
    };

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private PasswordVault() {}

    /** 校验是否为合法的 6 位 ASCII 数字密码。 */
    public static boolean isValidSixDigitPin(char[] pin) {
        if (pin == null || pin.length != PIN_LENGTH) return false;
        for (int i = 0; i < PIN_LENGTH; i++) {
            char c = pin[i];
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /** 快速校验密文信封格式是否合法（不执行 PBKDF2，零耗时可用于 UI 状态展示）。 */
    public static boolean isValidEnvelopeFormat(String envelope) {
        if (envelope == null || envelope.isEmpty()) return false;
        String[] parts = envelope.split(":");
        if (parts.length != 4 || !ENVELOPE_PREFIX.equals(parts[0])) return false;
        try {
            Base64.Decoder dec = Base64.getDecoder();
            byte[] salt = dec.decode(parts[1]);
            byte[] iv = dec.decode(parts[2]);
            byte[] ct = dec.decode(parts[3]);
            return salt.length == SALT_LEN && iv.length == IV_LEN && ct.length >= PIN_LENGTH + 16;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 将 6 位数字密码加密为版本化 AES-256-GCM 信封字符串。
     * 注意：调用方应在使用完毕后对入参 pin 调用 wipe(pin)。
     */
    public static String encrypt(char[] pin) {
        if (!isValidSixDigitPin(pin)) {
            throw new IllegalArgumentException("PIN must be exactly 6 ASCII digits");
        }
        byte[] salt = new byte[SALT_LEN];
        byte[] iv = new byte[IV_LEN];
        byte[] keyBytes = null;
        byte[] plainBytes = new byte[PIN_LENGTH];
        try {
            SECURE_RANDOM.nextBytes(salt);
            SECURE_RANDOM.nextBytes(iv);
            for (int i = 0; i < PIN_LENGTH; i++) {
                plainBytes[i] = (byte) pin[i];
            }
            keyBytes = deriveKey(salt);
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] cipherText = cipher.doFinal(plainBytes);

            Base64.Encoder enc = Base64.getEncoder();
            return ENVELOPE_PREFIX + ":"
                    + enc.encodeToString(salt) + ":"
                    + enc.encodeToString(iv) + ":"
                    + enc.encodeToString(cipherText);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Vault encrypt failed", t);
        } finally {
            wipe(plainBytes);
            wipe(keyBytes);
            wipe(salt);
            wipe(iv);
        }
    }

    /**
     * 解密密文信封，返回长度为 6 的 char[] 数字密码；任何篡改/损坏均返回 null。
     * 调用方必须在 finally 中调用 wipe(chars) 清零！
     */
    public static char[] decrypt(String envelope) {
        if (!isValidEnvelopeFormat(envelope)) return null;
        String[] parts = envelope.split(":");
        byte[] salt = null;
        byte[] iv = null;
        byte[] ct = null;
        byte[] keyBytes = null;
        byte[] plainBytes = null;
        try {
            Base64.Decoder dec = Base64.getDecoder();
            salt = dec.decode(parts[1]);
            iv = dec.decode(parts[2]);
            ct = dec.decode(parts[3]);

            keyBytes = deriveKey(salt);
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(AAD);
            plainBytes = cipher.doFinal(ct);

            if (plainBytes == null || plainBytes.length != PIN_LENGTH) {
                return null;
            }
            char[] out = new char[PIN_LENGTH];
            for (int i = 0; i < PIN_LENGTH; i++) {
                out[i] = (char) (plainBytes[i] & 0xFF);
            }
            if (!isValidSixDigitPin(out)) {
                wipe(out);
                return null;
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            wipe(plainBytes);
            wipe(keyBytes);
            wipe(salt);
            wipe(iv);
            wipe(ct);
        }
    }

    public static void wipe(char[] arr) {
        if (arr != null) {
            Arrays.fill(arr, '\0');
        }
    }

    public static void wipe(byte[] arr) {
        if (arr != null) {
            Arrays.fill(arr, (byte) 0);
        }
    }

    private static byte[] deriveKey(byte[] salt) throws Exception {
        char[] seedCopy = Arrays.copyOf(DOMAIN_SEED, DOMAIN_SEED.length);
        PBEKeySpec spec = new PBEKeySpec(seedCopy, salt, PBKDF2_ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
            wipe(seedCopy);
        }
    }
}
