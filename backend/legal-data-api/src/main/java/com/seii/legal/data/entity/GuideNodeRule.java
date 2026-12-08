package com.seii.legal.data.entity;

/**
 * 命题节点图示规则。
 *
 * @param shape 节点形状：rect / circle / diamond
 * @param fill  填充方式：solid / hollow / light / none
 * @param color 主题色
 * @param label 图例显示名称
 */
public record GuideNodeRule(String shape, String fill, String color, String label) {
}
