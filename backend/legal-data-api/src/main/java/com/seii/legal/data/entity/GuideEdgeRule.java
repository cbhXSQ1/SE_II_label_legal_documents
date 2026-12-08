package com.seii.legal.data.entity;

/**
 * 关系连线与关系节点图示规则。
 *
 * @param lineStyle 连线样式：solid / dashed / dotted / none
 * @param arrow     是否使用有向箭头
 * @param color     主题色
 * @param nodeShape 关系节点形状：circle / square
 * @param nodeFill  关系节点填充：solid / hollow / plus / slash / none
 * @param label     图例显示名称
 */
public record GuideEdgeRule(
        String lineStyle,
        boolean arrow,
        String color,
        String nodeShape,
        String nodeFill,
        String label
) {
}
