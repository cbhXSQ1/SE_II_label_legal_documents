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
import com.seii.legal.function.support.AiSecretCipher;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.function.support.ai.AiGateway;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 供应商目录：普通用户维护个人供应商，管理员维护全局供应商与全局默认；
 * 个人偏好优先于管理员全局默认，管理员配置不会覆盖个人配置。
 */
@Service
public class AiProviderAppService {

    private final AuthActionTemplate authTemplate;
    private final AiRepository aiRepository;
    private final AiGateway aiGateway;

    public AiProviderAppService(
            AuthActionTemplate authTemplate,
            AiRepository aiRepository,
            AiGateway aiGateway) {
        this.authTemplate = authTemplate;
        this.aiRepository = aiRepository;
        this.aiGateway = aiGateway;
    }

    @Transactional(readOnly = true)
    public AppResult<ProviderListView> list(String credential) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String accountId = ctx.user().accountId();
            List<ProviderView> providers = aiRepository.findProviders(accountId).stream()
                    .map(provider -> view(provider, accountId))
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
            String adapter = trim(command.adapterType()).toUpperCase();
            String baseUrl = trim(command.baseUrl());
            if (name.isEmpty()) return AppResult.fail("请填写供应商名称");
            if (!Set.of("DEEPSEEK", "OPENAI_COMPAT", "OPENCODE").contains(adapter)) {
                return AppResult.fail("不支持的供应商协议类型");
            }
            if (baseUrl.isEmpty() || (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://"))) {
                return AppResult.fail("请填写合法的 Base URL");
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
            }
            boolean global = existing != null ? existing.global() : Boolean.TRUE.equals(command.global());
            if (global && !admin) {
                return AppResult.fail("仅管理员可配置全局 AI 供应商");
            }
            String encrypted = existing == null ? null : existing.apiKeyEncrypted();
            String mask = existing == null ? null : existing.apiKeyMask();
            if (command.apiKey() != null && !command.apiKey().isBlank()) {
                encrypted = AiSecretCipher.encrypt(command.apiKey().trim());
                mask = AiSecretCipher.mask(command.apiKey().trim());
            }
            if (encrypted == null || encrypted.isBlank()) {
                return AppResult.fail("请填写 API Key");
            }
            List<String> models = normalizeModels(command.models());
            String defaultModel = trim(command.defaultModel());
            if (defaultModel.isEmpty() && !models.isEmpty()) {
                defaultModel = models.get(0);
            }
            if (defaultModel.isEmpty()) {
                return AppResult.fail("请填写默认模型");
            }
            if (models.isEmpty()) {
                models = new ArrayList<>(List.of(defaultModel));
            }
            boolean enabled = command.enabled() == null || command.enabled();
            boolean globalDefault = global && Boolean.TRUE.equals(command.globalDefault());
            String extra = trim(command.extraConfigJson());
            String providerId = existing == null ? null : existing.providerId();
            if (existing == null) {
                providerId = "aip_" + java.util.UUID.randomUUID().toString().replace("-", "");
                AiProvider created = new AiProvider(providerId, global ? null : accountId, name, adapter,
                        baseUrl, encrypted, mask, models, defaultModel, enabled, globalDefault,
                        extra.isEmpty() ? null : extra, accountId, now, now);
                if (globalDefault) {
                    aiRepository.clearGlobalDefault(providerId);
                }
                aiRepository.saveProvider(created);
                if (!global && aiRepository.findPreference(accountId).isEmpty()) {
                    aiRepository.savePreference(new AiPreference(accountId, providerId, defaultModel, now));
                }
                return AppResult.ok(view(created, accountId));
            }
            if (globalDefault) {
                aiRepository.clearGlobalDefault(providerId);
            }
            AiProvider updated = new AiProvider(providerId, existing.ownerAccountId(), name, adapter,
                    baseUrl, encrypted, mask, models, defaultModel, enabled, globalDefault,
                    extra.isEmpty() ? null : extra, existing.createdBy(), existing.createdAt(), now);
            aiRepository.updateProvider(updated);
            return AppResult.ok(view(updated, accountId));
        });
    }

    @Transactional
    public AppResult<Void> delete(String credential, String providerId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            AiProvider provider = providerId == null ? null : aiRepository.findProvider(providerId).orElse(null);
            if (provider == null) return AppResult.fail("AI 供应商不存在");
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            if (provider.global() && !admin) return AppResult.fail("仅管理员可删除全局 AI 供应商");
            if (!provider.global() && !ctx.user().accountId().equals(provider.ownerAccountId())) {
                return AppResult.fail("无权删除他人的 AI 供应商");
            }
            aiRepository.deleteProvider(provider.providerId());
            return AppResult.ok(null);
        });
    }

    @Transactional
    public AppResult<TestProviderResponse> test(String credential, String providerId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            AiProvider provider = providerId == null ? null : aiRepository.findProvider(providerId).orElse(null);
            if (provider == null) return AppResult.fail("AI 供应商不存在");
            String accountId = ctx.user().accountId();
            boolean admin = ctx.user().identity() == IdentityType.ADMIN;
            if (provider.global() ? !admin : !accountId.equals(provider.ownerAccountId())) {
                return AppResult.fail("无权测试该 AI 供应商");
            }
            try {
                List<String> models = aiGateway.listModels(provider, AiSecretCipher.decrypt(provider.apiKeyEncrypted()));
                return AppResult.ok(new TestProviderResponse(true,
                        "连接成功，共发现 " + models.size() + " 个模型", models));
            } catch (BusinessException exception) {
                return AppResult.ok(new TestProviderResponse(false, exception.getMessage(), List.of()));
            } catch (RuntimeException exception) {
                return AppResult.ok(new TestProviderResponse(false, "连接失败：" + exception.getMessage(), List.of()));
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
            AiProvider provider = aiRepository.findProvider(command.providerId().trim()).orElse(null);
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
            aiRepository.savePreference(new AiPreference(accountId, provider.providerId(), model, TimeFormats.now()));
            return AppResult.ok(preferenceView(accountId));
        });
    }

    public Resolved resolveProvider(String accountId) {
        LocalDateTime now = TimeFormats.now();
        AiPreference preference = aiRepository.findPreference(accountId).orElse(null);
        if (preference != null && preference.providerId() != null) {
            AiProvider preferred = aiRepository.findProvider(preference.providerId()).orElse(null);
            if (preferred != null && preferred.enabled()
                    && (preferred.global() || accountId.equals(preferred.ownerAccountId()))) {
                String model = preference.model() == null || preference.model().isBlank()
                        ? preferred.defaultModel() : preference.model();
                return new Resolved(preferred, AiSecretCipher.decrypt(preferred.apiKeyEncrypted()), model);
            }
        }
        AiProvider global = aiRepository.findGlobalDefaultProvider().orElse(null);
        if (global != null && global.enabled()) {
            return new Resolved(global, AiSecretCipher.decrypt(global.apiKeyEncrypted()), global.defaultModel());
        }
        List<AiProvider> accessible = aiRepository.findProviders(accountId);
        for (AiProvider provider : accessible) {
            if (provider.enabled()) {
                return new Resolved(provider, AiSecretCipher.decrypt(provider.apiKeyEncrypted()),
                        provider.defaultModel());
            }
        }
        throw new BusinessException("尚未配置可用的 AI 供应商，请先在左侧「AI供应商」页面配置");
    }

    public record Resolved(AiProvider provider, String apiKey, String model) {
    }

    private PreferenceView preferenceView(String accountId) {
        AiPreference preference = aiRepository.findPreference(accountId).orElse(null);
        Resolved resolved = null;
        try {
            resolved = resolveProvider(accountId);
        } catch (BusinessException ignored) {
            // 未配置时不报错
        }
        return new PreferenceView(
                preference == null ? null : preference.providerId(),
                preference == null ? null : preference.model(),
                resolved == null ? null : resolved.provider().providerId(),
                resolved == null ? null : resolved.provider().name(),
                resolved == null ? null : resolved.model());
    }

    private static ProviderView view(AiProvider provider, String accountId) {
        boolean owned = provider.global() ? false : accountId.equals(provider.ownerAccountId());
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
                provider.extraConfigJson(),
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
