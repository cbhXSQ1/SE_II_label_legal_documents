package com.seii.legal.function.support;

import com.seii.legal.common.enums.ExpertStatus;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.adjudication.ExpertQuestionView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 专家问题读模型：统一把持久化实体翻译成前端视图，并提供冲突行所需的专家状态。
 *
 * <p>视图字段优先使用提问时写入的快照；历史数据缺少快照时回退到任务/文书实时标题，
 * 因此迁移前后的数据都能显示可读上下文。</p>
 */
@Component
public class ExpertQuestionReadModel {

    private static final Pattern INTERVAL_CONFLICT = Pattern.compile("^[ir]-(\\d+)-(\\d+)");

    private final AdjudicationRepository adjudicationRepository;
    private final TaskRepository taskRepository;
    private final DocumentRepository documentRepository;
    private final AnnotationRepository annotationRepository;

    public ExpertQuestionReadModel(
            AdjudicationRepository adjudicationRepository,
            TaskRepository taskRepository,
            DocumentRepository documentRepository,
            AnnotationRepository annotationRepository) {
        this.adjudicationRepository = adjudicationRepository;
        this.taskRepository = taskRepository;
        this.documentRepository = documentRepository;
        this.annotationRepository = annotationRepository;
    }

    public ExpertQuestionView toView(ExpertQuestion question) {
        if (question == null) {
            return null;
        }
        ExpertReply reply = adjudicationRepository.findLatestExpertReply(question.questionId())
                .orElse(null);
        boolean replied = question.repliedAt() != null && reply != null;
        QuestionStatus effectiveStatus = question.status() == QuestionStatus.PENDING
                ? QuestionStatus.PENDING : QuestionStatus.REPLIED;
        if (replied) {
            effectiveStatus = QuestionStatus.REPLIED;
        }
        int[] range = rangeOf(question);
        String guideClause = firstNonBlank(question.guideClause(),
                contentPart(question.content(), "指南条款"));
        String conflictText = firstNonBlank(question.conflictText(),
                documentText(question, range));
        return new ExpertQuestionView(
                question.questionId(),
                question.taskId(),
                question.documentId(),
                question.conflictId(),
                question.expertId(),
                question.content(),
                effectiveStatus,
                question.askedAt(),
                question.repliedAt(),
                question.questionId(),
                firstNonBlank(contentPart(question.content(), "冲突标签"), question.conflictId()),
                guideClause,
                contentPart(question.content(), "标注结果"),
                replied ? reply.content() : null,
                replied ? reply.replyId() : null,
                taskName(question),
                documentTitle(question),
                range == null ? null : range[0],
                range == null ? null : range[1],
                conflictText,
                statusLabel(effectiveStatus),
                diagramJson(question),
                documentFullText(question));
    }

    /** 每个冲突只保留最新一条问题（按 askedAt，其次 questionId），用于冲突表与裁定弹窗。 */
    public Map<String, ExpertQuestion> latestByConflict(List<ExpertQuestion> questions) {
        Map<String, ExpertQuestion> latest = new LinkedHashMap<>();
        if (questions == null) {
            return latest;
        }
        for (ExpertQuestion question : questions) {
            if (question == null || question.conflictId() == null) {
                continue;
            }
            ExpertQuestion existing = latest.get(question.conflictId());
            if (existing == null || isNewer(question, existing)) {
                latest.put(question.conflictId(), question);
            }
        }
        return latest;
    }

    public static ExpertStatus expertStatus(ExpertQuestion question) {
        if (question == null) {
            return ExpertStatus.NONE;
        }
        return question.status() == QuestionStatus.PENDING
                ? ExpertStatus.WAITING_EXPERT : ExpertStatus.REPLIED;
    }

    public static String statusLabel(QuestionStatus status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case PENDING -> "待回复";
            case REPLIED -> "已回复";
            case NEED_MORE -> "已回复";
            case UNANSWERABLE -> "已回复";
        };
    }

    /** 从稳定冲突键解析原文区间；无法解析时返回 null。 */
    public static int[] rangeOf(ExpertQuestion question) {
        if (question == null) {
            return null;
        }
        if (question.conflictStart() != null && question.conflictEnd() != null) {
            return new int[]{question.conflictStart(), question.conflictEnd()};
        }
        return parseRange(question.conflictId());
    }

    public static int[] parseRange(String conflictId) {
        if (conflictId == null) {
            return null;
        }
        Matcher matcher = INTERVAL_CONFLICT.matcher(conflictId.trim());
        if (!matcher.find()) {
            return null;
        }
        try {
            int start = Integer.parseInt(matcher.group(1));
            int end = Integer.parseInt(matcher.group(2));
            return end > start ? new int[]{start, end} : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String diagramJson(ExpertQuestion question) {
        if (question == null || question.roundId() == null || annotationRepository == null) {
            return null;
        }
        return annotationRepository.findAuthoritativeDiagram(question.roundId())
                .map(diagram -> diagram.layout())
                .orElse(null);
    }

    private String taskName(ExpertQuestion question) {
        if (!isBlank(question.taskNameSnapshot())) {
            return question.taskNameSnapshot();
        }
        return taskRepository.findById(question.taskId())
                .map(task -> task.name())
                .orElse(null);
    }

    private String documentTitle(ExpertQuestion question) {
        if (!isBlank(question.documentTitleSnapshot())) {
            return question.documentTitleSnapshot();
        }
        if (isBlank(question.documentId())) {
            return null;
        }
        return documentRepository.findById(question.documentId())
                .map(document -> document.title())
                .orElse(null);
    }

    private String documentFullText(ExpertQuestion question) {
        if (question == null || isBlank(question.documentId())) {
            return null;
        }
        return documentRepository.findById(question.documentId())
                .map(document -> !isBlank(document.reasonText()) ? document.reasonText() : document.content())
                .orElse(null);
    }

    private String documentText(ExpertQuestion question, int[] range) {
        if (range == null || isBlank(question.documentId())) {
            return null;
        }
        return documentRepository.findById(question.documentId())
                .map(document -> {
                    String source = !isBlank(document.reasonText())
                            ? document.reasonText() : document.content();
                    return substring(source, range[0], range[1]);
                })
                .orElse(null);
    }

    private static String substring(String text, int start, int end) {
        if (text == null || start < 0 || end > text.length() || end <= start) {
            return null;
        }
        return text.substring(start, end);
    }

    private static boolean isNewer(ExpertQuestion candidate, ExpertQuestion existing) {
        if (candidate.askedAt() == null) {
            return existing.askedAt() == null
                    && compareIds(candidate.questionId(), existing.questionId()) > 0;
        }
        if (existing.askedAt() == null) {
            return true;
        }
        int byTime = candidate.askedAt().compareTo(existing.askedAt());
        return byTime > 0 || (byTime == 0 && compareIds(candidate.questionId(), existing.questionId()) > 0);
    }

    private static int compareIds(String left, String right) {
        return String.valueOf(left).compareTo(String.valueOf(right));
    }

    public static String contentPart(String content, String label) {
        if (isBlank(content)) {
            return null;
        }
        String[] lines = content.contains("\n") ? content.split("\\n") : content.split("[；;]");
        for (String part : lines) {
            String value = part.trim();
            if (value.startsWith(label + "：") || value.startsWith(label + ":")) {
                return value.substring(label.length() + 1).trim();
            }
        }
        return null;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return isBlank(preferred) ? fallback : preferred;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
