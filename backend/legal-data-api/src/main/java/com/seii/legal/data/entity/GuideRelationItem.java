package com.seii.legal.data.entity;

/**
 * 指南中的一个关系类型。
 *
 * @param code        关系代码，例如 S、A、J、M、I
 * @param name        中文名称
 * @param lineStyle   连线样式：solid / dashed / dotted / none
 * @param arrow       是否带箭头
 * @param color       连线颜色
 * @param formal      形式化表达，例如 S(pi, pj)
 * @param description 指南中的结构说明
 */
public record GuideRelationItem(
        String code,
        String name,
        String lineStyle,
        boolean arrow,
        String color,
        String formal,
        String description
) {
    public GuideRelationItem(String code, String name) {
        this(code, name, "solid", true, "#909399", null, null);
    }
}
