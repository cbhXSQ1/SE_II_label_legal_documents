package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.rule.task.TaskRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class DefaultTaskRule implements TaskRule {

    private static final String ORIGINAL = "原始判决书";
    private static final String GUIDE_CASE = "指导性案例";
    private static final String REFERENCE_CASE = "参考案例";

    private static final Pattern CASE_NO = Pattern.compile("([（(]\\d{4}[）)][^\\s，。；：:]{2,40}?号)");
    private static final Pattern COURT = Pattern.compile("([\\u4e00-\\u9fa5]{2,30}人民法院)");
    private static final Pattern DATE = Pattern.compile(
            "((?:[〇零一二三四五六七八九]{4}年[一二三四五六七八九十〇]{1,2}月[一二三四五六七八九十〇]{1,3}日"
                    + "|\\d{4}年\\d{1,2}月\\d{1,2}日"
                    + "|\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}))");
    private static final Pattern CAUSE = Pattern.compile("案由[：:]\\s*([\\u4e00-\\u9fa5]{2,20}?(?:纠纷|案件))");
    private static final Pattern CAUSE_FALLBACK = Pattern.compile("([\\u4e00-\\u9fa5]{2,15}?(?:纠纷|案件))");
    private static final Pattern RESULT = Pattern.compile("(判决|裁定|调解)");

    public DefaultTaskRule() {
    }

    @Override
    public String recognizeDocumentType(String selectedType, byte[] file) {
        String content = file == null ? "" : new String(file, StandardCharsets.UTF_8);
        if (content.contains("指导性案例") || content.contains("指导案例")) {
            return GUIDE_CASE;
        }
        if (content.contains("参考案例")) {
            return REFERENCE_CASE;
        }
        if (selectedType != null && !selectedType.isBlank()) {
            String value = selectedType.trim();
            if (ORIGINAL.equals(value) || GUIDE_CASE.equals(value) || REFERENCE_CASE.equals(value)) {
                return value;
            }
        }
        return ORIGINAL;
    }

    @Override
    public TextRange locateReasoning(String text, String documentType) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        if (isCaseDocument(documentType)) {
            int start = text.indexOf("裁判理由");
            if (start < 0) {
                return null;
            }
            int end = text.length();
            for (String marker : List.of("裁判要点", "裁判要旨", "关联索引", "附：", "附:")) {
                int index = text.indexOf(marker, start + 4);
                if (index >= 0 && index < end) {
                    end = index;
                }
            }
            return new TextRange(start, end);
        }
        int start = text.indexOf("本院认为");
        if (start < 0) {
            return null;
        }
        int end = text.length();
        int judgment = text.indexOf("判决如下", start);
        if (judgment >= 0 && judgment < end) {
            end = judgment;
        }
        int ruling = text.indexOf("裁定如下", start);
        if (ruling >= 0 && ruling < end) {
            end = ruling;
        }
        return new TextRange(start, end);
    }

    @Override
    public CaseInfo parseCaseInfo(String text, String documentType) {
        String source = text == null ? "" : text;
        String caseNo = match(CASE_NO, source);
        String court = match(COURT, source);
        String date = match(DATE, source);
        String cause = match(CAUSE, source);
        if (cause == null) {
            cause = match(CAUSE_FALLBACK, source);
        }
        String resultType = isCaseDocument(documentType) ? null : match(RESULT, source);
        return new CaseInfo(
                null,
                caseNo,
                court,
                null,
                null,
                date,
                null,
                cause,
                resultType,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                false,
                null,
                null);
    }

    @Override
    public List<String> checkCaseInfo(String documentType, CaseInfo info) {
        List<String> missing = new ArrayList<>();
        if (info == null) {
            return List.of("案号", "裁判法院", "裁判日期", "案由", "裁判结果类型");
        }
        addMissing(missing, "案号", info.caseNo());
        addMissing(missing, "裁判法院", info.court());
        addMissing(missing, "裁判日期", info.date());
        addMissing(missing, "案由", info.cause());
        addMissing(missing, "裁判结果类型", info.resultType());
        return missing;
    }

    @Override
    public List<String> checkPublish(AnnotationTask draft) {
        if (draft == null) {
            return List.of("指南版本", "文书", "标注员", "仲裁员", "截止时间");
        }
        List<String> missing = new ArrayList<>();
        addMissing(missing, "指南版本", draft.guideVersion());
        if (draft.documentIds() == null || draft.documentIds().isEmpty()) {
            missing.add("文书");
        }
        TaskWorkflow workflow = draft.workflow() != null ? draft.workflow() : TaskWorkflow.full();
        if (!hasEnoughAnnotators(draft.annotatorIds(), workflow.arbitrationRequired())) {
            missing.add("标注员");
        }
        if (!hasSingleArbiter(draft.arbiterId())) {
            missing.add("仲裁员");
        }
        if (draft.deadline() == null || !draft.deadline().isAfter(LocalDateTime.now())) {
            missing.add("截止时间");
        }
        return missing;
    }

    @Override
    public TaskStatus nextStatus(TaskStatus current, TaskAction action) {
        if (action == null) {
            return null;
        }
        if (action == TaskAction.CREATE) {
            return TaskStatus.DRAFT;
        }
        if (current == null) {
            return null;
        }
        return switch (action) {
            case PUBLISH -> switch (current) {
                case DRAFT, WITHDRAWN -> TaskStatus.PUBLISHED;
                default -> null;
            };
            case UPDATE -> switch (current) {
                case DRAFT, PUBLISHED, WITHDRAWN -> current;
                default -> null;
            };
            case WITHDRAW -> current == TaskStatus.PUBLISHED ? TaskStatus.WITHDRAWN : null;
            case SUBMIT -> switch (current) {
                case PUBLISHED -> TaskStatus.CUTTING_PENDING;
                case CUTTING_CONFIRMED -> TaskStatus.STRUCTURED_PENDING;
                default -> null;
            };
            case RETURN -> switch (current) {
                case CUTTING_PENDING, STRUCTURED_PENDING -> TaskStatus.REOPENED;
                default -> null;
            };
            case REOPEN -> switch (current) {
                case CUTTING_PENDING, CUTTING_CONFIRMED, STRUCTURED_PENDING -> TaskStatus.REOPENED;
                default -> null;
            };
            case DECIDE -> current == TaskStatus.CUTTING_PENDING
                    ? TaskStatus.CUTTING_CONFIRMED : null;
            case CONFIRM -> switch (current) {
                case CUTTING_PENDING -> TaskStatus.CUTTING_CONFIRMED;
                case STRUCTURED_PENDING -> TaskStatus.CONFIRMED;
                default -> null;
            };
            case CREATE -> TaskStatus.DRAFT;
        };
    }

    @Override
    public TaskProgress progress(String taskId, List<Submission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return new TaskProgress(0, 0, 0, 0, 0, 0.0);
        }
        Map<String, Submission> latest = new HashMap<>();
        for (Submission submission : submissions) {
            if (submission == null || submission.annotatorId() == null) {
                continue;
            }
            Submission existing = latest.get(submission.annotatorId());
            if (existing == null || isAfter(submission.submittedAt(), existing.submittedAt())) {
                latest.put(submission.annotatorId(), submission);
            }
        }
        int expected = latest.size();
        int submitted = 0;
        Map<String, Set<String>> contents = new LinkedHashMap<>();
        Map<String, Boolean> locked = new HashMap<>();
        for (Submission submission : latest.values()) {
            if (submission.status() == SubmissionStatus.SUBMITTED
                    || submission.status() == SubmissionStatus.LOCKED) {
                submitted++;
            }
            String key = String.valueOf(submission.documentId()) + "|" + String.valueOf(submission.roundId());
            contents.computeIfAbsent(key, ignored -> new LinkedHashSet<>())
                    .add(String.valueOf(submission.content()));
            if (submission.status() == SubmissionStatus.LOCKED) {
                locked.put(key, Boolean.TRUE);
            }
        }
        int conflicts = 0;
        for (Set<String> content : contents.values()) {
            if (content.size() > 1) {
                conflicts++;
            }
        }
        return new TaskProgress(expected, submitted, Math.max(0, expected - submitted),
                conflicts, locked.size(), 0.0);
    }

    @Override
    public boolean canSubmit(LocalDateTime deadline, LocalDateTime now) {
        if (deadline == null || now == null) {
            return true;
        }
        return !now.isAfter(deadline);
    }

    @Override
    public boolean hasEnoughAnnotators(List<String> annotatorIds) {
        if (annotatorIds == null) {
            return false;
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String annotatorId : annotatorIds) {
            if (annotatorId != null && !annotatorId.isBlank()) {
                distinct.add(annotatorId);
            }
        }
        return distinct.size() >= 2;
    }

    @Override
    public boolean hasSingleArbiter(String arbiterId) {
        return arbiterId != null && !arbiterId.isBlank();
    }

    @Override
    public boolean hasEnoughAnnotators(List<String> annotatorIds, boolean arbitrationRequired) {
        return countAnnotators(annotatorIds) >= (arbitrationRequired ? 2 : 1);
    }

    @Override
    public TaskStatus publishStatus(TaskWorkflow workflow) {
        if (workflow != null && !workflow.cuttingRequired()) {
            return TaskStatus.CUTTING_CONFIRMED;
        }
        return TaskStatus.PUBLISHED;
    }

    private static int countAnnotators(List<String> annotatorIds) {
        if (annotatorIds == null) {
            return 0;
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String annotatorId : annotatorIds) {
            if (annotatorId != null && !annotatorId.isBlank()) {
                distinct.add(annotatorId);
            }
        }
        return distinct.size();
    }

    private static boolean isCaseDocument(String documentType) {
        return documentType != null
                && (documentType.contains("指导") || documentType.contains("参考"));
    }

    private static void addMissing(List<String> missing, String label, String value) {
        if (value == null || value.isBlank()) {
            missing.add(label);
        }
    }

    private static String match(Pattern pattern, String source) {
        Matcher matcher = pattern.matcher(source);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static boolean isAfter(LocalDateTime left, LocalDateTime right) {
        if (left == null) {
            return false;
        }
        return right == null || left.isAfter(right);
    }
}
