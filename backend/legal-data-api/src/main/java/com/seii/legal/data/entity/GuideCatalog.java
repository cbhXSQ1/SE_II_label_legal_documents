package com.seii.legal.data.entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 指南 v1.2 的默认内容。用于旧版指南数据的兼容、解析失败时的兜底，
 * 以及新建指南版本时补齐缺失项。
 */
public final class GuideCatalog {

    private static final List<GuideTypeItem> NON_PROPOSITIONS = List.of(
            new GuideTypeItem("IS", "争议焦点", "非命题",
                    "用来刻画法院对案件争议的概括表达，并非一方的主张或意见。"),
            new GuideTypeItem("AS", "态度声明", "非命题", "法院对相关主张态度的表达。"),
            new GuideTypeItem("SS", "总结性陈述", "非命题", "法院最后对整体说理的总结。"),
            new GuideTypeItem("JG", "判决依据", "非命题", "在总结性陈述后法院作出判决的依据。"),
            new GuideTypeItem("JD", "判决结果", "非命题", "法院最终做出的裁判决定。"),
            new GuideTypeItem("Non-O", "其他非论证成分", "非命题", "不能归类到前述非论证成分的类型。"));

    private static final List<GuideTypeItem> PROPOSITIONS = List.of(
            new GuideTypeItem("SF", "个别事实判断", "事实",
                    "关于案件中个别对象的事实判断，正确性依赖于具体的个案事实。"),
            new GuideTypeItem("GF", "一般事实判断", "事实",
                    "为规范适用提供经验或背景支撑，具有类案的可重复适用性。"),
            new GuideTypeItem("SM", "个别规范判断", "个别规范",
                    "具体相关主体做出的具有法律意义的评价判断。"),
            new GuideTypeItem("SM-C", "合同及合同解释", "个别规范",
                    "来源于合同条款或对合同条款的规范性解释。"),
            new GuideTypeItem("GM", "一般规范判断", "一般规范",
                    "构成法律论证的规范基础，是连接个案事实与裁判结论的核心要素。"),
            new GuideTypeItem("GM-L", "法律条文", "一般规范",
                    "对权威性规范性文件内容的直接引用或完全转述。"),
            new GuideTypeItem("GM-I", "法律解释", "一般规范",
                    "对法律条文含义、适用范围或适用条件所作的解释性判断。"),
            new GuideTypeItem("GM-U", "习惯与行业惯例", "一般规范",
                    "来源于社会习惯、交易习惯或行业通行规则的规范性判断。"),
            new GuideTypeItem("GM-M", "道德与价值观念", "一般规范",
                    "基于价值判断、公序良俗或基本原则作出的规范性判断。"),
            new GuideTypeItem("GM-O", "其他规范判断", "一般规范",
                    "无法稳定归入其他类型的一般规范判断。"));

    private static final List<GuideRelationItem> RELATIONS = List.of(
            new GuideRelationItem("S", "支持关系", "solid", true, "#303133", "S(pi, pj)",
                    "任意两个命题之间的有序对，前者支持后者。"),
            new GuideRelationItem("A", "反对关系", "solid", true, "#303133", "A(po, pc)",
                    "任意两个命题之间的有序对，前者反对后者。"),
            new GuideRelationItem("J", "组合关系", "solid", false, "#409eff", "J(p1, p2, …, pn)",
                    "多个命题之间的合取结构。"),
            new GuideRelationItem("M", "匹配关系", "solid", true, "#409eff", "M(ps, pg)",
                    "个别判断与一般判断之间的有序对。"),
            new GuideRelationItem("I", "同一关系", "solid", false, "#606266", "I(p1, p2, …, pn)",
                    "多个命题语义等同。"));

    private static final Map<String, GuideTypeItem> TYPE_BY_CODE;
    private static final Map<String, GuideRelationItem> RELATION_BY_CODE;
    private static final GuideDiagramRules DIAGRAM_RULES;

