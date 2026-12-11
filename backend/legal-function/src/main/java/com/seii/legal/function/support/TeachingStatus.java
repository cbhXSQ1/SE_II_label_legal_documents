package com.seii.legal.function.support;

import com.seii.legal.data.entity.AnswerRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 教学模块统一的展示口径：练习状态、作答状态、完成状态只在这里派生，
 * 各服务与页面消费同一份 code + label，避免每页各自根据中文/英文 status 猜。
 *
 * <p>练习状态：DRAFT 草稿 / PUBLISHED 已发布 / CLOSED 已截止 / WITHDRAWN 已撤回。
 * 截止时间由状态派生，不落库；截止后教师端与学生端都显示“已截止”。</p>
 *
 * <p>作答状态：IN_PROGRESS 草稿 / SUBMITTED 已提交 / PENDING_REVIEW 待教师批改 / GRADED 已批改。</p>
 */
public final class TeachingStatus {

    public static final String EXERCISE_DRAFT = "DRAFT";
    public static final String EXERCISE_PUBLISHED = "PUBLISHED";
    public static final String EXERCISE_CLOSED = "CLOSED";
    public static final String EXERCISE_WITHDRAWN = "WITHDRAWN";

    public static final String ANSWER_IN_PROGRESS = "IN_PROGRESS";
    public static final String ANSWER_SUBMITTED = "SUBMITTED";
    public static final String ANSWER_PENDING_REVIEW = "PENDING_REVIEW";
    public static final String ANSWER_GRADED = "GRADED";

    public static final String COMPLETION_NOT_STARTED = "NOT_STARTED";
    public static final String COMPLETION_IN_PROGRESS = "IN_PROGRESS";
    public static final String COMPLETION_SUBMITTED = "SUBMITTED";
    public static final String COMPLETION_PENDING_REVIEW = "PENDING_REVIEW";
    public static final String COMPLETION_GRADED = "GRADED";
    public static final String COMPLETION_CLOSED = "CLOSED";

    /** 状态展示值：code 供程序判断，label 供页面直接渲染。 */
    public record Status(String code, String label) {
    }

    private TeachingStatus() {
    }

    /**
     * 练习有效状态。rawStatus 兼容中文旧数据与英文新数据；
     * 已发布的练习一旦过了截止时间即视为 CLOSED（已截止）。
     */
    public static Status exercise(String rawStatus, LocalDateTime deadline, LocalDateTime now) {
        String raw = normalize(rawStatus);
        if (raw.contains("撤回") || raw.contains("下架")
                || raw.equals("WITHDRAWN") || raw.equals("OFFLINE")) {
            return new Status(EXERCISE_WITHDRAWN, "已撤回");
        }
        if (raw.equals("DRAFT") || raw.contains("草稿")) {
            return new Status(EXERCISE_DRAFT, "草稿");
        }
        boolean published = raw.equals("PUBLISHED") || raw.contains("已发布");
        if (!published) {
            String label = rawStatus == null || rawStatus.isBlank() ? "草稿" : rawStatus.trim();
            return new Status(raw.isEmpty() ? EXERCISE_DRAFT : raw, label);
        }
        if (isClosed(deadline, now)) {
            return new Status(EXERCISE_CLOSED, "已截止");
        }
        return new Status(EXERCISE_PUBLISHED, "已发布");
    }

    public static final String MATERIAL_DRAFT = "DRAFT";
    public static final String MATERIAL_PUBLISHED = "PUBLISHED";
    public static final String MATERIAL_OFFLINE = "OFFLINE";

    /** 材料状态：草稿 / 已发布 / 已下架。 */
    public static Status material(String rawStatus) {
        String raw = normalize(rawStatus);
        if (raw.contains("下架") || raw.equals("OFFLINE") || raw.contains("撤回")
                || raw.equals("WITHDRAWN")) {
            return new Status(MATERIAL_OFFLINE, "已下架");
        }
        if (raw.equals("DRAFT") || raw.contains("草稿")) {
            return new Status(MATERIAL_DRAFT, "草稿");
        }
        if (raw.equals("PUBLISHED") || raw.contains("已发布")) {
            return new Status(MATERIAL_PUBLISHED, "已发布");
        }
        String label = rawStatus == null || rawStatus.isBlank() ? "草稿" : rawStatus.trim();
        return new Status(raw.isEmpty() ? MATERIAL_DRAFT : raw, label);
    }

