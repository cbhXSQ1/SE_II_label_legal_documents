package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.data.entity.Element;
import com.seii.legal.rule.annotation.ElementRule;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class DefaultElementRule implements ElementRule {

    private static final Pattern ARTICLE = Pattern.compile("第[一二三四五六七八九十百千零〇0-9]+条");
    private static final Pattern STATUTE = Pattern.compile("《[^》]*(法|条例|规定|解释)[^》]*》");

    private static final String[] JD_WORDS = {
            "判决如下", "裁定如下", "判决", "裁定", "驳回", "维持", "撤销", "改判",
            "判令", "不予支持", "诉讼费用", "本判决", "本裁定", "被告应", "原告应"
    };
    private static final String[] JG_WORDS = {
            "依照", "依据", "根据", "适用", "参照", "条规定", "款规定",
            "法律规定", "司法解释", "本法"
    };
    private static final String[] SS_WORDS = {
            "综上", "总之", "由此可见", "据此", "因此", "故而", "结论", "可见", "概括", "归纳"
    };
    private static final String[] IS_WORDS = {
            "争议焦点", "争议在于", "争议的焦点", "焦点在于", "本案争议", "是否",
            "应否", "有无", "能否", "是否构成", "是否应当", "争点", "焦点"
    };
    private static final String[] AS_WORDS = {
            "认为", "主张", "辩称", "诉称", "答辩", "请求", "意见", "态度",
            "指出", "提出", "陈述", "反驳"
    };
    private static final String[] GENERAL_FACT_WORDS = {
            "通常", "一般", "普遍", "惯例", "众所周知", "往往", "多数", "人们",
            "社会", "任何", "凡", "所有", "一贯", "一般情况下"
    };
    private static final String[] SPECIFIC_PARTY_WORDS = {
            "原告", "被告", "第三人", "上诉人", "被上诉人", "申请人", "被申请人",
            "本院", "本案", "双方", "甲方", "乙方", "该公司", "被告人", "犯罪嫌疑人",
            "公司", "银行", "医院", "学校", "单位"
    };
    private static final String[] CASE_FACT_WORDS = {
            "查明", "签订", "交付", "支付", "收到", "出具", "转账", "购买", "出售",
            "借款", "租赁", "结婚", "死亡", "受伤", "发生", "起诉", "上诉", "诉称",
            "辩称", "违约", "履行", "欠款", "货款", "租金", "利息"
    };
    private static final String[] DEONTIC_WORDS = {
            "应当", "必须", "不得", "禁止", "可以", "有权", "无权", "负有",
            "义务", "责任", "享有", "应予", "不应"
    };
    private static final String[] GENERAL_ACTOR_WORDS = {
            "当事人", "公民", "法人", "自然人", "任何人", "行为人", "人们",
            "经营者", "用人单位", "劳动者", "消费者"
    };
    private static final String[] CONTRACT_WORDS = {
            "本合同", "该合同", "双方约定", "合同约定", "协议约定", "合同", "协议", "约定", "条款"
    };

    private static final Set<String> NON_PROPOSITION_TYPES = Set.of("IS", "AS", "SS", "JG", "JD", "Non-O");
    private static final Set<String> PROPOSITION_TYPES = Set.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O"
    );

    public DefaultElementRule() {
    }

    @Override
    public String classifyNonProposition(String paragraph, String guideVersion) {
        String text = normalize(paragraph);
        if (text.isEmpty()) {
            return "Non-O";
        }
        if (containsAny(text, JD_WORDS)) {
            return "JD";
        }
        if (containsAny(text, JG_WORDS) || ARTICLE.matcher(text).find() || STATUTE.matcher(text).find()) {
            return "JG";
        }
        if (containsAny(text, SS_WORDS)) {
            return "SS";
        }
        if (containsAny(text, IS_WORDS)) {
            return "IS";
        }
        if (containsAny(text, AS_WORDS)) {
            return "AS";
        }
        return "Non-O";
    }

    @Override
    public String classifyProposition(String paragraph, String guideVersion) {
        String text = normalize(paragraph);
        if (text.isEmpty()) {
            return "SM";
        }
        if (containsAny(text, "法律规定", "司法解释", "法律条文")
                || ARTICLE.matcher(text).find()
                || STATUTE.matcher(text).find()) {
            return "GM";
        }
        if (containsAny(text, "依法", "依照", "依据", "本法", "本条例", "本规定")
                && containsAny(text, "规定", "法", "条", "合同", "应当", "责任")) {
            return "GM";
        }
        boolean deontic = containsAny(text, DEONTIC_WORDS);
        boolean generalFact = containsAny(text, GENERAL_FACT_WORDS);
        boolean specificParty = containsAny(text, SPECIFIC_PARTY_WORDS);
        boolean caseFact = containsAny(text, CASE_FACT_WORDS);
        if (generalFact && !specificParty && !deontic) {
            return "GF";
        }
        if (caseFact && !deontic) {
            return "SF";
        }
        if (deontic) {
            if (containsAny(text, "本合同", "该合同", "本合同项下", "双方约定", "合同约定", "协议约定")
                    || (specificParty && containsAny(text, "合同", "协议", "约定"))) {
                return "SM";
            }
            if (containsAny(text, GENERAL_ACTOR_WORDS)) {
                return "GM";
            }
            if (specificParty) {
                return "SM";
            }
            return "GM";
        }
        if (specificParty && caseFact) {
            return "SF";
        }
        return "SM";
    }

    @Override
    public String classifyPropositionSubType(String paragraph, String propositionType, String guideVersion) {
        String text = normalize(paragraph);
        String type = propositionType == null ? "" : propositionType.trim();
        if (type.isEmpty()) {
            return "";
        }
        if ("GM".equals(type) || type.startsWith("GM-")) {
            if (containsAny(text, "习惯", "惯例", "行业", "交易习惯", "民俗", "乡规民约", "当地")) {
                return "GM-U";
            }
            if (containsAny(text, "道德", "诚信", "公平", "正义", "善良风俗", "公序良俗", "价值观念", "伦理")) {
                return "GM-M";
            }
            if (containsAny(text, "解释", "理解为", "含义", "司法解释", "视为", "认定为", "适用法律")) {
                return "GM-I";
            }
            if (containsAny(text, "法律规定", "依法", "依照", "本法", "法条")
                    || ARTICLE.matcher(text).find()
                    || STATUTE.matcher(text).find()) {
                return "GM-L";
            }
            return "GM-O";
        }
        if ("SM".equals(type) || "SM-C".equals(type)) {
            if (containsAny(text, CONTRACT_WORDS)) {
                return "SM-C";
            }
            return "SM";
        }
        return type;
    }

    @Override
    public boolean isPropositionCandidate(Element element) {
        if (element == null) {
            return false;
        }
        if (element.proposition()) {
            return true;
        }
        String type = element.typeCode() == null ? "" : element.typeCode().trim();
        return PROPOSITION_TYPES.contains(type) || "命题".equals(type);
    }

    @Override
    public List<String> findUnassigned(List<Element> elements) {
        List<String> result = new ArrayList<>();
        if (elements == null) {
            return result;
        }
        for (Element element : elements) {
            if (element == null) {
                continue;
            }
            String type = element.typeCode() == null ? "" : element.typeCode().trim();
            boolean assigned = NON_PROPOSITION_TYPES.contains(type)
                    || PROPOSITION_TYPES.contains(type)
                    || "命题".equals(type);
            if (!assigned) {
                result.add(identifier(element));
            }
        }
        return result;
    }

    @Override
    public Agreement compareElements(List<Element> a, List<Element> b) {
        List<Element> left = a == null ? List.of() : a;
        List<Element> right = b == null ? List.of() : b;
        Map<String, Integer> labelsA = new HashMap<>();
        Map<String, Integer> labelsB = new HashMap<>();
        Map<String, String> displayA = new HashMap<>();
        Map<String, String> displayB = new HashMap<>();
        for (Element element : left) {
            collect(element, labelsA, displayA);
        }
        for (Element element : right) {
            collect(element, labelsB, displayB);
        }
        int total = labelsA.values().stream().mapToInt(Integer::intValue).sum()
                + labelsB.values().stream().mapToInt(Integer::intValue).sum();
        int matched = 0;
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(labelsA.keySet());
        keys.addAll(labelsB.keySet());
        for (String key : keys) {
            matched += Math.min(labelsA.getOrDefault(key, 0), labelsB.getOrDefault(key, 0));
        }
        double agreement = total == 0 ? 0.0 : (2.0 * matched) / total;
        double difference = 1.0 - agreement;
        List<DiffItem> items = new ArrayList<>();
        if (total == 0) {
            items.add(new DiffItem("无数据", "要素", "", "", "两人都没有要素结果"));
            return new Agreement(agreement, difference, items);
        }
        for (String key : keys) {
            int countA = count(labelsA, key);
            int countB = count(labelsB, key);
            String boundary = key.split("\\|", 2)[0];
            if (countA == 0) {
                if (!hasBoundary(labelsB, boundary)) {
                    items.add(new DiffItem("标注边界", display(displayB, key), "", key, "仅乙标注"));
                }
            } else if (countB == 0) {
                if (!hasBoundary(labelsA, boundary)) {
                    items.add(new DiffItem("标注边界", display(displayA, key), key, "", "仅甲标注"));
                }
            }
        }
        Set<String> boundaries = new LinkedHashSet<>();
        for (String key : labelsA.keySet()) {
            String[] parts = key.split("\\|", 2);
            boundaries.add(parts[0]);
        }
        for (String key : labelsB.keySet()) {
            String[] parts = key.split("\\|", 2);
            boundaries.add(parts[0]);
        }
        for (String boundary : boundaries) {
            Set<String> typeA = labelsForBoundary(labelsA, boundary);
            Set<String> typeB = labelsForBoundary(labelsB, boundary);
            if (typeA.isEmpty() || typeB.isEmpty()) {
                continue;
            }
            if (!typeA.equals(typeB)) {
                items.add(new DiffItem("标签选择", display(displayA, boundary + "|" + typeA.iterator().next()),
                        String.join(",", typeA), String.join(",", typeB), "要素类型不一致"));
            }
        }
        return new Agreement(agreement, difference, items);
    }

    private void collect(Element element, Map<String, Integer> labels, Map<String, String> display) {
        if (element == null) {
            return;
        }
        String boundary = boundaryKey(element);
        String label = label(element);
        String key = boundary + "|" + label;
        labels.merge(key, 1, Integer::sum);
        display.putIfAbsent(key, element.paragraph() == null ? boundary : element.paragraph());
    }

    private Set<String> labelsForBoundary(Map<String, Integer> labels, String boundary) {
        Set<String> result = new LinkedHashSet<>();
        for (String key : labels.keySet()) {
            String[] parts = key.split("\\|", 2);
            if (parts[0].equals(boundary)) {
                result.add(parts[1]);
            }
        }
        return result;
    }

    private boolean hasBoundary(Map<String, Integer> labels, String boundary) {
        for (String key : labels.keySet()) {
            if (key.split("\\|", 2)[0].equals(boundary)) {
                return true;
            }
        }
        return false;
    }

    private String boundaryKey(Element element) {
        if (element.endOffset() > element.startOffset()) {
            return element.startOffset() + "-" + element.endOffset();
        }
        String paragraph = element.paragraph() == null ? "" : element.paragraph().trim();
        if (!paragraph.isEmpty()) {
            return paragraph;
        }
        String id = element.elementId();
        return id == null ? "" : id;
    }

    private String label(Element element) {
        String type = element.typeCode() == null ? "" : element.typeCode().trim();
        String subtype = element.subtype() == null ? "" : element.subtype().trim();
        return type + "/" + subtype;
    }

    private String identifier(Element element) {
        if (element.elementId() != null && !element.elementId().isBlank()) {
            return element.elementId();
        }
        if (element.paragraph() != null && !element.paragraph().isBlank()) {
            return element.paragraph();
        }
        return String.valueOf(element.sequence());
    }

    private int count(Map<String, Integer> labels, String key) {
        return labels.getOrDefault(key, 0);
    }

    private String display(Map<String, String> values, String key) {
        return values.getOrDefault(key, key);
    }

    private boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
