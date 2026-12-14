package com.seii.legal.function.dto;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.rule.identity.AccountRule;
import java.util.List;

/**
 * 管理员端接口 DTO（ADMIN-01…07）。
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record ApplicationItem(
            String id,
            String account,
            String name,
            String unit,
            SystemType system,
            IdentityType identity,
            String studentNo,
            String teacherNo,
            String note,
            String submittedAt,
            ApplicationStatus status,
            List<ApprovalView> approvals
    ) {
        public ApplicationItem(String id, String account, String name, String unit,
                               SystemType system, IdentityType identity, String studentNo,
                               String teacherNo, String note, String submittedAt,
                               ApplicationStatus status) {
            this(id, account, name, unit, system, identity, studentNo, teacherNo, note,
                    submittedAt, status, List.of());
        }
    }

    public record ApprovalView(String action, String operator, String time, String note) {
    }

    public record ReviewApplicationRequest(
            String applicationId,
            AccountRule.ApprovalAction action,
            List<IdentityType> roles,
            String note
    ) {
    }

    public record AccountItem(
            String id,
            String account,
            String name,
            String unit,
            List<String> roles,
            AccountStatus status
    ) {
        /** 兼容旧调用方使用的 accountId 字段。 */
        public String accountId() {
            return id;
        }
    }

    public record UpdateAccountRolesRequest(
            String accountId,
            List<IdentityType> roles,
            AccountStatus status,
            String reason
    ) {
    }

    public record GuideContentPayload(
            List<GuideTypeItem> nonProps,
            List<GuideTypeItem> props,
            List<GuideRelationItem> relations,
            GuideDiagramRules diagramRules
    ) {
    }

    public record ImportGuideRequest(
            String version,
            String scope,
            String fileId,
            GuideContentPayload content
    ) {
    }

    public record ImportGuideResponse(String version, List<String> warnings) {
    }

    public record GuideParseRequest(String fileId) {
    }

    public record GuideParseResponse(
            String fileId,
            String fileName,
            String format,
            List<GuideTypeItem> nonProps,
            List<GuideTypeItem> props,
            List<GuideRelationItem> relations,
            GuideDiagramRules diagramRules,
            GuideContentPayload content,
            int parsedCount,
            List<String> warnings,
            List<String> errors,
            boolean canSave
    ) {
    }

    public record GuideDetailResponse(
            String version,
            String scope,
            String importedAt,
            String operator,
            String status,
            String fileId,
            String fileName,
            List<GuideTypeItem> nonProps,
            List<GuideTypeItem> props,
            List<GuideRelationItem> relations,
            GuideDiagramRules diagramRules
    ) {
    }

    public record GuideVersionItem(
            String version,
            String importedAt,
            String operator,
            String scope,
            String status,
            boolean current,
            int nonPropCount,
            int propCount,
            int relationCount
    ) {
        public GuideVersionItem(String version, String importedAt, String operator,
                                String scope, String status, boolean current) {
            this(version, importedAt, operator, scope, status, current, 0, 0, 0);
        }
        /** 兼容旧调用方使用的 operatorName 字段。 */
        public String operatorName() {
            return operator;
        }
    }

    public record GuideListResponse(
            List<GuideVersionItem> versions,
            String latest,
            String currentVersion
    ) {
        public GuideListResponse(List<GuideVersionItem> versions, String latest) {
            this(versions, latest, latest);
        }

        /** 兼容旧调用方使用的 list 字段。 */
        public List<GuideVersionItem> list() {
            return versions;
        }
    }

    public record OverviewTaskItem(
            String id,
            String name,
            String publisher,
            String publishedAt,
            String deadline,
            int due,
            int submitted,
            int unsubmitted,
            int conflictCount,
            int confirmedCount,
            Double avgScore,
            int pendingConflicts
    ) {
        public OverviewTaskItem(String id, String name, String publisher, String publishedAt,
                                String deadline, int due, int submitted, int unsubmitted,
                                int conflictCount, int confirmedCount, Double avgScore) {
            this(id, name, publisher, publishedAt, deadline, due, submitted, unsubmitted,
                    conflictCount, confirmedCount, avgScore, 0);
        }

        /** 已裁定冲突数（与 conflictCount 同义）。 */
        public int adjudicatedConflicts() {
            return conflictCount;
        }

        /** 兼容旧调用方使用的 taskId 字段。 */
        public String taskId() {
            return id;
        }

        /** 兼容旧调用方使用的 publisherName 字段。 */
        public String publisherName() {
            return publisher;
        }

        /** 兼容旧调用方使用的 averageScore 字段。 */
        public Double averageScore() {
            return avgScore;
        }
    }

    public record OverviewResponse(
            long taskCount,
            long conflictCount,
            List<OverviewTaskItem> tasks,
            long pendingConflictCount
    ) {
        public OverviewResponse(long taskCount, long conflictCount, List<OverviewTaskItem> tasks) {
            this(taskCount, conflictCount, tasks, 0L);
        }

        /** 兼容旧调用方使用的 totalTasks 字段。 */
        public long totalTasks() {
            return taskCount;
        }

        /** 兼容旧调用方使用的 totalConflicts 字段（已裁定冲突总数）。 */
        public long totalConflicts() {
            return conflictCount;
        }
    }
}
