package com.seii.legal.function.controller;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.adjudication.DecideCommand;
import com.seii.legal.function.dto.adjudication.DiagramReviewCommand;
import com.seii.legal.function.dto.adjudication.DiagramReviewView;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCommand;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCreated;
import com.seii.legal.function.dto.adjudication.ExpertQuestionView;
import com.seii.legal.function.dto.adjudication.ExpertReplyCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmTaskCommand;
import com.seii.legal.function.dto.adjudication.FinalQuery;
import com.seii.legal.function.dto.adjudication.ReturnToRoundCommand;
import com.seii.legal.function.dto.adjudication.FinalResultView;
import com.seii.legal.function.dto.adjudication.RoundSubmitCommand;
import com.seii.legal.function.dto.adjudication.FinalReadinessView;
import com.seii.legal.function.dto.adjudication.FinalVersionView;
import com.seii.legal.function.dto.adjudication.IntervalConflictList;
import com.seii.legal.function.dto.adjudication.IntervalConflictQuery;
import com.seii.legal.function.dto.adjudication.UnifiedCutCommand;
import com.seii.legal.function.dto.adjudication.UnifiedCutView;
import com.seii.legal.function.service.AdjudicationAppService;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/adjudication")
public class AdjudicationController {

    private final AdjudicationAppService adjudicationAppService;

    public AdjudicationController(AdjudicationAppService adjudicationAppService) {
        this.adjudicationAppService = adjudicationAppService;
    }

    @GetMapping("/interval-conflicts")
    public AppResult<IntervalConflictList> intervalConflicts(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId,
            @RequestParam RoundType round,
            @RequestParam(required = false) String annotatorIds) {
        return adjudicationAppService.intervalConflicts(credential,
                new IntervalConflictQuery(taskId, documentId, round, splitIds(annotatorIds)));
    }

    @GetMapping("/review-diagram")
    public AppResult<com.seii.legal.function.dto.adjudication.ResolvedDiagramView> reviewDiagramData(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId,
            @RequestParam(required = false) RoundType round) {
        return adjudicationAppService.reviewDiagramData(credential, taskId, documentId, round);
    }

    @PostMapping("/arbiter-diagram")
    public AppResult<String> saveArbiterDiagram(
            @RequestHeader("Authorization") String credential,
            @RequestBody com.seii.legal.function.dto.adjudication.SaveArbiterDiagramCommand command) {
        return adjudicationAppService.saveArbiterDiagram(credential, command);
    }

    @GetMapping("/submission-diagrams")
    public AppResult<java.util.List<com.seii.legal.function.dto.adjudication.SubmissionDiagramView>>
            submissionDiagrams(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId,
            @RequestParam RoundType round) {
        return adjudicationAppService.submissionDiagrams(credential, taskId, documentId, round);
    }

    @GetMapping("/resolved-diagram")
    public AppResult<com.seii.legal.function.dto.adjudication.ResolvedDiagramView> resolvedDiagram(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId,
            @RequestParam RoundType round) {
        return adjudicationAppService.resolvedDiagram(credential, taskId, documentId, round);
    }

    private static List<String> splitIds(String annotatorIds) {
        if (annotatorIds == null || annotatorIds.isBlank()) {
            return List.of();
        }
        return Arrays.stream(annotatorIds.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    @PostMapping("/decide")
    public AppResult<Void> decide(
            @RequestHeader("Authorization") String credential,
            @RequestBody DecideCommand command) {
        return adjudicationAppService.decide(credential, command);
    }

    @PostMapping("/round-submit")
    public AppResult<Void> submitRound(
            @RequestHeader("Authorization") String credential,
            @RequestBody RoundSubmitCommand command) {
        return adjudicationAppService.submitRound(credential, command);
    }

    @PostMapping("/return-to-round")
    public AppResult<Void> returnToRound(
            @RequestHeader("Authorization") String credential,
            @RequestBody ReturnToRoundCommand command) {
        return adjudicationAppService.returnToRound(credential, command);
    }

    @PostMapping("/round-return")
    public AppResult<Void> returnRound(
            @RequestHeader("Authorization") String credential,
            @RequestBody com.seii.legal.function.dto.adjudication.RoundReturnCommand command) {
        return adjudicationAppService.returnRoundSubmissions(credential, command);
    }

    @GetMapping("/final-result")
    public AppResult<FinalResultView> finalResult(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId) {
        return adjudicationAppService.finalResult(credential, taskId, documentId);
    }

    @PostMapping("/expert-question")
    public AppResult<ExpertQuestionCreated> expertQuestion(
            @RequestHeader("Authorization") String credential,
            @RequestBody ExpertQuestionCommand command) {
        return adjudicationAppService.askExpert(credential, command);
    }

    @GetMapping("/expert-questions")
    public AppResult<PageResult<ExpertQuestionView>> expertQuestions(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return adjudicationAppService.expertQuestions(credential, status, page, size);
    }

    /** 仲裁员视角：按任务查看本任务全部专家问题与回复。 */
    @GetMapping("/task-expert-questions")
    public AppResult<List<ExpertQuestionView>> taskExpertQuestions(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam(required = false) String status) {
        return adjudicationAppService.expertQuestionsByTask(credential, taskId, status);
    }

    @PostMapping("/expert-reply")
    public AppResult<String> expertReply(
            @RequestHeader("Authorization") String credential,
            @RequestBody ExpertReplyCommand command) {
        return adjudicationAppService.replyExpert(credential, command);
    }

    @PostMapping("/diagram-review")
    public AppResult<Void> diagramReview(
            @RequestHeader("Authorization") String credential,
            @RequestBody DiagramReviewCommand command) {
        return adjudicationAppService.reviewDiagram(credential, command);
    }

    /** 图示审查页读取持久化审查记录。 */
    @GetMapping("/diagram-reviews")
    public AppResult<List<DiagramReviewView>> diagramReviews(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId) {
        return adjudicationAppService.diagramReviews(credential, taskId, documentId);
    }

    @GetMapping("/final")
    public AppResult<FinalVersionView> finalVersion(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId) {
        return adjudicationAppService.finalVersion(credential, new FinalQuery(taskId, documentId));
    }

    @PostMapping("/final-confirm")
    public AppResult<Void> finalConfirm(
            @RequestHeader("Authorization") String credential,
            @RequestBody FinalConfirmCommand command) {
        return adjudicationAppService.finalConfirm(credential, command);
    }

    @GetMapping("/final-readiness")
    public AppResult<FinalReadinessView> finalReadiness(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId) {
        return adjudicationAppService.finalReadiness(credential, taskId);
    }

    @PostMapping("/unified-cut")
    public AppResult<UnifiedCutView> unifiedCut(
            @RequestHeader("Authorization") String credential,
            @RequestBody UnifiedCutCommand command) {
        return adjudicationAppService.unifiedCut(credential, command);
    }

    @PostMapping("/final-confirm-task")
    public AppResult<Void> finalConfirmTask(
            @RequestHeader("Authorization") String credential,
            @RequestBody FinalConfirmTaskCommand command) {
        return adjudicationAppService.finalConfirmTask(credential, command);
    }
}
