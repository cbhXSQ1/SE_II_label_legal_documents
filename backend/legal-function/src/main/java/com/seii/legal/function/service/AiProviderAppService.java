package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.AiModels.AiPreference;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.function.dto.ai.AiDtos.PreferenceView;
import com.seii.legal.function.dto.ai.AiDtos.ProviderListView;
import com.seii.legal.function.dto.ai.AiDtos.ProviderView;
import com.seii.legal.function.dto.ai.AiDtos.SavePreferenceCommand;
import com.seii.legal.function.dto.ai.AiDtos.SaveProviderCommand;
import com.seii.legal.function.dto.ai.AiDtos.TestProviderResponse;
import com.seii.legal.function.support.AiExtraConfigPolicy;
import com.seii.legal.function.support.AiRateLimiter;
import com.seii.legal.function.support.AiSecretCipher;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.ProviderUrlPolicy;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.function.support.ai.AiGateway;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 供应商目录：普通用户维护个人供应商，管理员维护全局供应商与全局默认；
 * 个人偏好优先于管理员全局默认，管理员配置不会覆盖个人配置。
 */
@Service
public class AiProviderAppService {
    private static final Logger log = LoggerFactory.getLogger(AiProviderAppService.class);
    private static final int MAX_NAME_CHARS = 128;
    private static final int MAX_MODEL_CHARS = 128;
    private static final int MAX_MODELS = 50;
    private static final int MAX_API_KEY_CHARS = 4096;
    private static final int MAX_PROVIDER_ID_CHARS = 64;

    private final AuthActionTemplate authTemplate;
    private final AiRepository aiRepository;
    private final AiGateway aiGateway;
    private final AiSecretCipher secretCipher;
    private final ProviderUrlPolicy urlPolicy;
    private final AiRateLimiter rateLimiter;

    public AiProviderAppService(
            AuthActionTemplate authTemplate,
            AiRepository aiRepository,
            AiGateway aiGateway,
            AiSecretCipher secretCipher,
            ProviderUrlPolicy urlPolicy,
            AiRateLimiter rateLimiter) {
        this.authTemplate = authTemplate;
        this.aiRepository = aiRepository;
        this.aiGateway = aiGateway;
        this.secretCipher = secretCipher;
        this.urlPolicy = urlPolicy;
        this.rateLimiter = rateLimiter;
    }

