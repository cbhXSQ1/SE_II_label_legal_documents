package com.seii.legal.function.dto.teachingadmin;

/**
 * 教学管理员申请列表查询条件。
 *
 * <p>{@code status} 支持 {@code PENDING}（待审批）、{@code ALL}（全部）、
 * {@code PROCESSED}（已处理，即非待审批）以及具体状态码；为空时等同全部。</p>
 */
public record ApplicationQuery(String status, Integer page, Integer size) {
}
