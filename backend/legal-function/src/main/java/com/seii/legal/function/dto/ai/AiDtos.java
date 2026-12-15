package com.seii.legal.function.dto.ai;

import java.time.LocalDateTime;
import java.util.List;

public final class AiDtos {
    private AiDtos() {
    }

    public record ProviderView(
            String providerId,
            String scope,
            boolean owned,
            String name,
            String adapterType,
            String baseUrl,
            String apiKeyMask,
            boolean hasApiKey,
            List<String> models,
            String defaultModel,
            boolean enabled,
            boolean globalDefault,
            String extraConfigJson,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record SaveProviderCommand(
            String providerId,
            String name,
            String adapterType,
            String baseUrl,
            String apiKey,
            List<String> models,
            String defaultModel,
            Boolean enabled,
            Boolean global,
            Boolean globalDefault,
            String extraConfigJson
    ) {
    }

    public record ProviderListView(
            List<ProviderView> providers,
            PreferenceView preference,
            String globalDefaultProviderId
    ) {
    }

    public record PreferenceView(
            String providerId,
            String model,
            String resolvedProviderId,
            String resolvedProviderName,
            String resolvedModel
    ) {
    }

    public record SavePreferenceCommand(String providerId, String model) {
    }

    public record TestProviderResponse(boolean ok, String message, List<String> models) {
    }

    public record ProviderTestCommand(String providerId) {
    }
}
