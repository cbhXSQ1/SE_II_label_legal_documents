package com.seii.legal.function.dto.task;

import java.util.List;

public record TaskListView(
        List<TaskListItem> tasks,
        long total,
        int page,
        int size
) {
    /** 兼容只传任务列表的旧调用。 */
    public TaskListView(List<TaskListItem> tasks) {
        this(tasks, tasks == null ? 0 : tasks.size(), 1, tasks == null ? 0 : tasks.size());
    }
}
