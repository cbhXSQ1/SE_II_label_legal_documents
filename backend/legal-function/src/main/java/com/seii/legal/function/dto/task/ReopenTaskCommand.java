package com.seii.legal.function.dto.task;

/**
 * 重开本轮命令。
 *
 * <p>{@code documentId} 为空时轮转任务下所有文书（兼容旧调用）；
 * 指定文书时只轮转该文书的当前轮，其他文书不受影响。{@code round} 为可选的目标轮次序号。</p>
 */
public record ReopenTaskCommand(Integer round, String reason, String documentId) {

    public ReopenTaskCommand(Integer round, String reason) {
        this(round, reason, null);
    }
}
