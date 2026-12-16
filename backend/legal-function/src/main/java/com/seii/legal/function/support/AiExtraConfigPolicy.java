package com.seii.legal.function.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * AI 供应商 extraConfigJson 白名单策略。
 * 仅允许 thinking / reasoningEffort / headers 三个顶层配置，headers 仅允许少量非敏感自定义头；
 * 禁止 Authorization、Cookie、x-api-key 等敏感请求头明文落库与透传。
 */
public final class AiExtraConfigPolicy {
    public static final int MAX_EXTRA_CONFIG_CHARS = 10_000;
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Set<String> ALLOWED_KEYS = Set.of("thinking", "reasoningEffort", "headers");
    private static final Set<String> ALLOWED_HEADERS = Set.of(
            "user-agent", "accept-language", "http-referer", "x-title", "x-request-id");
    private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9-]{1,64}");
    private static final int MAX_HEADERS = 20;
    private static final int MAX_HEADER_VALUE_CHARS = 512;

    private AiExtraConfigPolicy() {
    }

    /** 校验通过返回 null，否则返回中文错误信息。 */
    public static String validate(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        if (json.length() > MAX_EXTRA_CONFIG_CHARS) {
            return "扩展配置长度不能超过 " + MAX_EXTRA_CONFIG_CHARS + " 个字符";
        }
        Map<String, Object> config;
        try {
            config = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception exception) {
            return "扩展配置不是合法的 JSON 对象";
        }
        if (config == null) {
            return "扩展配置必须是 JSON 对象";
        }
        for (String key : config.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                return "扩展配置仅支持 thinking、reasoningEffort、headers";
            }
        }
        Object reasoningEffort = config.get("reasoningEffort");
        if (reasoningEffort != null) {
            if (!(reasoningEffort instanceof String text)) {
                return "reasoningEffort 必须是字符串";
            }
            if (text.trim().length() > 64) {
                return "reasoningEffort 长度不能超过 64 个字符";
            }
        }
        Object thinking = config.get("thinking");
        if (thinking != null) {
            if (thinking instanceof String text) {
                if (text.trim().length() > 32) {
                    return "thinking 长度不能超过 32 个字符";
                }
            } else if (!(thinking instanceof Boolean)) {
                return "thinking 仅支持布尔值或字符串";
            }
        }
        Object headers = config.get("headers");
        if (headers != null) {
            if (!(headers instanceof Map<?, ?> headerMap)) {
                return "headers 必须是 JSON 对象";
            }
            if (headerMap.size() > MAX_HEADERS) {
                return "扩展请求头数量不能超过 " + MAX_HEADERS + " 个";
            }
            for (Map.Entry<?, ?> entry : headerMap.entrySet()) {
                if (!(entry.getKey() instanceof String rawName) || !HEADER_NAME.matcher(rawName).matches()) {
                    return "扩展配置包含非法的请求头名称";
                }
                String name = rawName.toLowerCase(Locale.ROOT);
                if (!ALLOWED_HEADERS.contains(name)) {
                    return "扩展配置包含不允许的请求头：" + rawName
                            + "（禁止 Authorization、Cookie、x-api-key 等敏感请求头）";
                }
                Object value = entry.getValue();
                if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                    return "扩展请求头 " + rawName + " 的值必须是字符串或数字";
                }
                String text = String.valueOf(value);
                if (text.length() > MAX_HEADER_VALUE_CHARS) {
                    return "扩展请求头 " + rawName + " 的值过长";
                }
                if (text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
                    return "扩展请求头 " + rawName + " 的值包含非法字符";
                }
            }
        }
        return null;
    }

    /** 解析后仅返回白名单内、格式合法的 headers，供网关防御历史遗留数据。 */
    public static Map<String, String> allowedHeaders(Map<String, Object> extra) {
        Map<String, String> result = new LinkedHashMap<>();
        if (extra == null) {
            return result;
        }
        Object headers = extra.get("headers");
        if (!(headers instanceof Map<?, ?> headerMap)) {
            return result;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (Map.Entry<?, ?> entry : headerMap.entrySet()) {
            if (!(entry.getKey() instanceof String rawName) || !HEADER_NAME.matcher(rawName).matches()) {
                continue;
            }
            String lower = rawName.toLowerCase(Locale.ROOT);
            if (!ALLOWED_HEADERS.contains(lower) || !seen.add(lower)) {
                continue;
            }
            Object value = entry.getValue();
            if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                continue;
            }
            String text = String.valueOf(value);
            if (text.length() > MAX_HEADER_VALUE_CHARS
                    || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
                continue;
            }
            result.put(lower, text);
        }
        return result;
    }

    public static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
            return parsed == null ? Map.of() : parsed;
        } catch (Exception exception) {
            return Map.of();
        }
    }
}
