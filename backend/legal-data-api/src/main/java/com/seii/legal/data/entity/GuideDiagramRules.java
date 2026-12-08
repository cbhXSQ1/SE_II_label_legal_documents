package com.seii.legal.data.entity;

import java.util.List;
import java.util.Map;

/**
 * 图示规则：命题节点样式 + 关系节点/连线样式 + 图例。
 */
public record GuideDiagramRules(
        Map<String, GuideNodeRule> nodes,
        Map<String, GuideEdgeRule> edges,
        List<String> legend
) {
}
