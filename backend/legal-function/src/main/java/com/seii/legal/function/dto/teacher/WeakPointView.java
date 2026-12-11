package com.seii.legal.function.dto.teacher;

/**
 * 薄弱知识点读模型：给名称而不是 UUID，同时保留 pointId 供筛选。
 * bestScore 为 null 表示该知识点还没有作答记录。
 */
public record WeakPointView(String pointId, String pointName, Double bestScore) {
}
