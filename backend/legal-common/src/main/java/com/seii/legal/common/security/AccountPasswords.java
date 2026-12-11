package com.seii.legal.common.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Password representation shared by account persistence and the login service. */
public final class AccountPasswords {
    private static final String PREFIX = "pbkdf2-sha256$600000$";
    private static final SecureRandom RANDOM = new SecureRandom();

    private AccountPasswords() {}

    public static String encode(String password) {
        if (password == null) return null;
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var base64 = Base64.getEncoder();
        return PREFIX + base64.encodeToString(salt) + "$" + base64.encodeToString(derive(password, salt));
    }

    /** 生成 12 位一次性临时密码，供审批建号与重置密码使用。 */
    public static String temporaryPassword() {
        return java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public static boolean isEncoded(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    public static boolean matches(String stored, String candidate) {
        if (stored == null || candidate == null) return false;
        if (!isEncoded(stored)) return stored.equals(candidate); // Existing in-memory account implementations.
        String[] parts = stored.substring(PREFIX.length()).split("\\$", -1);
        if (parts.length != 2) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] verifier = Base64.getDecoder().decode(parts[1]);
            return salt.length == 16 && verifier.length == 32 && MessageDigest.isEqual(verifier, derive(candidate, salt));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("密码校验算法不可用", unavailable);
        } finally {
            spec.clearPassword();
        }
    }
}
