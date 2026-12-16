package com.seii.legal.function.support;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSecuritySupportTest {

    @Test
    void aiSecretCipherRequiresSecretAndOnlyAcceptsEncryptedValues() {
        assertThrows(IllegalStateException.class, () -> new AiSecretCipher(""));
        assertThrows(IllegalStateException.class, () -> new AiSecretCipher((String) null));
        String env = System.getenv(AiSecretCipher.ENV_KEY);
        if (env == null || env.isBlank()) {
            assertThrows(IllegalStateException.class, AiSecretCipher::new);
        } else {
            assertNotNull(new AiSecretCipher());
        }

        AiSecretCipher cipher = new AiSecretCipher("unit-test-secret-ai");
        String encrypted = cipher.encrypt("oc_sk_test_1234567890");
        assertNotNull(encrypted);
        assertTrue(encrypted.startsWith("enc:"));
        assertFalse(encrypted.contains("oc_sk_test"));
        assertEquals("oc_sk_test_1234567890", cipher.decrypt(encrypted));
        assertNull(cipher.decrypt(null));
        assertNull(cipher.decrypt("  "));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt("oc_sk_plaintext"));
        // 另一密钥不能解密
        AiSecretCipher other = new AiSecretCipher("another-secret");
        assertThrows(IllegalStateException.class, () -> other.decrypt(encrypted));
    }

    @Test
    void apiKeyMaskOnlyKeepsShortPrefixAndSuffix() {
        assertEquals("oc_****90", AiSecretCipher.mask("oc_sk_test_1234567890"));
        assertEquals("****", AiSecretCipher.mask("short"));
        assertEquals("", AiSecretCipher.mask(""));
        assertEquals("", AiSecretCipher.mask(null));
        String masked = AiSecretCipher.mask("sk-1234567890abcdef");
        assertEquals(3 + 4 + 2, masked.length());
        assertTrue(masked.startsWith("sk-"));
        assertTrue(masked.endsWith("ef"));
        assertFalse(masked.contains("123456"));
    }

    @Test
    void credentialDeliveryCipherAlsoFailsFastAndRejectsPlaintext() {
        assertThrows(IllegalStateException.class, () -> new CredentialDeliveryCipher(" "));
        assertThrows(IllegalStateException.class, () -> new CredentialDeliveryCipher(null));
        String env = System.getenv(CredentialDeliveryCipher.ENV_KEY);
        if (env == null || env.isBlank()) {
            assertThrows(IllegalStateException.class, CredentialDeliveryCipher::new);
        } else {
            assertNotNull(new CredentialDeliveryCipher());
        }

        CredentialDeliveryCipher cipher = new CredentialDeliveryCipher("unit-test-secret-delivery");
        String encrypted = cipher.encrypt("Tmp#Pass123");
        assertTrue(encrypted.startsWith("deliver:"));
        assertEquals("Tmp#Pass123", cipher.decrypt(encrypted));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt("Tmp#Pass123"));
    }

    @Test
    void providerUrlPolicyRequiresHttpsExceptLocalhostAndBlocksInternalTargets() throws Exception {
        Map<String, String> hosts = new LinkedHashMap<>();
        hosts.put("opencode.ai", "93.184.216.34");
        hosts.put("private.example", "10.1.2.3");
        hosts.put("loopback.example", "127.0.0.1");
        hosts.put("metadata.example", "169.254.169.254");
        hosts.put("cgnat.example", "100.100.100.200");
        hosts.put("lan.example", "192.168.1.10");
        hosts.put("ula.example", "fc00::1");
        ProviderUrlPolicy policy = new ProviderUrlPolicy(host -> {
            String address = hosts.get(host);
            if (address == null) {
                throw new UnknownHostException(host);
            }
            return new InetAddress[]{InetAddress.getByName(address)};
        });

        assertNull(policy.validate("https://opencode.ai/zen/go/v1"));
        assertNull(policy.validate("http://localhost:8080/v1"));
        assertNull(policy.validate("https://localhost:8443/v1"));
        assertNotNull(policy.validate("http://opencode.ai/zen/go/v1"));
        assertNotNull(policy.validate("https://private.example/v1"));
        assertNotNull(policy.validate("https://loopback.example/v1"));
        assertNotNull(policy.validate("https://metadata.example/v1"));
        assertNotNull(policy.validate("https://cgnat.example/v1"));
        assertNotNull(policy.validate("https://lan.example/v1"));
        assertNotNull(policy.validate("https://ula.example/v1"));
        assertNotNull(policy.validate("https://127.0.0.1/v1"));
        assertNotNull(policy.validate("https://[::1]/v1"));
        assertNotNull(policy.validate("https://unknown.invalid/v1"));
        assertNotNull(policy.validate("ftp://opencode.ai/v1"));
        assertNotNull(policy.validate("https://user:pass@opencode.ai/v1"));
        assertNotNull(policy.validate("https://opencode.ai/v1?x=1"));
        assertNotNull(policy.validate("javascript:alert(1)"));
        assertNotNull(policy.validate("https://opencode.ai/" + "a".repeat(600)));
    }

    @Test
    void extraConfigPolicyAllowsOnlySafeKeysAndHeaders() {
        assertNull(AiExtraConfigPolicy.validate(null));
        assertNull(AiExtraConfigPolicy.validate("{\"thinking\":true,\"reasoningEffort\":\"high\"}"));
        assertNull(AiExtraConfigPolicy.validate(
                "{\"headers\":{\"User-Agent\":\"client/1.0\",\"X-Title\":\"Legal AI\"}}"));
        assertNotNull(AiExtraConfigPolicy.validate("{not-json"));
        assertNotNull(AiExtraConfigPolicy.validate("{\"unknown\":1}"));
        assertNotNull(AiExtraConfigPolicy.validate("{\"thinking\":123}"));
        assertNotNull(AiExtraConfigPolicy.validate(
                "{\"headers\":{\"Authorization\":\"Bearer secret\"}}"));
        assertNotNull(AiExtraConfigPolicy.validate(
                "{\"headers\":{\"Cookie\":\"sid=1\"}}"));
        assertNotNull(AiExtraConfigPolicy.validate(
                "{\"headers\":{\"x-api-key\":\"secret\"}}"));
        assertNotNull(AiExtraConfigPolicy.validate(
                "{\"headers\":{\"user-agent\":\"bad\\r\\ninjected: 1\"}}"));
        assertNotNull(AiExtraConfigPolicy.validate("{\"reasoningEffort\":\"" + "h".repeat(65) + "\"}"));

        Map<String, Object> legacy = Map.of("headers", Map.of(
                "Authorization", "Bearer secret",
                "x-api-key", "secret",
                "User-Agent", "ok/1.0",
                "X-Title", "title"));
        Map<String, String> allowed = AiExtraConfigPolicy.allowedHeaders(legacy);
        assertEquals(Map.of("user-agent", "ok/1.0", "x-title", "title"), allowed);
        assertFalse(allowed.containsKey("authorization"));
    }

    @Test
    void rateLimiterEnforcesConcurrencyAndPerAccountWindow() {
        AiRateLimiter limiter = new AiRateLimiter(2, 1, 1, 1);

        AiRateLimiter.Attempt first = limiter.tryAcquireChat("u1");
        assertTrue(first.allowed());
        assertFalse(limiter.tryAcquireChat("u1").allowed());
        // 其他账号不受影响
        AiRateLimiter.Attempt otherAccount = limiter.tryAcquireChat("u2");
        assertTrue(otherAccount.allowed());
        otherAccount.permit().close();

        first.permit().close();
        first.permit().close(); // 幂等释放
        AiRateLimiter.Attempt second = limiter.tryAcquireChat("u1");
        assertTrue(second.allowed());
        second.permit().close();
        AiRateLimiter.Attempt third = limiter.tryAcquireChat("u1");
        assertFalse(third.allowed());
        assertTrue(third.message().contains("频繁"));

        AiRateLimiter.Attempt test1 = limiter.tryAcquireProviderTest("u1");
        assertTrue(test1.allowed());
        assertFalse(limiter.tryAcquireProviderTest("u1").allowed());
        test1.permit().close();
        AiRateLimiter.Attempt test2 = limiter.tryAcquireProviderTest("u1");
        assertFalse(test2.allowed());
        assertTrue(test2.message().contains("频繁"));
    }
}
