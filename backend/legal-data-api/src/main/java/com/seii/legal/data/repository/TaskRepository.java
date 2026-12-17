package com.seii.legal.data.repository;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskAssignment;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskProgress;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TaskRepository {
    String save(AnnotationTask task);

    Optional<AnnotationTask> findById(String taskId);

    void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time);

    void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time);

    /** 删除草稿任务及其轮次、变更日志；仅应在草稿状态调用。 */
    default void delete(String taskId) {
        throw new UnsupportedOperationException("当前任务仓储不支持删除任务");
    }

    void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time);

    Optional<TaskAssignment> findAssignment(String taskId);

    String saveRound(TaskRound round);

    Optional<TaskRound> findRound(String roundId);

    Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type);

    List<TaskRound> findRounds(String taskId, String documentId);

    void closeRound(String roundId, LocalDateTime time);

    /** 重新打开指定轮次（退回上游时复用历史轮次）；默认实现兼容测试替身。 */
    default void reopenRound(String roundId) {
    }

    /** 本轮裁定是否已正式提交（提交后冻结修改）。默认实现兼容测试替身。 */
    default boolean isRoundSubmitted(String roundId) {
        return false;
    }

    /** 记录本轮裁定正式提交。 */
    default void markRoundSubmitted(String roundId, String taskId, String documentId,
                                    String roundType, String submittedBy, LocalDateTime time) {
    }

    /** 删除本轮裁定提交记录（供退回、重开等内部流转使用）。 */
    default void withdrawRoundSubmission(String roundId, LocalDateTime time) {
    }

    PageResult<AnnotationTask> findByManager(String managerId, int page, int size);

    PageResult<AnnotationTask> findByArbiter(String arbiterId, int page, int size);

    PageResult<AnnotationTask> findByAnnotator(String annotatorId, int page, int size);

    PageResult<AnnotationTask> findAll(SystemType system, int page, int size);

    /** 带关键字（任务名称/说明）过滤的分页查询，默认实现忽略关键字以兼容既有仓储。 */
    default PageResult<AnnotationTask> findByManager(String managerId, String keyword, int page, int size) {
        return findByManager(managerId, page, size);
    }

    default PageResult<AnnotationTask> findByArbiter(String arbiterId, String keyword, int page, int size) {
        return findByArbiter(arbiterId, page, size);
    }

    default PageResult<AnnotationTask> findByAnnotator(String annotatorId, String keyword, int page, int size) {
        return findByAnnotator(annotatorId, page, size);
    }

    default PageResult<AnnotationTask> findAll(SystemType system, String keyword, int page, int size) {
        return findAll(system, page, size);
    }

    TaskProgress findProgress(String taskId);

    /** 账号是否为包含该文书的任务参与者（发布者/标注员/仲裁员）；默认实现兼容测试替身。 */
    default boolean isDocumentParticipant(String accountId, String documentId) {
        return false;
    }

    void saveChangeLog(TaskChangeLog log);
}
