package com.seii.legal.function.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AiModels.AiPreference;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.function.dto.ai.AiDtos.ProviderListView;
import com.seii.legal.function.dto.ai.AiDtos.ProviderView;
import com.seii.legal.function.dto.ai.AiDtos.SaveProviderCommand;
import com.seii.legal.function.dto.ai.AiDtos.TestProviderResponse;
import com.seii.legal.function.support.AiRateLimiter;
import com.seii.legal.function.support.AiSecretCipher;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.ProviderUrlPolicy;
import com.seii.legal.function.support.ai.AiGateway;
import com.seii.legal.function.support.ai.AiGateway.Completion;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiProviderAppServiceTest {

    private AuthActionTemplate authTemplate;
    private AiRepository repository;
    private AiGateway gateway;
    private AiSecretCipher cipher;
    private ProviderUrlPolicy urlPolicy;
    private AiRateLimiter rateLimiter;
    private AiProviderAppService service;
    private final Map<String, AiProvider> providers = new LinkedHashMap<>();
    private AuthActionTemplate.AuthContext currentContext;

    @BeforeEach
    void setUp() {
        authTemplate = mock(AuthActionTemplate.class);
        repository = mock(AiRepository.class);
        gateway = mock(AiGateway.class);
        cipher = new AiSecretCipher("unit-test-provider-key");
        urlPolicy = new ProviderUrlPolicy(host -> switch (host) {
            case "opencode.ai", "api.example.com" -> new InetAddress[]{InetAddress.getByName("93.184.216.34")};
            case "internal.example" -> new InetAddress[]{InetAddress.getByName("10.0.0.5")};
            default -> throw new UnknownHostException(host);
        });
        rateLimiter = new AiRateLimiter(20, 2, 1, 1);
        service = new AiProviderAppService(authTemplate, repository, gateway, cipher, urlPolicy, rateLimiter);

        when(authTemplate.executeAuthenticated(anyString(), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Function<AuthActionTemplate.AuthContext, AppResult<?>> action = invocation.getArgument(1);
            return action.apply(currentContext);
        });
        when(repository.findProvider(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(providers.get(invocation.getArgument(0))));
        when(repository.saveProvider(any())).thenAnswer(invocation -> {
            AiProvider provider = invocation.getArgument(0);
            providers.put(provider.providerId(), provider);
            return provider.providerId();
        });
        org.mockito.Mockito.doAnswer(invocation -> {
            AiProvider provider = invocation.getArgument(0);
            providers.put(provider.providerId(), provider);
            return null;
        }).when(repository).updateProvider(any());
        org.mockito.Mockito.doAnswer(invocation -> {
            String providerId = invocation.getArgument(0);
            return providers.remove(providerId) != null;
        }).when(repository).deleteProvider(anyString());
        when(repository.findProviders(anyString())).thenAnswer(invocation ->
                new ArrayList<>(providers.values()));
        when(repository.findPreference(anyString())).thenReturn(Optional.empty());
    }

    private void login(String accountId, IdentityType identity) {
        LoginUser user = new LoginUser(accountId, SystemType.ANNOTATION, identity, "cred",
                LocalDateTime.now().plusHours(1));
        Account account = new Account(accountId, accountId, "pw", accountId, "学院",
                AccountStatus.ENABLED, List.of(new Role(identity.name(), identity.name(), SystemType.ANNOTATION)));
        currentContext = new AuthActionTemplate.AuthContext(user, account, null);
    }

    @Test
    void saveProviderEncryptsKeyValidatesUrlAndShortensMask() {
        login("u1", IdentityType.ANNOTATOR);
        AppResult<ProviderView> created = service.save("cred", new SaveProviderCommand(
                null, "OpenCode Go", "OPENCODE", "https://opencode.ai/zen/go/v1",
                "oc_sk_1234567890", List.of("m1"), "m1", true, false, false,
                "{\"thinking\":true,\"reasoningEffort\":\"high\"}"));

        assertTrue(created.success(), created.message());
        assertNotNull(created.data().providerId());
        AiProvider stored = providers.values().iterator().next();
        assertTrue(stored.apiKeyEncrypted().startsWith("enc:"));
        assertFalse(stored.apiKeyEncrypted().contains("oc_sk_1234567890"));
        assertEquals("oc_****90", stored.apiKeyMask());
        assertEquals("oc_sk_1234567890", cipher.decrypt(stored.apiKeyEncrypted()));
        assertEquals("https://opencode.ai/zen/go/v1", stored.baseUrl());
        assertEquals("oc_****90", created.data().apiKeyMask());
        assertTrue(created.data().owned());
        assertTrue(created.data().hasApiKey());
    }

    @Test
    void saveProviderRejectsInsecureUrlPrivateAddressAndDangerousExtraConfig() {
        login("u1", IdentityType.ANNOTATOR);
        AppResult<ProviderView> http = service.save("cred", command(null,
                "http://api.example.com/v1", "sk-1234567890", null));
        assertFalse(http.success());
        assertTrue(http.message().contains("HTTPS"));

        AppResult<ProviderView> privateHost = service.save("cred", command(null,
                "https://internal.example/v1", "sk-1234567890", null));
        assertFalse(privateHost.success());

        AppResult<ProviderView> loopback = service.save("cred", command(null,
                "https://127.0.0.1/v1", "sk-1234567890", null));
        assertFalse(loopback.success());

        AppResult<ProviderView> badExtra = service.save("cred", command(null,
                "https://opencode.ai/v1", "sk-1234567890",
                "{\"headers\":{\"Authorization\":\"Bearer abc\"}}"));
        assertFalse(badExtra.success());
        assertTrue(badExtra.message().contains("不允许的请求头"));
        assertTrue(providers.isEmpty());

        AppResult<ProviderView> badJson = service.save("cred", command(null,
                "https://opencode.ai/v1", "sk-1234567890", "{bad"));
        assertFalse(badJson.success());
        assertTrue(providers.isEmpty());
    }

    @Test
    void changingBaseUrlRequiresNewApiKeyAndRotatesKey() {
        login("u1", IdentityType.ANNOTATOR);
        AppResult<ProviderView> created = service.save("cred", command(null,
                "https://api.example.com/v1", "sk-old-key-1234", null));
        assertTrue(created.success());
        String providerId = created.data().providerId();
        String oldEncrypted = providers.get(providerId).apiKeyEncrypted();

        AppResult<ProviderView> changeWithoutKey = service.save("cred", new SaveProviderCommand(
                providerId, "供应商", "OPENAI_COMPAT", "https://opencode.ai/zen/go/v1",
                "", List.of("m1"), "m1", true, false, false, null));
        assertFalse(changeWithoutKey.success());
        assertTrue(changeWithoutKey.message().contains("重新填写 API Key"));
        assertEquals(oldEncrypted, providers.get(providerId).apiKeyEncrypted());

        AppResult<ProviderView> sameBaseWithoutKey = service.save("cred", new SaveProviderCommand(
                providerId, "供应商改名", "OPENAI_COMPAT", "https://api.example.com/v1",
                null, List.of("m1", "m2"), "m2", true, false, false, null));
        assertTrue(sameBaseWithoutKey.success(), sameBaseWithoutKey.message());
        assertEquals(oldEncrypted, providers.get(providerId).apiKeyEncrypted());
        assertEquals("m2", providers.get(providerId).defaultModel());

        AppResult<ProviderView> rotated = service.save("cred", new SaveProviderCommand(
                providerId, "供应商", "OPENCODE", "https://opencode.ai/zen/go/v1",
                "sk-new-key-9876", List.of("m1"), "m1", true, false, false, null));
        assertTrue(rotated.success(), rotated.message());
        String newEncrypted = providers.get(providerId).apiKeyEncrypted();
        assertNotEquals(oldEncrypted, newEncrypted);
        assertEquals("sk-new-key-9876", cipher.decrypt(newEncrypted));
        assertEquals("sk-****76", providers.get(providerId).apiKeyMask());
    }

    @Test
    void globalProviderExtraConfigIsHiddenFromOrdinaryUsersButVisibleToAdmin() {
        AiProvider global = new AiProvider("aip_global", null, "全局", "OPENCODE",
                "https://opencode.ai/zen/go/v1", cipher.encrypt("sk-global-1234"), "sk-****34",
                List.of("m1"), "m1", true, true, "{\"thinking\":true}",
                "admin", LocalDateTime.now(), LocalDateTime.now());
        providers.put("aip_global", global);

        login("u1", IdentityType.ANNOTATOR);
        AppResult<ProviderListView> userList = service.list("cred");
        assertTrue(userList.success());
        ProviderView userView = userList.data().providers().get(0);
        assertNull(userView.extraConfigJson());
        assertEquals("sk-****34", userView.apiKeyMask());

        login("admin", IdentityType.ADMIN);
        AppResult<ProviderListView> adminList = service.list("cred");
        ProviderView adminView = adminList.data().providers().get(0);
        assertEquals("{\"thinking\":true}", adminView.extraConfigJson());
    }

    @Test
    void providerTestSanitizesErrorsAndIsRateLimitedPerAccount() {
        login("u1", IdentityType.ANNOTATOR);
        LocalDateTime now = LocalDateTime.now();
        AiProvider provider = new AiProvider("aip_1", "u1", "个人", "OPENCODE",
                "https://opencode.ai/zen/go/v1", cipher.encrypt("sk-12345678"), "sk-****78",
                List.of("m1"), "m1", true, false, null, "u1", now, now);
        providers.put("aip_1", provider);
        when(gateway.listModels(any(), eq("sk-12345678"))).thenReturn(List.of("m1", "m2"));

        AppResult<TestProviderResponse> ok = service.test("cred", "aip_1");
        assertTrue(ok.success());
        assertTrue(ok.data().ok());
        assertEquals(2, ok.data().models().size());

        // 同账号每分钟仅允许 1 次测试
        AppResult<TestProviderResponse> limited = service.test("cred", "aip_1");
        assertFalse(limited.success());
        assertTrue(limited.message().contains("频繁"));

        // 换账号测试上游异常脱敏
        login("u2", IdentityType.ANNOTATOR);
        AiProvider other = new AiProvider("aip_2", "u2", "个人2", "OPENCODE",
                "https://opencode.ai/zen/go/v1", cipher.encrypt("sk-12345678"), "sk-****78",
                List.of("m1"), "m1", true, false, null, "u2", now, now);
        providers.put("aip_2", other);
        when(gateway.listModels(any(), eq("sk-12345678")))
                .thenThrow(new RuntimeException("SECRET_UPSTREAM_DETAIL"));
        AppResult<TestProviderResponse> genericFailure = service.test("cred", "aip_2");
        assertTrue(genericFailure.success());
        assertFalse(genericFailure.data().ok());
        assertFalse(genericFailure.data().message().contains("SECRET_UPSTREAM_DETAIL"));
        assertTrue(genericFailure.data().message().contains("连接失败"));

        // 明文/旧密钥密文不能解密时提示重新保存，不泄露原文
        AiProvider plain = new AiProvider("aip_3", "u2", "个人3", "OPENCODE",
                "https://opencode.ai/zen/go/v1", "sk-plain-legacy-key", "sk-****ey",
                List.of("m1"), "m1", true, false, null, "u2", now, now);
        providers.put("aip_3", plain);
        login("u3", IdentityType.ANNOTATOR);
        providers.put("aip_3", new AiProvider("aip_3", "u3", "个人3", "OPENCODE",
                "https://opencode.ai/zen/go/v1", "sk-plain-legacy-key", "sk-****ey",
                List.of("m1"), "m1", true, false, null, "u3", now, now));
        AppResult<TestProviderResponse> decryptFailure = service.test("cred", "aip_3");
        assertTrue(decryptFailure.success());
        assertFalse(decryptFailure.data().ok());
        assertTrue(decryptFailure.data().message().contains("无法解密"));
        assertFalse(decryptFailure.data().message().contains("sk-plain-legacy-key"));
    }

    @Test
    void providerOperationsWriteServerAuditLogsWithoutSecrets() {
        Logger logger = (Logger) LoggerFactory.getLogger(AiProviderAppService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            login("u1", IdentityType.ANNOTATOR);
            AppResult<ProviderView> created = service.save("cred", command(null,
                    "https://api.example.com/v1", "sk-audit-secret-9999", null));
            assertTrue(created.success(), created.message());
            String providerId = created.data().providerId();
            service.save("cred", new SaveProviderCommand(providerId, "供应商", "OPENAI_COMPAT",
                    "https://api.example.com/v1", "sk-rotated-secret-8888", List.of("m1"), "m1",
                    true, false, false, null));
            when(gateway.listModels(any(), anyString())).thenReturn(List.of("m1"));
            service.test("cred", providerId);
            service.delete("cred", providerId);

            String logs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .reduce("", (left, right) -> left + "\n" + right);
            assertTrue(logs.contains("action=PROVIDER_CREATE"));
            assertTrue(logs.contains("action=PROVIDER_UPDATE"));
            assertTrue(logs.contains("action=PROVIDER_KEY_UPDATE"));
            assertTrue(logs.contains("action=PROVIDER_TEST"));
            assertTrue(logs.contains("action=PROVIDER_DELETE"));
            assertTrue(logs.contains("actor=u1"));
            assertTrue(logs.contains(providerId));
            assertFalse(logs.contains("sk-audit-secret-9999"));
            assertFalse(logs.contains("sk-rotated-secret-8888"));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static SaveProviderCommand command(
            String providerId, String baseUrl, String apiKey, String extraConfig) {
        return new SaveProviderCommand(providerId, "测试供应商", "OPENCODE", baseUrl, apiKey,
                List.of("m1"), "m1", true, false, false, extraConfig);
    }
}
