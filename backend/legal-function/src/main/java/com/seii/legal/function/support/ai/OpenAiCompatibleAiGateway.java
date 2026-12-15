package com.seii.legal.function.support.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.AiModels.AiProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * DeepSeek 官方 / OpenAI 兼容 / OpenCode Go 中转统一适配器。
 * OpenCode Go 使用 OpenAI 兼容协议，但需要额外的默认请求头，因此这里做统一兼容层。
 */
@Component
public class OpenAiCompatibleAiGateway implements AiGateway {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(120);
    private static final Duration MODEL_TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    @Override
    public Completion complete(AiProvider provider, String apiKey, List<ChatMessage> messages, List<ToolSpec> tools) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", provider.defaultModel());
            payload.put("messages", wireMessages(provider, messages));
            if (tools != null && !tools.isEmpty()) {
                List<Map<String, Object>> wireTools = new ArrayList<>();
                for (ToolSpec tool : tools) {
                    Map<String, Object> function = new LinkedHashMap<>();
                    function.put("name", tool.name());
                    function.put("description", tool.description());
                    function.put("parameters", tool.parameters());
                    wireTools.add(Map.of("type", "function", "function", function));
                }
                payload.put("tools", wireTools);
                payload.put("tool_choice", "auto");
            }
            Map<String, Object> extra = parseExtra(provider.extraConfigJson());
            applyThinkingConfig(payload, extra);
            HttpRequest request = requestBuilder(endpoint(provider.baseUrl(), "/chat/completions"), provider, apiKey)
                    .timeout(CHAT_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new BusinessException("AI 模型调用失败（HTTP " + response.statusCode() + "）："
                        + shortError(response.body()));
            }
            JsonNode root = MAPPER.readTree(response.body());
            JsonNode choice = root.path("choices").path(0);
            JsonNode message = choice.path("message");
            String content = message.path("content").isNull() ? null : message.path("content").asText(null);
            String reasoning = message.path("reasoning_content").isTextual()
                    ? message.path("reasoning_content").asText() : null;
            List<ToolCall> toolCalls = new ArrayList<>();
            JsonNode calls = message.path("tool_calls");
            if (calls.isArray()) {
                for (JsonNode call : calls) {
                    JsonNode function = call.path("function");
                    String id = call.path("id").asText("call_" + UUID.randomUUID().toString().substring(0, 8));
                    String arguments = function.path("arguments").isTextual()
                            ? function.path("arguments").asText() : function.path("arguments").toString();
                    toolCalls.add(new ToolCall(id, function.path("name").asText(""), arguments));
                }
            }
            JsonNode usage = root.path("usage");
            return new Completion(content, reasoning, toolCalls,
                    root.path("model").asText(provider.defaultModel()),
                    usage.isMissingNode() || usage.isNull() ? null : MAPPER.writeValueAsString(usage));
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("AI 模型调用失败，请检查供应商配置或网络：" + safeMessage(exception));
        }
    }

    @Override
    public List<String> listModels(AiProvider provider, String apiKey) {
        try {
            HttpRequest request = requestBuilder(endpoint(provider.baseUrl(), "/models"), provider, apiKey)
                    .timeout(MODEL_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new BusinessException("获取模型列表失败（HTTP " + response.statusCode() + "）："
                        + shortError(response.body()));
            }
            JsonNode data = MAPPER.readTree(response.body()).path("data");
            List<String> models = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("");
                    if (!id.isBlank()) {
                        models.add(id);
                    }
                }
            }
            return models;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("连接 AI 供应商失败：" + safeMessage(exception));
        }
    }

    private List<Map<String, Object>> wireMessages(AiProvider provider, List<ChatMessage> messages) {
        List<Map<String, Object>> wire = new ArrayList<>();
        for (ChatMessage message : messages) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("role", message.role());
            if ("assistant".equals(message.role())) {
                if (message.content() != null) {
                    item.put("content", message.content());
                } else {
                    item.put("content", "");
                }
                if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                    List<Map<String, Object>> calls = new ArrayList<>();
                    for (ToolCall call : message.toolCalls()) {
                        calls.add(Map.of(
                                "id", call.id(),
                                "type", "function",
                                "function", Map.of("name", call.name(), "arguments", call.arguments())));
                    }
                    item.put("tool_calls", calls);
                }
                if ("DEEPSEEK".equalsIgnoreCase(provider.adapterType())
                        && message.reasoningContent() != null && !message.reasoningContent().isBlank()) {
                    item.put("reasoning_content", message.reasoningContent());
                }
            } else if ("tool".equals(message.role())) {
                item.put("tool_call_id", message.toolCallId());
                item.put("content", message.content() == null ? "" : message.content());
            } else {
                item.put("content", message.content() == null ? "" : message.content());
            }
            wire.add(item);
        }
        return wire;
    }

    private void applyThinkingConfig(Map<String, Object> payload, Map<String, Object> extra) {
        Object effort = extra.get("reasoningEffort");
        if (effort != null && !String.valueOf(effort).isBlank()) {
            payload.put("reasoning_effort", String.valueOf(effort));
        }
        Object thinking = extra.get("thinking");
        if (thinking instanceof Boolean flag) {
            payload.put("thinking", Map.of("type", flag ? "enabled" : "disabled"));
        } else if (thinking instanceof String text && !text.isBlank()) {
            payload.put("thinking", Map.of("type", text));
        }
    }

    private HttpRequest.Builder requestBuilder(String url, AiProvider provider, String apiKey) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + (apiKey == null ? "" : apiKey))
                .header("Accept", "application/json");
        Map<String, Object> extra = parseExtra(provider.extraConfigJson());
        @SuppressWarnings("unchecked")
        Map<String, Object> headers = extra.get("headers") instanceof Map<?, ?> map
                ? (Map<String, Object>) map : Map.of();
        for (Map.Entry<String, Object> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                builder.header(entry.getKey(), String.valueOf(entry.getValue()));
            }
        }
        if ("OPENCODE".equalsIgnoreCase(provider.adapterType())) {
            if (!containsHeader(headers, "x-opencode-session")) {
                builder.header("x-opencode-session", UUID.randomUUID().toString());
            }
            if (!containsHeader(headers, "user-agent")) {
                builder.header("user-agent", "seii-legal-ai/1.0");
            }
        }
        return builder;
    }

    private static boolean containsHeader(Map<String, Object> headers, String name) {
        return headers.keySet().stream().anyMatch(key -> key != null && key.equalsIgnoreCase(name));
    }

    private static String endpoint(String baseUrl, String suffix) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith(suffix)) {
            return base;
        }
        return base + suffix;
    }

    private static Map<String, Object> parseExtra(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private static String shortError(String body) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return text.length() > 240 ? text.substring(0, 240) : text;
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null ? exception.getClass().getSimpleName() : message;
    }
}
