package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.TaskWorkflow;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskWorkflowJsonTest {

    @Test
    void roundTripsAllTemplatePresets() {
        for (TaskWorkflow workflow : new TaskWorkflow[]{
                TaskWorkflow.preset(TaskWorkflow.FULL, true),
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false),
                TaskWorkflow.preset(TaskWorkflow.LIGHT, true)}) {
            assertEquals(workflow, TaskWorkflowJson.decode(TaskWorkflowJson.encode(workflow)));
        }
    }

    @Test
    void nullOrBlankDecodesAsFullWorkflow() {
        assertEquals(TaskWorkflow.full(), TaskWorkflowJson.decode(null));
        assertEquals(TaskWorkflow.full(), TaskWorkflowJson.decode("  "));
    }

    @Test
    void decodesLegacyJsonWithOnlyTemplateAndArbitration() {
        TaskWorkflow workflow = TaskWorkflowJson.decode(
                "{\"template\":\"DIRECT_STRUCTURED\",\"arbitrationRequired\":false}");

        assertFalse(workflow.cuttingRequired());
        assertTrue(workflow.structuredRequired());
        assertTrue(workflow.diagramReviewRequired());
        assertFalse(workflow.arbitrationRequired());
    }

    @Test
    void ignoresUnknownFieldsAndUnknownTemplateFallsBackToFull() {
        TaskWorkflow workflow = TaskWorkflowJson.decode(
                "{\"template\":\"NO_SUCH_TEMPLATE\",\"arbitrationRequired\":false,\"extra\":1}");

        assertEquals(TaskWorkflow.FULL, workflow.template());
        assertTrue(workflow.cuttingRequired());
        assertFalse(workflow.arbitrationRequired());
    }
}
