package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.data.entity.TaskWorkflow;
import org.springframework.dao.DataRetrievalFailureException;

/** 任务流程配置的 JSON 编解码；NULL 或未知模板回退为完整流程。 */
final class TaskWorkflowJson {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private TaskWorkflowJson() {
    }

    static String encode(TaskWorkflow workflow) {
        TaskWorkflow value = workflow == null ? TaskWorkflow.full() : workflow.normalized();
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("无法序列化任务流程配置", e);
        }
    }

    static TaskWorkflow decode(String json) {
        if (json == null || json.isBlank()) {
            return TaskWorkflow.full();
        }
        try {
            TaskWorkflow parsed = MAPPER.readValue(json, TaskWorkflow.class);
            // 以模板为准重新推导流程要求，兼容只保存模板和仲裁要求的历史 JSON。
            return TaskWorkflow.preset(parsed.template(), parsed.arbitrationRequired());
        } catch (JsonProcessingException e) {
            throw new DataRetrievalFailureException("无法读取任务流程配置", e);
        }
    }
}
