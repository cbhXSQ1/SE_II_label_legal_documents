package com.seii.legal.function.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * API Key 加密存储（AES-GCM）；主密钥取环境变量 LEGAL_AI_SECRET_KEY。
 *
 * <p>不再提供任何硬编码默认主密钥：Spring 默认构造在环境变量缺失时抛异常，
 * 使应用启动 fail-fast；解密只接受 {@code enc:} 前缀密文，禁止明文降级。
 * 单元测试可通过 {@link #AiSecretCipher(String)} 注入测试密钥。</p>
 */
@Component
public class AiSecretCipher {
    public static final String ENV_KEY = "LEGAL_AI_SECRET_KEY";
    private static final String PREFIX = "enc:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    /** Spring 生产构造：从环境变量读取主密钥，缺失即拒绝启动。 */
    public AiSecretCipher() {
        this(System.getenv(ENV_KEY));
    }

    /** 测试/显式注入构造：允许传入受控主密钥。 */
    public AiSecretCipher(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("未配置环境变量 " + ENV_KEY + "，拒绝启动或处理 API Key");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(secret.trim().getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(digest, "AES");
        } catch (Exception exception) {
            throw new IllegalStateException("初始化 API Key 加密密钥失败", exception);
        }
    }

    public String encrypt(String plain) {
        if (plain == null || plain.isBlank()) {
            return null;
        }
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception exception) {
            throw new IllegalStateException("无法加密 API Key", exception);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        if (!stored.startsWith(PREFIX)) {
            throw new IllegalStateException("API Key 密文格式无效，请重新保存供应商 API Key");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (combined.length <= 12) {
                throw new IllegalArgumentException("密文长度无效");
            }
            byte[] iv = new byte[12];
            System.arraycopy(combined, 0, iv, 0, 12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(combined, 12, combined.length - 12);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("API Key 无法解密，请确认 LEGAL_AI_SECRET_KEY 一致并重新保存供应商 API Key", exception);
        }
    }

    /** 缩短掩码：仅保留前 3 位与后 2 位，避免暴露过多密钥字符。 */
    public static String mask(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String value = key.trim();
        if (value.length() <= 8) {
            return "****";
        }
        return value.substring(0, 3) + "****" + value.substring(value.length() - 2);
    }
}
