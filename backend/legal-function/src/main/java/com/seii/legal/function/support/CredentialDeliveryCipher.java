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
 * 审批交付的初始密码加密存储（AES-GCM）；申请人通过“查询申请结果”查看时再解密。
 * 主密钥取环境变量 LEGAL_CREDENTIAL_KEY，缺失时启动 fail-fast；解密只接受 {@code deliver:} 前缀密文。
 */
@Component
public class CredentialDeliveryCipher {
    public static final String ENV_KEY = "LEGAL_CREDENTIAL_KEY";
    private static final String PREFIX = "deliver:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    /** Spring 生产构造：从环境变量读取主密钥，缺失即拒绝启动。 */
    public CredentialDeliveryCipher() {
        this(System.getenv(ENV_KEY));
    }

    /** 测试/显式注入构造。 */
    public CredentialDeliveryCipher(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("未配置环境变量 " + ENV_KEY + "，拒绝启动或处理审批交付信息");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(secret.trim().getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(digest, "AES");
        } catch (Exception exception) {
            throw new IllegalStateException("初始化审批交付加密密钥失败", exception);
        }
    }

    public String encrypt(String plain) {
        if (plain == null || plain.isBlank()) return null;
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
            throw new IllegalStateException("无法保存审批交付信息", exception);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.isBlank()) return null;
        if (!stored.startsWith(PREFIX)) {
            throw new IllegalStateException("审批交付信息格式无效，无法读取初始密码");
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
            throw new IllegalStateException("无法读取审批交付信息，请确认 LEGAL_CREDENTIAL_KEY 配置一致", exception);
        }
    }
}