    static {
        Map<String, GuideTypeItem> types = new LinkedHashMap<>();
        for (GuideTypeItem item : NON_PROPOSITIONS) {
            types.put(item.code(), item);
        }
        for (GuideTypeItem item : PROPOSITIONS) {
            types.put(item.code(), item);
        }
        TYPE_BY_CODE = Map.copyOf(types);

        Map<String, GuideRelationItem> relations = new LinkedHashMap<>();
        for (GuideRelationItem item : RELATIONS) {
            relations.put(item.code(), item);
        }
        RELATION_BY_CODE = Map.copyOf(relations);

        Map<String, GuideNodeRule> nodes = new LinkedHashMap<>();
        for (GuideTypeItem item : PROPOSITIONS) {
            nodes.put(item.code(), new GuideNodeRule("rect", "light", "#409eff", item.name()));
        }
        Map<String, GuideEdgeRule> edges = new LinkedHashMap<>();
        edges.put("S", new GuideEdgeRule("solid", true, "#303133", "circle", "solid", "支持关系"));
        edges.put("A", new GuideEdgeRule("solid", true, "#303133", "circle", "hollow", "反对关系"));
        edges.put("J", new GuideEdgeRule("solid", false, "#409eff", "circle", "plus", "组合关系"));
        edges.put("M", new GuideEdgeRule("solid", true, "#409eff", "circle", "plus", "匹配关系"));
        edges.put("I", new GuideEdgeRule("solid", false, "#606266", "square", "slash", "同一关系"));
        DIAGRAM_RULES = new GuideDiagramRules(Map.copyOf(nodes), Map.copyOf(edges), List.of(
                "实心圆：支持关系节点，箭头指向被支持命题",
                "空心圆：反对关系节点，箭头指向被反对命题",
                "“+”圆：组合或匹配关系节点",
                "“/”矩形：同一关系"));
    }

    private GuideCatalog() {
    }

    public static List<GuideTypeItem> nonPropositionTypes() {
        return NON_PROPOSITIONS;
    }

    public static List<GuideTypeItem> propositionTypes() {
        return PROPOSITIONS;
    }

    public static List<GuideRelationItem> relationTypes() {
        return RELATIONS;
    }

    public static GuideDiagramRules diagramRules() {
        return DIAGRAM_RULES;
    }

    public static GuideTypeItem type(String code) {
        return code == null ? null : TYPE_BY_CODE.get(code);
    }

    public static GuideRelationItem relation(String code) {
        return code == null ? null : RELATION_BY_CODE.get(code);
    }

    public static String groupOf(String code) {
        GuideTypeItem item = type(code);
        if (item != null) {
            return item.group();
        }
        if (code == null) {
            return null;
        }
        if (code.startsWith("GM")) {
            return "一般规范";
        }
        if (code.startsWith("SM")) {
            return "个别规范";
        }
        if (code.startsWith("S") || code.startsWith("G")) {
            return "事实";
        }
        return null;
    }

    public static String displayName(String code) {
        GuideTypeItem item = type(code);
        if (item != null) {
            return item.name();
        }
        GuideRelationItem relation = relation(code);
        return relation == null ? code : relation.name();
    }

    public static List<GuideTypeItem> withMissingPropositions(List<GuideTypeItem> values) {
        return withMissing(values, PROPOSITIONS);
    }

    public static List<GuideTypeItem> withMissingNonPropositions(List<GuideTypeItem> values) {
        return withMissing(values, NON_PROPOSITIONS);
    }

    public static List<GuideRelationItem> withMissingRelations(List<GuideRelationItem> values) {
        Map<String, GuideRelationItem> merged = new LinkedHashMap<>();
        if (values != null) {
            for (GuideRelationItem item : values) {
                if (item != null && item.code() != null && !item.code().isBlank()) {
                    merged.put(item.code(), item);
                }
            }
        }
        for (GuideRelationItem item : RELATIONS) {
            merged.putIfAbsent(item.code(), item);
        }
        return List.copyOf(new ArrayList<>(merged.values()));
    }

    private static List<GuideTypeItem> withMissing(List<GuideTypeItem> values, List<GuideTypeItem> defaults) {
        Map<String, GuideTypeItem> merged = new LinkedHashMap<>();
        if (values != null) {
            for (GuideTypeItem item : values) {
                if (item != null && item.code() != null && !item.code().isBlank()) {
                    merged.put(item.code(), item);
                }
            }
        }
        for (GuideTypeItem item : defaults) {
            merged.putIfAbsent(item.code(), item);
        }
        return List.copyOf(new ArrayList<>(merged.values()));
    }
}
