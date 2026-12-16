package com.seii.legal.function.support.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.function.support.AiExtraConfigPolicy;
import com.seii.legal.function.support.ProviderUrlPolicy;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * DeepSeek 官方 / OpenAI 兼容 / OpenCode Go 中转统一适配器。
 * OpenCode Go 使用 OpenAI 兼容协议，但需要额外的默认请求头，因此这里做统一兼容层。
 * 安全约束：请求前再次校验 Base URL 且禁止跟随重定向；上游错误正文仅记录服务端日志，不返回前端。
 */
@Component
public class OpenAiCompatibleAiGateway implements AiGateway {
    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAiGateway.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(120);
    private static final Duration MODEL_TIMEOUT = Duration.ofSeconds(20);

    private final ProviderUrlPolicy urlPolicy;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public OpenAiCompatibleAiGateway() {
        this(new ProviderUrlPolicy());
    }

    @Autowired
    public OpenAiCompatibleAiGateway(ProviderUrlPolicy urlPolicy) {
        this.urlPolicy = urlPolicy;
    }

    @Override
    public Completion complete(
            AiProvider provider,
            String apiKey,
            String sessionId,
            List<ChatMessage> messages,
            List<ToolSpec> tools) {
        String urlError = urlPolicy.validate(provider.baseUrl());
        if (urlError != null) {
            throw new BusinessException("供应商 Base URL 不合法：" + urlError);
        }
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
            Map<String, Object> extra = AiExtraConfigPolicy.parse(provider.extraConfigJson());
            applyThinkingConfig(payload, extra);
            HttpRequest request = requestBuilder(
                    endpoint(provider.baseUrl(), "/chat/completions"), provider, apiKey, sessionId)
                    .timeout(CHAT_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                log.warn("AI 上游对话调用失败 providerId={} status={} body={}",
                        provider.providerId(), response.statusCode(), truncateForLog(response.body()));
                throw new BusinessException("AI 模型调用失败（HTTP " + response.statusCode()
                        + "），请稍后重试或联系管理员检查供应商配置");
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
                    String id = call.path("id").asText("");
                    if (id.isBlank()) {
                        id = "call_" + UUID.randomUUID().toString().substring(0, 8);
                    }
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
            log.error("AI 上游对话调用异常 providerId={} baseUrl={}",
                    provider.providerId(), provider.baseUrl(), exception);
            throw new BusinessException("AI 模型调用失败，请检查网络或供应商配置");
        }
    }

    @Override
    public List<String> listModels(AiProvider provider, String apiKey) {
        String urlError = urlPolicy.validate(provider.baseUrl());
        if (urlError != null) {
            throw new BusinessException("供应商 Base URL 不合法：" + urlError);
        }
        try {
            HttpRequest request = requestBuilder(endpoint(provider.baseUrl(), "/models"), provider, apiKey, null)
                    .timeout(MODEL_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                log.warn("AI 上游模型列表调用失败 providerId={} status={} body={}",
                        provider.providerId(), response.statusCode(), truncateForLog(response.body()));
                throw new BusinessException("获取模型列表失败（HTTP " + response.statusCode()
                        + "），请检查供应商配置或稍后重试");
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
            log.error("AI 上游模型列表调用异常 providerId={} baseUrl={}",
                    provider.providerId(), provider.baseUrl(), exception);
            throw new BusinessException("连接 AI 供应商失败，请检查网络或供应商配置");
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

    private HttpRequest.Builder requestBuilder(
            String url, AiProvider provider, String apiKey, String sessionId) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + (apiKey == null ? "" : apiKey))
                .header("Accept", "application/json");
        Map<String, Object> extra = AiExtraConfigPolicy.parse(provider.extraConfigJson());
        Map<String, String> headers = AiExtraConfigPolicy.allowedHeaders(extra);
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
        if ("OPENCODE".equalsIgnoreCase(provider.adapterType())) {
            if (!containsHeader(headers, "user-agent")) {
                builder.header("user-agent", "seii-legal-ai/1.0");
            }
            builder.header("x-opencode-session", stableSessionId(sessionId, provider));
        }
        return builder;
    }

    /**
     * 同一对话/供应商始终得到相同的 session UUID（nameUUIDFromBytes），
     * 以便 OpenCode Go 复用会话路由与 Prompt Cache。
     */
    static String stableSessionId(String sessionId, AiProvider provider) {
        String seed;
        if (sessionId != null && !sessionId.isBlank()) {
            seed = "ai-conversation:" + sessionId.trim();
        } else {
            String providerKey = provider.providerId() != null && !provider.providerId().isBlank()
                    ? provider.providerId() : String.valueOf(provider.baseUrl());
            seed = "ai-provider:" + providerKey;
        }
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static boolean containsHeader(Map<String, String> headers, String name) {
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

    private static String truncateForLog(String value) {
        if (value == null) return "";
        String compact = value.replaceAll("\\s+", " ").trim();
        return compact.length() > 1000 ? compact.substring(0, 1000) + "…" : compact;
    }
}
