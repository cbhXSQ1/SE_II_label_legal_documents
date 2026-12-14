package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultTaskRuleTest {

    private final DefaultTaskRule rule = new DefaultTaskRule();

    @Test
    void publishAndWithdrawTransitions() {
        assertTransition(TaskStatus.PUBLISHED, TaskStatus.DRAFT, TaskRule.TaskAction.PUBLISH);
        assertTransition(TaskStatus.PUBLISHED, TaskStatus.WITHDRAWN, TaskRule.TaskAction.PUBLISH);
        assertTransition(TaskStatus.WITHDRAWN, TaskStatus.PUBLISHED, TaskRule.TaskAction.WITHDRAW);
        assertTransition(TaskStatus.PUBLISHED, TaskStatus.PUBLISHED, TaskRule.TaskAction.UPDATE);
        assertTransition(TaskStatus.DRAFT, TaskStatus.DRAFT, TaskRule.TaskAction.UPDATE);
        assertTransition(TaskStatus.DRAFT, null, TaskRule.TaskAction.CREATE);
        assertEquals(TaskStatus.DRAFT, rule.nextStatus(TaskStatus.CONFIRMED, TaskRule.TaskAction.CREATE));
    }

    @Test
    void roundTransitions() {
        assertTransition(TaskStatus.CUTTING_PENDING, TaskStatus.PUBLISHED, TaskRule.TaskAction.SUBMIT);
        assertTransition(TaskStatus.STRUCTURED_PENDING, TaskStatus.CUTTING_CONFIRMED,
                TaskRule.TaskAction.SUBMIT);
        assertTransition(TaskStatus.CUTTING_CONFIRMED, TaskStatus.CUTTING_PENDING,
                TaskRule.TaskAction.DECIDE);
        assertTransition(TaskStatus.CONFIRMED, TaskStatus.STRUCTURED_PENDING,
                TaskRule.TaskAction.CONFIRM);
        assertTransition(TaskStatus.CUTTING_CONFIRMED, TaskStatus.CUTTING_PENDING,
                TaskRule.TaskAction.CONFIRM);
        assertTransition(TaskStatus.REOPENED, TaskStatus.CUTTING_PENDING, TaskRule.TaskAction.RETURN);
        assertTransition(TaskStatus.REOPENED, TaskStatus.STRUCTURED_PENDING, TaskRule.TaskAction.RETURN);
        assertTransition(TaskStatus.REOPENED, TaskStatus.CUTTING_PENDING, TaskRule.TaskAction.REOPEN);
        assertTransition(TaskStatus.REOPENED, TaskStatus.CUTTING_CONFIRMED, TaskRule.TaskAction.REOPEN);
        assertTransition(TaskStatus.REOPENED, TaskStatus.STRUCTURED_PENDING, TaskRule.TaskAction.REOPEN);
        assertEquals(TaskStatus.CUTTING_PENDING,
                rule.submitStatus(TaskStatus.REOPENED, RoundType.CUTTING));
        assertEquals(TaskStatus.STRUCTURED_PENDING,
                rule.submitStatus(TaskStatus.REOPENED, RoundType.STRUCTURED));
        assertEquals(TaskStatus.STRUCTURED_PENDING,
                rule.submitStatus(TaskStatus.STRUCTURED_PENDING, RoundType.STRUCTURED));
        assertNull(rule.submitStatus(TaskStatus.CONFIRMED, RoundType.STRUCTURED));
        assertTransition(TaskStatus.WITHDRAWN, TaskStatus.WITHDRAWN, TaskRule.TaskAction.UPDATE);
    }

    @Test
    void illegalTransitionsReturnNull() {
        assertNull(rule.nextStatus(TaskStatus.DRAFT, TaskRule.TaskAction.WITHDRAW));
        assertNull(rule.nextStatus(TaskStatus.CONFIRMED, TaskRule.TaskAction.CONFIRM));
        assertNull(rule.nextStatus(TaskStatus.CONFIRMED, TaskRule.TaskAction.REOPEN));
        assertNull(rule.nextStatus(TaskStatus.PUBLISHED, TaskRule.TaskAction.RETURN));
        assertNull(rule.nextStatus(TaskStatus.CUTTING_PENDING, TaskRule.TaskAction.PUBLISH));
        assertNull(rule.nextStatus(TaskStatus.DRAFT, null));
        assertNull(rule.nextStatus(null, TaskRule.TaskAction.PUBLISH));
    }

    @Test
    void parseCaseInfoReadsCaseNoCourtDateCauseAndResultType() {
        String text = "江苏省南京市鼓楼区人民法院\n民事判决书\n(2023)苏0106民初18909号\n"
                + "案由：劳务合同纠纷\n本院认为，合同依法成立并生效。\n"
                + "二〇二三年十二月二十八日\n判决如下：驳回上诉，维持原判。";

        CaseInfo info = rule.parseCaseInfo(text, "原始判决书");

        assertEquals("(2023)苏0106民初18909号", info.caseNo());
        assertEquals("江苏省南京市鼓楼区人民法院", info.court());
        assertEquals("二〇二三年十二月二十八日", info.date());
        assertEquals("劳务合同纠纷", info.cause());
        assertEquals("判决", info.resultType());
        assertTrue(rule.checkCaseInfo("原始判决书", info).isEmpty());
    }

    @Test
    void parseCaseInfoLeavesUnknownFieldsBlank() {
        CaseInfo info = rule.parseCaseInfo("无可用信息", "指导性案例");

        assertNull(info.caseNo());
        assertNull(info.court());
        assertNull(info.date());
        assertNull(info.cause());
        assertNull(info.resultType());
        assertFalse(rule.checkCaseInfo("指导性案例", info).isEmpty());
    }

    @Test
    void locateReasoningFindsOriginalJudgmentSection() {
        String text = "前言。本院认为，合同有效。判决如下：驳回。";
        TaskRule.TextRange range = rule.locateReasoning(text, "原始判决书");

        assertEquals(text.indexOf("本院认为"), range.start());
        assertEquals(text.indexOf("判决如下"), range.end());
        assertEquals("本院认为，合同有效。", text.substring(range.start(), range.end()));
        assertNull(rule.locateReasoning("没有理由", "原始判决书"));
        assertNull(rule.locateReasoning(null, "原始判决书"));
    }

    @Test
    void locateReasoningFindsGuidingCaseSection() {
        String text = "裁判理由：合同依法成立。裁判要点：合同效力。";
        TaskRule.TextRange range = rule.locateReasoning(text, "指导性案例");

        assertEquals(text.indexOf("裁判理由"), range.start());
        assertEquals(text.indexOf("裁判要点"), range.end());
        assertEquals("裁判理由：合同依法成立。", text.substring(range.start(), range.end()));
    }

    @Test
    void checkPublishReportsMissingItems() {
        AnnotationTask valid = new AnnotationTask("t1", SystemType.ANNOTATION, "name", "desc",
                LocalDateTime.now().plusDays(1), "v1", List.of("doc-1"), List.of("a", "b"),
                "arbiter", TaskStatus.DRAFT, true, "publisher", null, null);
        assertTrue(rule.checkPublish(valid).isEmpty());

        AnnotationTask empty = new AnnotationTask(null, null, null, null, null, null,
                List.of(), List.of("a"), null, TaskStatus.DRAFT, false, null, null, null);
        assertEquals(List.of("指南版本", "文书", "标注员", "仲裁员", "截止时间"),
                rule.checkPublish(empty));

        AnnotationTask expired = new AnnotationTask("t1", SystemType.ANNOTATION, "name", "desc",
                LocalDateTime.now().minusMinutes(1), "v1", List.of("doc-1"), List.of("a", "b"),
                "arbiter", TaskStatus.DRAFT, true, "publisher", null, null);
        assertEquals(List.of("截止时间"), rule.checkPublish(expired));
    }

    @Test
    void workflowTemplatesDrivePublishChecksAndStatus() {
        TaskWorkflow full = TaskWorkflow.preset(TaskWorkflow.FULL, true);
        TaskWorkflow direct = TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false);
        TaskWorkflow light = TaskWorkflow.preset(TaskWorkflow.LIGHT, false);

        assertTrue(full.cuttingRequired());
        assertTrue(full.diagramReviewRequired());
        assertFalse(direct.cuttingRequired());
        assertTrue(direct.diagramReviewRequired());
        assertTrue(light.cuttingRequired());
        assertFalse(light.diagramReviewRequired());
        assertTrue(full.finalConfirmRequired());
        assertTrue(TaskWorkflow.full().structuredRequired());

        assertEquals(TaskStatus.PUBLISHED, rule.publishStatus(full));
        assertEquals(TaskStatus.PUBLISHED, rule.publishStatus(light));
        assertEquals(TaskStatus.CUTTING_CONFIRMED, rule.publishStatus(direct));
    }

    @Test
    void checkPublishUsesArbitrationRequirementForAnnotatorMinimum() {
        AnnotationTask oneAnnotatorNoArbitration = new AnnotationTask("t1", SystemType.ANNOTATION,
                "name", "desc", LocalDateTime.now().plusDays(1), "v1", List.of("doc-1"),
                List.of("a"), "arbiter", TaskStatus.DRAFT, true, "publisher", null, null,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false));

        assertTrue(rule.checkPublish(oneAnnotatorNoArbitration).isEmpty());

        AnnotationTask oneAnnotatorWithArbitration = new AnnotationTask("t1", SystemType.ANNOTATION,
                "name", "desc", LocalDateTime.now().plusDays(1), "v1", List.of("doc-1"),
                List.of("a"), "arbiter", TaskStatus.DRAFT, true, "publisher", null, null,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true));

        assertEquals(List.of("标注员"), rule.checkPublish(oneAnnotatorWithArbitration));
    }

    @Test
    void annotatorMinimumDependsOnArbitrationFlag() {
        assertTrue(rule.hasEnoughAnnotators(List.of("a"), false));
        assertFalse(rule.hasEnoughAnnotators(List.of("a"), true));
        assertTrue(rule.hasEnoughAnnotators(List.of("a", "b"), true));
        assertFalse(rule.hasEnoughAnnotators(List.of(), false));
        assertFalse(rule.hasEnoughAnnotators(null, false));
    }

    @Test
    void legacyTaskWithoutWorkflowDefaultsToFull() {
        AnnotationTask legacy = new AnnotationTask("t1", SystemType.ANNOTATION, "name", "desc",
                LocalDateTime.now().plusDays(1), "v1", List.of("doc-1"), List.of("a", "b"),
                "arbiter", TaskStatus.DRAFT, true, "publisher", null, null);

        assertEquals(TaskWorkflow.full(), legacy.workflow());
    }

    @Test
    void annotatorArbiterAndDeadlineChecks() {
        assertTrue(rule.hasEnoughAnnotators(List.of("a", "b")));
        assertTrue(rule.hasEnoughAnnotators(List.of("a", "b", "a")));
        assertFalse(rule.hasEnoughAnnotators(List.of("a", "a")));
        assertFalse(rule.hasEnoughAnnotators(List.of("a", " ")));
        assertFalse(rule.hasEnoughAnnotators(null));

        assertTrue(rule.hasSingleArbiter("arbiter"));
        assertFalse(rule.hasSingleArbiter(" "));
        assertFalse(rule.hasSingleArbiter(null));

        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);
        assertTrue(rule.canSubmit(now.plusHours(1), now));
        assertTrue(rule.canSubmit(now, now));
        assertFalse(rule.canSubmit(now.minusHours(1), now));
        assertTrue(rule.canSubmit(null, now));
    }

    @Test
    void progressCountsSubmissionsAndConflicts() {
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);
        List<Submission> submissions = List.of(
                submission("s1", "a", "content-a", SubmissionStatus.SUBMITTED, now),
                submission("s2", "b", "content-b", SubmissionStatus.LOCKED, now.plusMinutes(1)));

        TaskProgress progress = rule.progress("t1", submissions);

        assertEquals(2, progress.expectedCount());
        assertEquals(2, progress.submittedCount());
        assertEquals(0, progress.unsubmittedCount());
        assertEquals(1, progress.conflictCount());
        assertEquals(1, progress.confirmedCount());
        assertEquals(0.0, progress.averageScore());

        TaskProgress empty = rule.progress("t1", List.of());
        assertEquals(new TaskProgress(0, 0, 0, 0, 0, 0.0), empty);
    }

    private void assertTransition(TaskStatus expected, TaskStatus current, TaskRule.TaskAction action) {
        assertEquals(expected, rule.nextStatus(current, action));
    }

    private static Submission submission(
            String id, String annotatorId, String content, SubmissionStatus status, LocalDateTime at) {
        return new Submission(id, "t1", "doc-1", RoundType.CUTTING, "round-1", annotatorId, at,
                "v1", content, status, null);
    }
}