    /** 作答记录状态。 */
    public static Status answer(String rawStatus) {
        String raw = normalize(rawStatus);
        if (raw.contains("待") && raw.contains("批改") || raw.equals("PENDING_REVIEW")
                || raw.contains("待批改")) {
            return new Status(ANSWER_PENDING_REVIEW, "待教师批改");
        }
        if (raw.contains("已批改") || raw.equals("GRADED") || raw.contains("REVIEWED")) {
            return new Status(ANSWER_GRADED, "已批改");
        }
        if (raw.contains("已提交") || raw.equals("SUBMITTED") || raw.equals("LOCKED")) {
            return new Status(ANSWER_SUBMITTED, "已提交");
        }
        if (raw.contains("草稿") || raw.equals("DRAFT") || raw.contains("学习中")
                || raw.contains("进行中") || raw.equals("IN_PROGRESS")) {
            return new Status(ANSWER_IN_PROGRESS, "草稿");
        }
        if (raw.isEmpty()) {
            return new Status(ANSWER_IN_PROGRESS, "草稿");
        }
        // 未知历史状态不猜测语义，按“已提交”展示但保留原始文案。
        return new Status(ANSWER_SUBMITTED, rawStatus.trim());
    }

    /** 学生视角的练习完成状态（由作答记录 + 草稿 + 截止时间派生）。 */
    public static Status completion(
            List<AnswerRecord> answers,
            boolean hasDraft,
            LocalDateTime deadline,
            LocalDateTime now) {
        boolean graded = false;
        boolean pending = false;
        boolean submitted = false;
        if (answers != null) {
            for (AnswerRecord answer : answers) {
                if (answer == null) {
                    continue;
                }
                Status status = answer(answer.status());
                if (ANSWER_GRADED.equals(status.code())) {
                    graded = true;
                } else if (ANSWER_PENDING_REVIEW.equals(status.code())) {
                    pending = true;
                } else if (ANSWER_SUBMITTED.equals(status.code())) {
                    submitted = true;
                }
            }
        }
        if (graded) {
            return new Status(COMPLETION_GRADED, "已批改");
        }
        if (pending) {
            return new Status(COMPLETION_PENDING_REVIEW, "待批改");
        }
        if (submitted) {
            return new Status(COMPLETION_SUBMITTED, "已提交");
        }
        if (isClosed(deadline, now)) {
            return new Status(COMPLETION_CLOSED, "已截止未提交");
        }
        if (hasDraft) {
            return new Status(COMPLETION_IN_PROGRESS, "学习中");
        }
        return new Status(COMPLETION_NOT_STARTED, "未开始");
    }

    /**
     * 作答得分：仅“已提交（自动判分完成）/已批改”才有确定分数。
     * 草稿与待教师批改返回 null，页面显示“—”，避免把未知当成 0 分。
     */
    public static Double scoreOrNull(double score, String rawStatus) {
        Status status = answer(rawStatus);
        if (ANSWER_GRADED.equals(status.code()) || ANSWER_SUBMITTED.equals(status.code())) {
            return score;
        }
        return null;
    }

    public static boolean isDraft(String rawStatus) {
        return ANSWER_IN_PROGRESS.equals(answer(rawStatus).code());
    }

    public static boolean isClosed(LocalDateTime deadline, LocalDateTime now) {
        return deadline != null && now != null && !deadline.isAfter(now);
    }

    public static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static String normalize(String rawStatus) {
        if (rawStatus == null) {
            return "";
        }
        return rawStatus.trim().toUpperCase(Locale.ROOT);
    }
}
