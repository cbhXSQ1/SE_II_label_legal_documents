package com.seii.legal.function.support.ai;

import com.seii.legal.data.entity.AiModels.AiProvider;
import java.util.List;
import java.util.Map;

public interface AiGateway {
    record ToolSpec(String name, String description, Map<String, Object> parameters) {
    }

    record ToolCall(String id, String name, String arguments) {
    }

    record ChatMessage(
            String role,
            String content,
            List<ToolCall> toolCalls,
            String toolCallId,
            String reasoningContent
    ) {
        public static ChatMessage system(String content) {
            return new ChatMessage("system", content, List.of(), null, null);
        }

        public static ChatMessage user(String content) {
            return new ChatMessage("user", content, List.of(), null, null);
        }

        public static ChatMessage assistant(String content, List<ToolCall> toolCalls, String reasoningContent) {
            return new ChatMessage("assistant", content, toolCalls == null ? List.of() : toolCalls,
                    null, reasoningContent);
        }

        public static ChatMessage tool(String toolCallId, String content) {
            return new ChatMessage("tool", content, List.of(), toolCallId, null);
        }
    }

    record Completion(
            String content,
            String reasoningContent,
            List<ToolCall> toolCalls,
            String model,
            String usageJson
    ) {
    }

    Completion complete(AiProvider provider, String apiKey, List<ChatMessage> messages, List<ToolSpec> tools);

    List<String> listModels(AiProvider provider, String apiKey);
}