    @Transactional(readOnly = true)
    public AppResult<ProviderListView> list(String credential) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String accountId = ctx.user().accountId();
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            List<ProviderView> providers = aiRepository.findProviders(accountId).stream()
                    .map(provider -> view(provider, accountId, admin))
                    .toList();
            PreferenceView preference = preferenceView(accountId);
            String globalDefault = aiRepository.findGlobalDefaultProvider()
                    .map(AiProvider::providerId).orElse(null);
            return AppResult.ok(new ProviderListView(providers, preference, globalDefault));
        });
    }

    @Transactional
    public AppResult<ProviderView> save(String credential, SaveProviderCommand command) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            if (command == null) {
                return AppResult.fail("请填写供应商配置");
            }
            String name = trim(command.name());
            String adapter = trim(command.adapterType()).toUpperCase(Locale.ROOT);
            String baseUrl = trim(command.baseUrl());
            if (name.isEmpty()) return AppResult.fail("请填写供应商名称");
            if (name.length() > MAX_NAME_CHARS) {
                return AppResult.fail("供应商名称不能超过 " + MAX_NAME_CHARS + " 个字符");
            }
            if (!Set.of("DEEPSEEK", "OPENAI_COMPAT", "OPENCODE").contains(adapter)) {
                return AppResult.fail("不支持的供应商协议类型");
            }
            String urlError = urlPolicy.validate(baseUrl);
            if (urlError != null) {
                return AppResult.fail(urlError);
            }
            String rawApiKey = command.apiKey() == null ? "" : command.apiKey().trim();
            if (rawApiKey.length() > MAX_API_KEY_CHARS) {
                return AppResult.fail("API Key 长度不合法");
            }
            String accountId = ctx.user().accountId();
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            LocalDateTime now = TimeFormats.now();
            AiProvider existing = command.providerId() == null || command.providerId().isBlank()
                    ? null : aiRepository.findProvider(command.providerId().trim()).orElse(null);
            if (existing != null) {
                if (existing.global() && !admin) {
                    return AppResult.fail("仅管理员可修改全局 AI 供应商");
                }
                if (!existing.global() && !accountId.equals(existing.ownerAccountId())) {
                    return AppResult.fail("无权修改他人的 AI 供应商");
                }
                // 修改 Base URL 时旧 Key 可能被发往新地址，必须重新提供 Key 完成轮换。
                if (!trim(existing.baseUrl()).equals(baseUrl) && rawApiKey.isEmpty()) {
                    return AppResult.fail("修改 Base URL 时必须重新填写 API Key");
                }
            }
            boolean global = existing != null ? existing.global() : Boolean.TRUE.equals(command.global());
            if (global && !admin) {
                return AppResult.fail("仅管理员可配置全局 AI 供应商");
            }
            boolean keyChanged = !rawApiKey.isEmpty();
            String encrypted = existing == null ? null : existing.apiKeyEncrypted();
            String mask = existing == null ? null : existing.apiKeyMask();
            if (keyChanged) {
                encrypted = secretCipher.encrypt(rawApiKey);
                mask = AiSecretCipher.mask(rawApiKey);
            }
            if (encrypted == null || encrypted.isBlank()) {
                return AppResult.fail("请填写 API Key");
            }
            List<String> models = normalizeModels(command.models());
            if (models.size() > MAX_MODELS) {
                return AppResult.fail("模型列表不能超过 " + MAX_MODELS + " 个");
            }
            for (String model : models) {
                if (model.length() > MAX_MODEL_CHARS) {
                    return AppResult.fail("模型名称不能超过 " + MAX_MODEL_CHARS + " 个字符");
                }
            }
            String defaultModel = trim(command.defaultModel());
            if (defaultModel.isEmpty() && !models.isEmpty()) {
                defaultModel = models.get(0);
            }
            if (defaultModel.isEmpty()) {
                return AppResult.fail("请填写默认模型");
            }
            if (defaultModel.length() > MAX_MODEL_CHARS) {
                return AppResult.fail("默认模型名称不能超过 " + MAX_MODEL_CHARS + " 个字符");
            }
            if (models.isEmpty()) {
                models = new ArrayList<>(List.of(defaultModel));
            }
            boolean enabled = command.enabled() == null || command.enabled();
            boolean globalDefault = global && Boolean.TRUE.equals(command.globalDefault());
            String extra = trim(command.extraConfigJson());
            String extraInput = extra.isEmpty() ? null : extra;
            String extraError = AiExtraConfigPolicy.validate(extraInput);
            if (extraError != null) {
                return AppResult.fail(extraError);
            }
            String providerId = existing == null ? null : existing.providerId();
            if (existing == null) {
                providerId = "aip_" + java.util.UUID.randomUUID().toString().replace("-", "");
                AiProvider created = new AiProvider(providerId, global ? null : accountId, name, adapter,
                        baseUrl, encrypted, mask, models, defaultModel, enabled, globalDefault,
                        extraInput, accountId, now, now);
                if (globalDefault) {
                    aiRepository.clearGlobalDefault(providerId);
                }
                aiRepository.saveProvider(created);
                if (!global && aiRepository.findPreference(accountId).isEmpty()) {
                    aiRepository.savePreference(new AiPreference(accountId, providerId, defaultModel, now));
                }
                log.info("[AI-AUDIT] action=PROVIDER_CREATE actor={} providerId={} scope={} adapter={} baseUrl={}",
                        accountId, providerId, global ? "GLOBAL" : "PERSONAL", adapter, baseUrl);
                log.info("[AI-AUDIT] action=PROVIDER_KEY_UPDATE actor={} providerId={} operation=CREATE",
                        accountId, providerId);
                return AppResult.ok(view(created, accountId, admin));
            }
            if (globalDefault) {
                aiRepository.clearGlobalDefault(providerId);
            }
            AiProvider updated = new AiProvider(providerId, existing.ownerAccountId(), name, adapter,
                    baseUrl, encrypted, mask, models, defaultModel, enabled, globalDefault,
                    extraInput, existing.createdBy(), existing.createdAt(), now);
            aiRepository.updateProvider(updated);
            log.info("[AI-AUDIT] action=PROVIDER_UPDATE actor={} providerId={} scope={} baseUrlChanged={}",
                    accountId, providerId, global ? "GLOBAL" : "PERSONAL",
                    !trim(existing.baseUrl()).equals(baseUrl));
            if (keyChanged) {
                log.info("[AI-AUDIT] action=PROVIDER_KEY_UPDATE actor={} providerId={} operation=UPDATE baseUrlRotated={}",
                        accountId, providerId, !trim(existing.baseUrl()).equals(baseUrl));
            }
            return AppResult.ok(view(updated, accountId, admin));
        });
    }

    @Transactional
    public AppResult<Void> delete(String credential, String providerId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            if (providerId == null || providerId.isBlank() || providerId.trim().length() > MAX_PROVIDER_ID_CHARS) {
                return AppResult.fail("AI 供应商不存在");
            }
            AiProvider provider = aiRepository.findProvider(providerId.trim()).orElse(null);
            if (provider == null) return AppResult.fail("AI 供应商不存在");
            String accountId = ctx.user().accountId();
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            if (provider.global() && !admin) return AppResult.fail("仅管理员可删除全局 AI 供应商");
            if (!provider.global() && !accountId.equals(provider.ownerAccountId())) {
                return AppResult.fail("无权删除他人的 AI 供应商");
            }
            aiRepository.deleteProvider(provider.providerId());
            log.info("[AI-AUDIT] action=PROVIDER_DELETE actor={} providerId={} scope={}",
                    accountId, provider.providerId(), provider.global() ? "GLOBAL" : "PERSONAL");
            return AppResult.ok(null);
        });
    }

    public AppResult<TestProviderResponse> test(String credential, String providerId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String accountId = ctx.user().accountId();
            if (providerId == null || providerId.isBlank() || providerId.trim().length() > MAX_PROVIDER_ID_CHARS) {
                return AppResult.fail("AI 供应商不存在");
            }
            AiProvider provider = aiRepository.findProvider(providerId.trim()).orElse(null);
            if (provider == null) return AppResult.fail("AI 供应商不存在");
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            if (provider.global() ? !admin : !accountId.equals(provider.ownerAccountId())) {
                log.warn("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=false reason=forbidden",
                        accountId, provider.providerId());
                return AppResult.fail("无权测试该 AI 供应商");
            }
            AiRateLimiter.Attempt attempt = rateLimiter.tryAcquireProviderTest(accountId);
            if (!attempt.allowed()) {
                log.warn("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=false reason=rate_limited",
                        accountId, provider.providerId());
                return AppResult.fail(attempt.message());
            }
            try {
                String apiKey;
                try {
                    apiKey = secretCipher.decrypt(provider.apiKeyEncrypted());
                } catch (RuntimeException exception) {
                    log.warn("AI 供应商 API Key 解密失败 providerId={}", provider.providerId(), exception);
                    log.warn("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=false reason=decrypt_failed",
                            accountId, provider.providerId());
                    return AppResult.ok(new TestProviderResponse(false,
                            "API Key 无法解密，请重新保存该供应商的 API Key", List.of()));
                }
                List<String> models = aiGateway.listModels(provider, apiKey);
                log.info("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=true models={}",
                        accountId, provider.providerId(), models.size());
                return AppResult.ok(new TestProviderResponse(true,
                        "连接成功，共发现 " + models.size() + " 个模型", models));
            } catch (BusinessException exception) {
                log.warn("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=false message={}",
                        accountId, provider.providerId(), exception.getMessage());
                return AppResult.ok(new TestProviderResponse(false, exception.getMessage(), List.of()));
            } catch (RuntimeException exception) {
                log.error("AI 供应商测试异常 providerId={} actor={}", provider.providerId(), accountId, exception);
                log.warn("[AI-AUDIT] action=PROVIDER_TEST actor={} providerId={} ok=false reason=unexpected_error",
                        accountId, provider.providerId());
                return AppResult.ok(new TestProviderResponse(false,
                        "连接失败，请检查供应商配置或网络后重试", List.of()));
            } finally {
                attempt.permit().close();
            }
        });
    }

    @Transactional
    public AppResult<PreferenceView> savePreference(String credential, SavePreferenceCommand command) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String accountId = ctx.user().accountId();
            if (command == null || command.providerId() == null || command.providerId().isBlank()) {
                aiRepository.clearPreference(accountId);
                return AppResult.ok(preferenceView(accountId));
            }
            String providerId = command.providerId().trim();
            if (providerId.length() > MAX_PROVIDER_ID_CHARS) {
                return AppResult.fail("AI 供应商不存在或无权使用");
            }
            AiProvider provider = aiRepository.findProvider(providerId).orElse(null);
            if (provider == null || !(provider.global() || accountId.equals(provider.ownerAccountId()))) {
                return AppResult.fail("AI 供应商不存在或无权使用");
            }
            if (!provider.enabled()) {
                return AppResult.fail("该 AI 供应商已停用");
            }
            String model = trim(command.model());
            if (model.isEmpty()) {
                model = provider.defaultModel();
            }
            if (model.isEmpty()) return AppResult.fail("请选择模型");
            if (model.length() > MAX_MODEL_CHARS) {
                return AppResult.fail("模型名称不能超过 " + MAX_MODEL_CHARS + " 个字符");
            }
            aiRepository.savePreference(new AiPreference(accountId, provider.providerId(), model, TimeFormats.now()));
            return AppResult.ok(preferenceView(accountId));
        });
    }

    public Resolved resolveProvider(String accountId) {
        AiPreference preference = aiRepository.findPreference(accountId).orElse(null);
        if (preference != null && preference.providerId() != null) {
            AiProvider preferred = aiRepository.findProvider(preference.providerId()).orElse(null);
            if (preferred != null && preferred.enabled()
                    && (preferred.global() || accountId.equals(preferred.ownerAccountId()))) {
                String model = preference.model() == null || preference.model().isBlank()
                        ? preferred.defaultModel() : preference.model();
                return new Resolved(preferred, decryptKey(preferred), model);
            }
        }
        AiProvider global = aiRepository.findGlobalDefaultProvider().orElse(null);
        if (global != null && global.enabled()) {
            return new Resolved(global, decryptKey(global), global.defaultModel());
        }
        List<AiProvider> accessible = aiRepository.findProviders(accountId);
        for (AiProvider provider : accessible) {
            if (provider.enabled()) {
                return new Resolved(provider, decryptKey(provider), provider.defaultModel());
            }
        }
        throw new BusinessException("尚未配置可用的 AI 供应商，请先在左侧「AI供应商」页面配置");
    }

    private String decryptKey(AiProvider provider) {
        try {
            return secretCipher.decrypt(provider.apiKeyEncrypted());
        } catch (RuntimeException exception) {
            log.warn("AI 供应商 API Key 解密失败 providerId={}", provider.providerId(), exception);
            throw new BusinessException("AI 供应商 API Key 无法解密，请重新保存该供应商的 API Key");
        }
    }

    public record Resolved(AiProvider provider, String apiKey, String model) {
    }

    private PreferenceView preferenceView(String accountId) {
        AiPreference preference = aiRepository.findPreference(accountId).orElse(null);
        Resolved resolved = null;
        try {
            resolved = resolveProvider(accountId);
        } catch (BusinessException ignored) {
            // 未配置或旧密文无法解密时不阻塞列表展示
        }
        return new PreferenceView(
                preference == null ? null : preference.providerId(),
                preference == null ? null : preference.model(),
                resolved == null ? null : resolved.provider().providerId(),
                resolved == null ? null : resolved.provider().name(),
                resolved == null ? null : resolved.model());
    }

    private static ProviderView view(AiProvider provider, String accountId, boolean admin) {
        boolean owned = !provider.global() && accountId.equals(provider.ownerAccountId());
        // 全局供应商的扩展配置仅管理员可见，普通用户返回 null，避免敏感配置泄露。
        String extraConfig = provider.global() && !admin ? null : provider.extraConfigJson();
        return new ProviderView(
                provider.providerId(),
                provider.global() ? "GLOBAL" : "PERSONAL",
                owned,
                provider.name(),
                provider.adapterType(),
                provider.baseUrl(),
                provider.apiKeyMask(),
                provider.apiKeyEncrypted() != null && !provider.apiKeyEncrypted().isBlank(),
                provider.models(),
                provider.defaultModel(),
                provider.enabled(),
                provider.globalDefault(),
                extraConfig,
                provider.createdAt(),
                provider.updatedAt());
    }

    private static List<String> normalizeModels(List<String> models) {
        if (models == null) return List.of();
        Set<String> values = new LinkedHashSet<>();
        for (String model : models) {
            String value = trim(model);
            if (!value.isEmpty()) values.add(value);
        }
        return List.copyOf(values);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
