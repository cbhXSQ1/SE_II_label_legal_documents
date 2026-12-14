package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.QuestionVersion;
import com.seii.legal.rule.teaching.TeachingRule;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultTeachingRule implements TeachingRule {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final int DEFAULT_WEAK_THRESHOLD = 60;

    public DefaultTeachingRule() {
    }

    @Override
    public boolean uniquePointName(String name, List<KnowledgePoint> points) {
        if (name == null || name.isBlank()) {
            return false;
        }
        if (points == null || points.isEmpty()) {
            return true;
        }
        String target = name.trim();
        return points.stream().noneMatch(point -> point != null
                && point.name() != null
                && target.equalsIgnoreCase(point.name().trim()));
    }

    @Override
    public List<String> checkMaterialPublish(LearningMaterial material, String guideVersion, String classId) {
        List<String> missing = new ArrayList<>();
        if (material == null) {
            missing.add("内容");
            missing.add("指南版本");
            missing.add("发布班级");
            return missing;
        }
        boolean hasContent = !blank(material.content()) || !blank(material.fileId());
        if (!hasContent) {
            missing.add("内容");
        }
        String guide = blank(guideVersion) ? material.guideVersion() : guideVersion;
        if (blank(guide)) {
            missing.add("指南版本");
        }
        String targetClass = blank(classId) ? material.classId() : classId;
        if (blank(targetClass)) {
            missing.add("发布班级");
        }
        return missing;
    }

    @Override
    public List<String> checkQuestion(String questionType, QuestionVersion version) {
        QuestionType type = typeOf(questionType);
        List<String> missing = new ArrayList<>();
        String standard = version == null ? null : version.standardAnswer();
        if (type == QuestionType.SINGLE || type == QuestionType.MULTIPLE || type == QuestionType.JUDGEMENT) {
            if (blank(standard)) {
                missing.add("标准答案");
                return missing;
            }
            if (type == QuestionType.JUDGEMENT && !isJudgement(standard)) {
                missing.add("标准判断");
            }
            if (type == QuestionType.MULTIPLE && objectiveTokens(standard).size() < 2) {
                missing.add("标准答案（至少两个正确选项）");
            }
            return missing;
        }
        if (type == QuestionType.UNKNOWN) {
            if (blank(standard)) {
                missing.add("标准答案");
            }
            return missing;
        }
        ParsedContent parsed = parseSections(standard, primarySection(type));
        for (Section section : requiredSections(type)) {
            if (!hasSection(parsed, section)) {
                missing.add(labelOf(section));
            }
        }
        return missing;
    }

    @Override
    public int nextVersion(Question question) {
        if (question == null || question.version() < 0) {
            return 1;
        }
        if (question.version() >= Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return question.version() + 1;
    }

    @Override
    public Score score(String answerContent, String standardAnswer, String questionType) {
        if (blank(answerContent)) {
            return new Score(0.0, List.of());
        }
        QuestionType type = typeOf(questionType);
        return switch (type) {
            case SINGLE -> single(answerContent, standardAnswer, false);
            case JUDGEMENT -> single(answerContent, standardAnswer, true);
            case MULTIPLE -> multiple(answerContent, standardAnswer);
            case CUT -> annotation(answerContent, standardAnswer, type, List.of(
                    new Dimension(Section.CUT, "切分", 100)));
            case ELEMENT -> annotation(answerContent, standardAnswer, type, List.of(
                    new Dimension(Section.CUT, "切分", 40),
                    new Dimension(Section.ELEMENT, "要素", 60)));
            case RELATION -> annotation(answerContent, standardAnswer, type, List.of(
                    new Dimension(Section.CUT, "切分", 30),
                    new Dimension(Section.ELEMENT, "要素", 30),
                    new Dimension(Section.RELATION, "关系", 40)));
            case COMPOSITE -> annotation(answerContent, standardAnswer, type, List.of(
                    new Dimension(Section.CUT, "切分", 30),
                    new Dimension(Section.ELEMENT, "要素", 30),
                    new Dimension(Section.RELATION, "关系", 25),
                    new Dimension(Section.DIAGRAM, "图示", 15)));
            case UNKNOWN -> new Score(0.0, List.of());
        };
    }

    @Override
    public double average(List<Double> scores) {
        if (scores == null || scores.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (Double score : scores) {
            total += score == null ? 0.0 : score;
        }
        return round1(total / scores.size());
    }

    @Override
    public String completion(List<AnswerRecord> answers) {
        if (answers == null || answers.isEmpty()) {
            return "未开始";
        }
        boolean graded = false;
        boolean submitted = false;
        boolean draft = false;
        boolean overdue = false;
        for (AnswerRecord answer : answers) {
            if (answer == null) {
                continue;
            }
            String status = answer.status() == null ? "" : answer.status().trim().toUpperCase(Locale.ROOT);
            if (status.contains("已批改") || status.contains("GRADED") || status.contains("REVIEWED")) {
                graded = true;
            } else if (status.contains("已截止") && status.contains("未提交")) {
                overdue = true;
            } else if (status.contains("已提交") || status.contains("SUBMITTED")) {
                submitted = true;
            } else if (status.contains("草稿") || status.contains("DRAFT") || status.isBlank()) {
                draft = true;
            } else {
                submitted = true;
            }
        }
        if (graded) {
            return "已批改";
        }
        if (submitted) {
            return "已提交";
        }
        if (overdue) {
            return "已截止未提交";
        }
        if (draft) {
            return "学习中";
        }
        return "未开始";
    }

    @Override
    public KnowledgeStat summarize(List<AnswerRecord> answers, List<String> pointIds) {
        List<String> points = pointIds == null ? List.of() : pointIds;
        if (points.isEmpty()) {
            return new KnowledgeStat(List.of(), List.of(), List.of(), List.of());
        }
        double best = 0.0;
        double recent = 0.0;
        int practiceCount = 0;
        LocalDateTime recentAt = null;
        if (answers != null) {
            for (AnswerRecord answer : answers) {
                if (answer == null || isDraft(answer)) {
                    continue;
                }
                practiceCount++;
                best = Math.max(best, answer.score());
                LocalDateTime submittedAt = answer.submittedAt();
                if (recentAt == null
                        || (submittedAt != null && !submittedAt.isBefore(recentAt))) {
                    recent = answer.score();
                    recentAt = submittedAt;
                }
            }
        }
        List<Integer> practiceCounts = new ArrayList<>();
        List<Double> bestScores = new ArrayList<>();
        List<Double> recentScores = new ArrayList<>();
        for (int index = 0; index < points.size(); index++) {
            practiceCounts.add(practiceCount);
            bestScores.add(best);
            recentScores.add(recent);
        }
        return new KnowledgeStat(points, practiceCounts, bestScores, recentScores);
    }

    @Override
    public List<String> weakPoints(KnowledgeStat stat, int threshold) {
        if (stat == null || stat.pointIds() == null || stat.pointIds().isEmpty()) {
            return List.of();
        }
        int limit = threshold <= 0 ? DEFAULT_WEAK_THRESHOLD : threshold;
        List<ScoredPoint> weak = new ArrayList<>();
        for (int index = 0; index < stat.pointIds().size(); index++) {
            String pointId = stat.pointIds().get(index);
            if (pointId == null) {
                continue;
            }
            double best = 0.0;
            if (stat.bestScores() != null && index < stat.bestScores().size()
                    && stat.bestScores().get(index) != null) {
                best = stat.bestScores().get(index);
            }
            if (best < limit) {
                weak.add(new ScoredPoint(pointId, best));
            }
        }
        weak.sort(Comparator.comparingDouble(ScoredPoint::bestScore));
        return weak.stream().map(ScoredPoint::pointId).toList();
    }

    @Override
    public List<Question> targetedQuestions(List<String> pointIds, List<Question> pool) {
        if (pointIds == null || pointIds.isEmpty() || pool == null || pool.isEmpty()) {
            return List.of();
        }
        Set<String> targets = new LinkedHashSet<>();
        for (String pointId : pointIds) {
            if (!blank(pointId)) {
                targets.add(pointId.trim());
            }
        }
        if (targets.isEmpty()) {
            return List.of();
        }
        List<Question> result = new ArrayList<>();
        for (Question question : pool) {
            if (question == null || question.pointIds() == null) {
                continue;
            }
            boolean matched = question.pointIds().stream()
                    .anyMatch(pointId -> pointId != null && targets.contains(pointId.trim()));
            if (matched) {
                result.add(question);
            }
        }
        return result;
    }

    @Override
    public long studyDuration(LocalDateTime first, LocalDateTime last, List<LocalDateTime> leaves) {
        if (first == null || last == null || last.isBefore(first)) {
            return 0L;
        }
        List<LocalDateTime> points = new ArrayList<>();
        if (leaves != null) {
            for (LocalDateTime leave : leaves) {
                if (leave != null && !leave.isBefore(first) && !leave.isAfter(last)) {
                    points.add(leave);
                }
            }
        }
        Collections.sort(points);
        long total = 0L;
        LocalDateTime cursor = first;
        for (int index = 0; index < points.size(); index += 2) {
            LocalDateTime leave = points.get(index);
            if (leave.isAfter(cursor)) {
                total += Duration.between(cursor, leave).getSeconds();
            }
            if (index + 1 < points.size()) {
                LocalDateTime returned = points.get(index + 1);
                if (returned.isAfter(cursor)) {
                    cursor = returned;
                }
            } else {
                cursor = last;
                break;
            }
        }
        if (cursor.isBefore(last)) {
            total += Duration.between(cursor, last).getSeconds();
        }
        return Math.max(0L, total);
    }

    private Score single(String answerContent, String standardAnswer, boolean judgement) {
        String answer = objectiveText(answerContent);
        String standard = objectiveText(standardAnswer);
        boolean correct;
        if (judgement) {
            correct = !blank(standard) && judgementValue(answer).equals(judgementValue(standard));
        } else {
            correct = !blank(standard) && choiceValue(answer).equalsIgnoreCase(choiceValue(standard));
        }
        if (correct) {
            return new Score(100.0, List.of());
        }
        return new Score(0.0, List.of(new DifferenceItem("标签选择", "答案",
                standard, answer, judgement ? "判断不一致" : "选项不一致")));
    }

    private Score multiple(String answerContent, String standardAnswer) {
        List<String> standardTokens = objectiveTokens(standardAnswer);
        List<String> answerTokens = objectiveTokens(answerContent);
        Set<String> standard = new LinkedHashSet<>(standardTokens);
        Set<String> answer = new LinkedHashSet<>(answerTokens);
        if (standard.isEmpty()) {
            return new Score(0.0, List.of());
        }
        if (answer.equals(standard)) {
            return new Score(100.0, List.of());
        }
        if (!answer.isEmpty() && standard.containsAll(answer)) {
            return new Score(50.0, List.of(new DifferenceItem("标签选择", "答案",
                    join(standardTokens), join(answerTokens), "少选")));
        }
        return new Score(0.0, List.of(new DifferenceItem("标签选择", "答案",
                join(standardTokens), join(answerTokens), "错选")));
    }

    private Score annotation(
            String answerContent,
            String standardAnswer,
            QuestionType type,
            List<Dimension> dimensions) {
        Section primary = primarySection(type);
        ParsedContent standard = parseSections(standardAnswer, primary);
        ParsedContent answer = parseSections(answerContent, primary);
        double total = 0.0;
        List<DifferenceItem> items = new ArrayList<>();
        for (Dimension dimension : dimensions) {
            List<String> standardTokens = dimensionTokens(standard, dimension.section());
            List<String> answerTokens = dimensionTokens(answer, dimension.section());
            double agreement = agreement(answerTokens, standardTokens);
            total += dimension.weight() * agreement;
            if (agreement < 1.0) {
                items.add(new DifferenceItem(dimension.label(), dimension.label(),
                        join(standardTokens), join(answerTokens),
                        dimension.label() + "一致度" + round1(agreement * 100.0) + "%"));
            }
        }
        return new Score(round2(total), items);
    }

    private ParsedContent parseSections(String content, Section primary) {
        if (blank(content)) {
            return new ParsedContent(Map.of(), List.of(), false);
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("{")) {
            try {
                JsonNode node = OBJECT_MAPPER.readTree(trimmed);
                if (node != null && node.isObject()) {
                    Map<Section, List<String>> sections = new LinkedHashMap<>();
                    boolean recognized = false;
                    var fields = node.fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> entry = fields.next();
                        Section section = sectionOf(entry.getKey());
                        if (section != null) {
                            recognized = true;
                            sections.merge(section, nodeTokens(entry.getValue()), this::merge);
                        }
                    }
                    if (recognized) {
                        return new ParsedContent(sections, List.of(), true);
                    }
                    JsonNode nested = node.get("standard");
                    if (nested == null) {
                        nested = node.get("answer");
                    }
                    if (nested == null) {
                        nested = node.get("content");
                    }
                    if (nested != null && nested.isObject()) {
                        ParsedContent parsed = parseSections(nested.toString(), primary);
                        if (parsed.explicit()) {
                            return parsed;
                        }
                    }
                    return new ParsedContent(Map.of(), nodeTokens(node), false);
                }
            } catch (Exception ignored) {
                return new ParsedContent(Map.of(), split(trimmed), false);
            }
        }
        if (trimmed.startsWith("[")) {
            try {
                JsonNode node = OBJECT_MAPPER.readTree(trimmed);
                return new ParsedContent(Map.of(primary, nodeTokens(node)), List.of(), true);
            } catch (Exception ignored) {
                return new ParsedContent(Map.of(), split(trimmed), false);
            }
        }
        return new ParsedContent(Map.of(), split(trimmed), false);
    }

    private List<String> dimensionTokens(ParsedContent content, Section section) {
        if (content.explicit()) {
            return content.sections().getOrDefault(section, List.of());
        }
        return content.raw();
    }

    private boolean hasSection(ParsedContent content, Section section) {
        // 结构化题型必须给出显式分节标准答案，不能用一段原始文本同时冒充切分/要素/关系。
        if (!content.explicit()) {
            return false;
        }
        List<String> tokens = content.sections().get(section);
        return tokens != null && !tokens.isEmpty();
    }

    private List<String> nodeTokens(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (node.isArray()) {
            List<String> result = new ArrayList<>();
            for (JsonNode child : node) {
                result.addAll(nodeTokens(child));
            }
            return normalize(result);
        }
        if (node.isObject()) {
            List<String> result = new ArrayList<>();
            var fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                result.addAll(nodeTokens(entry.getValue()));
            }
            if (result.isEmpty()) {
                result.add(canonical(node));
            }
            return normalize(result);
        }
        return normalize(List.of(node.asText()));
    }

    private List<String> objectiveTokens(String content) {
        String value = objectiveText(content);
        return normalize(split(value));
    }

    private String objectiveText(String content) {
        if (blank(content)) {
            return "";
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("{")) {
            try {
                JsonNode node = OBJECT_MAPPER.readTree(trimmed);
                if (node != null && node.isObject()) {
                    for (String field : List.of("answer", "correct", "答案", "value", "result")) {
                        JsonNode value = node.get(field);
                        if (value != null && !value.isNull()) {
                            if (value.isArray()) {
                                List<String> parts = nodeTokens(value);
                                return join(parts);
                            }
                            return value.asText();
                        }
                    }
                }
            } catch (Exception ignored) {
                return trimmed;
            }
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            try {
                return join(nodeTokens(OBJECT_MAPPER.readTree(trimmed)));
            } catch (Exception ignored) {
                return trimmed;
            }
        }
        return trimmed;
    }

    private boolean isJudgement(String content) {
        String value = judgementValue(objectiveText(content));
        return value.equals("正确") || value.equals("错误");
    }

    private String judgementValue(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "正确", "对", "是", "T", "TRUE", "√", "1" -> "正确";
            case "错误", "错", "否", "F", "FALSE", "×", "0" -> "错误";
            default -> normalized;
        };
    }

    private String choiceValue(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().replaceAll("\\s+", "");
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.toUpperCase(Locale.ROOT);
    }

    private double agreement(List<String> answer, List<String> standard) {
        if (standard.isEmpty()) {
            return answer.isEmpty() ? 1.0 : 0.0;
        }
        if (answer.isEmpty()) {
            return 0.0;
        }
        Set<String> same = new LinkedHashSet<>(standard);
        same.retainAll(new LinkedHashSet<>(answer));
        return (2.0 * same.size()) / (standard.size() + answer.size());
    }

    private List<String> split(String text) {
        if (text == null) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (quote != 0) {
                current.append(value);
                if (value == quote) {
                    quote = 0;
                }
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
                current.append(value);
                continue;
            }
            if (value == '(' || value == '[' || value == '{') {
                depth++;
                current.append(value);
                continue;
            }
            if (value == ')' || value == ']' || value == '}') {
                depth = Math.max(0, depth - 1);
                current.append(value);
                continue;
            }
            if (depth == 0 && isSeparator(value)) {
                addToken(tokens, current);
                continue;
            }
            current.append(value);
        }
        addToken(tokens, current);
        return tokens;
    }

    private void addToken(List<String> tokens, StringBuilder current) {
        String value = current.toString().trim();
        if (!value.isEmpty()) {
            tokens.add(value);
        }
        current.setLength(0);
    }

    private boolean isSeparator(char value) {
        return value == ',' || value == '，' || value == ';' || value == '；'
                || value == '、' || value == '\n' || value == '\r';
    }

    private List<String> normalize(List<String> tokens) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String token : tokens) {
            if (blank(token)) {
                continue;
            }
            String value = token.trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            value = value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return new ArrayList<>(result);
    }

    private String canonical(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            StringBuilder builder = new StringBuilder("{");
            for (String name : names) {
                if (builder.length() > 1) {
                    builder.append(',');
                }
                builder.append(name).append('=').append(canonical(node.get(name)));
            }
            return builder.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder builder = new StringBuilder("[");
            for (JsonNode child : node) {
                if (builder.length() > 1) {
                    builder.append(',');
                }
                builder.append(canonical(child));
            }
            return builder.append(']').toString();
        }
        return node.asText();
    }

    private Section sectionOf(String field) {
        if (field == null) {
            return null;
        }
        String value = field.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "cut", "cuts", "cutpoints", "cut_points", "segmentation", "切分", "切割" -> Section.CUT;
            case "element", "elements", "要素" -> Section.ELEMENT;
            case "relation", "relations", "关系" -> Section.RELATION;
            case "diagram", "diagrams", "graph", "图示", "结构" -> Section.DIAGRAM;
            default -> null;
        };
    }

    private List<Section> requiredSections(QuestionType type) {
        return switch (type) {
            case CUT -> List.of(Section.CUT);
            case ELEMENT -> List.of(Section.CUT, Section.ELEMENT);
            case RELATION -> List.of(Section.CUT, Section.ELEMENT, Section.RELATION);
            case COMPOSITE -> List.of(Section.CUT, Section.ELEMENT, Section.RELATION, Section.DIAGRAM);
            default -> List.of();
        };
    }

    private Section primarySection(QuestionType type) {
        return switch (type) {
            case CUT -> Section.CUT;
            case RELATION -> Section.RELATION;
            case ELEMENT, COMPOSITE, SINGLE, MULTIPLE, JUDGEMENT, UNKNOWN -> Section.ELEMENT;
        };
    }

    private String labelOf(Section section) {
        return switch (section) {
            case CUT -> "标准切割";
            case ELEMENT -> "标准要素";
            case RELATION -> "标准关系";
            case DIAGRAM -> "标准图示";
        };
    }

    private QuestionType typeOf(String questionType) {
        if (questionType == null) {
            return QuestionType.UNKNOWN;
        }
        String value = questionType.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "single", "single_choice", "singlechoice", "单选", "单选题" -> QuestionType.SINGLE;
            case "multiple", "multi", "multiple_choice", "multiplechoice", "多选", "多选题" -> QuestionType.MULTIPLE;
            case "judgement", "judgment", "true_false", "truefalse", "判断", "判断题" -> QuestionType.JUDGEMENT;
            case "cut", "cutting", "segment", "segmentation", "切割", "切割题", "切分", "切分题" -> QuestionType.CUT;
            case "element", "elements", "要素", "要素题", "要素标注", "要素标注题" -> QuestionType.ELEMENT;
            case "relation", "relations", "关系", "关系题", "关系标注", "关系标注题" -> QuestionType.RELATION;
            case "composite", "comprehensive", "综合", "综合题", "综合标注", "综合标注题" -> QuestionType.COMPOSITE;
            default -> QuestionType.UNKNOWN;
        };
    }

    private boolean isDraft(AnswerRecord answer) {
        if (answer.status() == null) {
            return false;
        }
        String status = answer.status().trim().toUpperCase(Locale.ROOT);
        return status.contains("草稿") || status.contains("DRAFT");
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private <T> List<T> merge(List<T> left, List<T> right) {
        List<T> result = new ArrayList<>(left);
        result.addAll(right);
        return result;
    }

    private String join(List<String> tokens) {
        return tokens == null ? "" : String.join("，", tokens);
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private enum QuestionType {
        SINGLE,
        MULTIPLE,
        JUDGEMENT,
        CUT,
        ELEMENT,
        RELATION,
        COMPOSITE,
        UNKNOWN
    }

    private enum Section {
        CUT,
        ELEMENT,
        RELATION,
        DIAGRAM
    }

    private record Dimension(Section section, String label, int weight) {
    }

    private record ParsedContent(Map<Section, List<String>> sections, List<String> raw, boolean explicit) {
    }

    private record ScoredPoint(String pointId, double bestScore) {
    }
}
