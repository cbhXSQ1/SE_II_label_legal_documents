package com.seii.legal.function.support;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnnotationTask;

public interface TaskQueryStrategy {

    IdentityType supportedIdentity();

    PageResult<AnnotationTask> queryMyTasks(String accountId, SystemType system, int page, int size);

    /** 带关键字过滤的分页查询，默认忽略关键字以兼容既有策略实现。 */
    default PageResult<AnnotationTask> queryMyTasks(String accountId, SystemType system, String keyword,
                                                    int page, int size) {
        return queryMyTasks(accountId, system, page, size);
    }
}
