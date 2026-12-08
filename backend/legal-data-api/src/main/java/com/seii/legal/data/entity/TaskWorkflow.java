package com.seii.legal.data.entity;

import java.util.Locale;

/**
 * 任务流程配置。三种模板固定切分/结构化/图示审查要求，
 * 仲裁要求由任务管理者单独选择；最终确认始终必须执行。
 */
public record TaskWorkflow(
        String template,
        boolean cuttingRequired,
        boolean structuredRequired,
        boolean diagramReviewRequired,
        boolean arbitrationRequired
) {
    public static final String FULL = "FULL";
    public static final String DIRECT_STRUCTURED = "DIRECT_STRUCTURED";
    public static final String LIGHT = "LIGHT";

    /** 默认完整流程：切分 + 结构化 + 图示审查。 */
    public static TaskWorkflow full() {
        return preset(FULL, true);
    }

    /** 根据模板生成流程配置，模板内的流程要求固定，仅仲裁要求可变。 */
    public static TaskWorkflow preset(String template, boolean arbitrationRequired) {
        String value = normalizeTemplate(template);
        return switch (value) {
            case DIRECT_STRUCTURED -> new TaskWorkflow(
                    DIRECT_STRUCTURED, false, true, true, arbitrationRequired);
            case LIGHT -> new TaskWorkflow(LIGHT, true, true, false, arbitrationRequired);
            default -> new TaskWorkflow(FULL, true, true, true, arbitrationRequired);
        };
    }

    /** 将外部输入的模板归一化为已支持的值，未知模板回退为完整流程。 */
    public static String normalizeTemplate(String template) {
        if (template == null || template.isBlank()) {
            return FULL;
        }
        String value = template.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case DIRECT_STRUCTURED -> DIRECT_STRUCTURED;
            case LIGHT -> LIGHT;
            default -> FULL;
        };
    }

    public TaskWorkflow normalized() {
        return preset(template, arbitrationRequired);
    }

    /** 业务上始终需要最终确认，不随模板变化。 */
    public boolean finalConfirmRequired() {
        return true;
    }
}
