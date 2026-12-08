package com.seii.legal.data.entity;

/**
 * 指南中的一个要素类型。
 *
 * @param code        系统内部使用的代码，例如 SF、GM-L、Non-O
 * @param name        指南中给出的中文名称
 * @param group       分组，例如“事实”“个别规范”“一般规范”
 * @param description 指南中的定义说明，可为空
 */
public record GuideTypeItem(String code, String name, String group, String description) {

    public GuideTypeItem(String code, String name) {
        this(code, name, null, null);
    }

    public GuideTypeItem(String code, String name, String group) {
        this(code, name, group, null);
    }
}
