package com.seii.legal.function.dto.analytics;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 分析中心视图模型：教学分析、标注质量分析与标注员个人反馈。
 *
 * <p>所有集合字段在无数据时返回空数组，数值字段返回 0，可空字段返回 null，
 * 前端可直接渲染而无需额外判空。</p>
 */
public final class AnalyticsViews {

    private AnalyticsViews() {
    }

    // ---------------------------------------------------------------------
    // 教学分析
    // ---------------------------------------------------------------------

    public record TeachingAnalyticsView(
            String classId,
            String className,
            int threshold,
            String selectedStudentId,
            TeachingOverview overview,
            List<QuestionTypeStat> byQuestionType,
            List<KnowledgePointStat> byKnowledgePoint,
            Heatmap heatmap,
            List<KnowledgeTrend> trends,
            List<StudentAnalytics> students,
            List<Recommendation> recommendations,
            List<ErrorTypeCount> errorDistribution
    ) {
    }

    public record TeachingOverview(
            int studentCount,
            int exerciseCount,
            int submittedCount,
            double completionRate,
            Double averageScore,
            int weakPointCount,
            int weakStudentCount
    ) {
    }

    public record QuestionTypeStat(
            String type,
            String label,
            int answerCount,
            double averageScore,
            double scoreRate
    ) {
    }

    public record KnowledgePointStat(
            String pointId,
            String pointName,
            double classMastery,
            int attemptCount,
            int weakStudentCount,
            String trend,
            double trendDelta
    ) {
    }

    public record Heatmap(
            List<PointRef> points,
            List<HeatmapStudent> students
    ) {
    }

    public record PointRef(String pointId, String pointName) {
    }

    public record HeatmapStudent(
            String studentId,
            String name,
            List<HeatmapCell> masteries
    ) {
    }

    public record HeatmapCell(
            String pointId,
            double mastery,
            int attemptCount
    ) {
    }

    public record KnowledgeTrend(
            String pointId,
            String pointName,
            List<TrendPoint> series
    ) {
    }

    public record TrendPoint(String label, double mastery) {
    }

    public record StudentAnalytics(
            String studentId,
            String name,
            Double averageScore,
            String completion,
            List<String> weakPointIds,
            List<String> weakPointNames
    ) {
    }

    public record Recommendation(
            String questionId,
            String stem,
            String type,
            String difficulty,
            List<String> pointIds,
            List<String> pointNames,
            String reason,
            List<String> reasonCodes,
            Double mastery
    ) {
    }

    public record ErrorTypeCount(String label, int count) {
    }

    // ---------------------------------------------------------------------
    // 标注质量分析
    // ---------------------------------------------------------------------

    public record AnnotationAnalyticsView(
            String generatedAt,
            AnnotationOverview overview,
            AiUsage aiUsage,
            AgreementView agreement,
            List<ConflictTypeCount> conflictTypes,
            List<RelationTypeCount> relationTypes,
            GraphMetrics graphMetrics,
            List<ReviewPriority> reviewPriorities,
            List<AnnotatorProfile> annotators
    ) {
    }

    public record AnnotationOverview(
            int taskCount,
            int documentCount,
            int annotatorCount,
            int submissionCount,
            int aiActionCount,
            int conflictCount,
            int resolvedConflictCount,
            int reviewPriorityCount
    ) {
    }

    public record AiUsage(
            boolean available,
            int totalActions,
            List<AiActionStat> byAction,
            List<AiAnnotatorStat> byAnnotator,
            String note
    ) {
    }

    public record AiActionStat(
            String action,
            String label,
            int count,
            int annotatorCount
    ) {
    }

    public record AiAnnotatorStat(
            String annotatorId,
            String name,
            int count
    ) {
    }

    public record AgreementView(
            double averageAgreement,
            List<StageAgreement> byStage
    ) {
    }

    public record StageAgreement(
            String stage,
            String label,
            double agreement,
            int conflictCount
    ) {
    }

    public record ConflictTypeCount(
            String type,
            String label,
            int count
    ) {
    }

    public record RelationTypeCount(
            String type,
            String label,
            int count
    ) {
    }

    public record GraphMetrics(
            int submissionCount,
            double avgNodes,
            double avgRelations,
            double avgEdges,
            int isolatedNodes,
            int maxChainDepth,
            double density,
            double supportRatio,
            double attackRatio,
            double combinationRatio,
            double otherRatio
    ) {
    }

    public record ReviewPriority(
            String taskId,
            String taskName,
            String documentId,
            String documentTitle,
            String riskLevel,
            int pendingConflicts,
            double averageAgreement,
            List<String> reasons
    ) {
    }

    public record AnnotatorProfile(
            String annotatorId,
            String name,
            int submissionCount,
            int aiActionCount,
            int relationCount,
            Double averageAgreement
    ) {
    }

    // ---------------------------------------------------------------------
    // 标注员个人反馈
    // ---------------------------------------------------------------------

    public record AnnotatorFeedbackView(
            String annotatorId,
            String name,
            AnnotatorFeedbackOverview overview,
            List<FeedbackAiAction> aiByAction,
            List<RelationTypeCount> relationTypes,
            List<FeedbackHint> feedbackHints,
            List<RecentSubmission> recentSubmissions
    ) {
    }

    public record AnnotatorFeedbackOverview(
            int taskCount,
            int documentCount,
            int submissionCount,
            int aiActionCount,
            int relationCount,
            int diagramCount
    ) {
    }

    public record FeedbackAiAction(
            String action,
            String label,
            int count
    ) {
    }

    public record FeedbackHint(
            String title,
            String description,
            String level
    ) {
    }

    public record RecentSubmission(
            String taskId,
            String taskName,
            String documentId,
            String documentTitle,
            String roundLabel,
            LocalDateTime submittedAt,
            int relationCount
    ) {
    }
}
