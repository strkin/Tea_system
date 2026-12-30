package com.tearoom.common;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 密码存储：
 * - 新密码统一使用 PBKDF2WithHmacSHA256 + 随机盐 + 12 万次迭代（格式 pbkdf2$iterations$salt$hash）；
 * - 兼容历史静态盐 SHA-256 密码（演示数据与旧账号），登录成功后由 AuthService 自动升级为 PBKDF2；
 * - 校验使用常量时间比较，避免时序攻击。
 */
public class PasswordUtil {
    private static final String LEGACY_SALT = "tea2026";
    private static final String PREFIX = "pbkdf2";
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 120000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static String hash(String raw) {
        if (raw == null) throw new IllegalArgumentException("password required");
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] derived = pbkdf2(raw.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS);
        return PREFIX + "$" + ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(derived);
    }

    public static boolean matches(String raw, String hashed) {
        if (raw == null || hashed == null) return false;
        if (hashed.startsWith(PREFIX + "$")) {
            String[] parts = hashed.split("\\$");
            if (parts.length != 4) return false;
            try {
                int iterations = Integer.parseInt(parts[1]);
                byte[] salt = Base64.getDecoder().decode(parts[2]);
                byte[] expected = Base64.getDecoder().decode(parts[3]);
                if (iterations < 10000 || salt.length == 0 || expected.length == 0) return false;
                byte[] actual = pbkdf2(raw.toCharArray(), salt, iterations, expected.length * 8);
                return MessageDigest.isEqual(expected, actual);
            } catch (Exception e) {
                return false;
            }
        }
        return legacyHash(raw).equals(hashed);
    }

    /** 是否为旧版静态盐 SHA-256 哈希（需要登录成功后自动升级） */
    public static boolean isLegacy(String hashed) {
        return hashed != null && !hashed.startsWith(PREFIX + "$");
    }

    private static byte[] pbkdf2(char[] password, byte[] salt, int iterations, int keyLengthBits) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyLengthBits);
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("密码加密失败", e);
        }
    }

    private static String legacyHash(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((LEGACY_SALT + raw).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
