package com.seii.legal.data.repository;

import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Document;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface DocumentRepository {
    String save(Document document);

    Optional<Document> findById(String documentId);

    Optional<Document> findByCaseNo(String caseNo);

    /** 按上传文件反查文书；默认实现兼容测试替身。 */
    default Optional<Document> findByFileId(String fileId) {
        return Optional.empty();
    }

    /** 管理端全量检索：不做归属过滤，只允许管理员入口调用。 */
    PageResult<Document> search(String keyword, SystemType system, int page, int size);

    /**
     * 业务端可见范围检索：返回与对象级读权限一致的文书。
     *
     * <p>账号可见的文书 = 自己上传的文书 + 自己发布任务引用过的文书（includeOwnTasks）
     * + 自己班级题目引用过的文书（includeOwnClasses）。测试替身默认退化为
     * {@link #search(String, SystemType, int, int)}，生产实现必须覆盖。</p>
     */
    default PageResult<Document> searchVisible(
            String keyword,
            SystemType system,
            String accountId,
            boolean includeOwnTasks,
            boolean includeOwnClasses,
            int page,
            int size) {
        return search(keyword, system, page, size);
    }

    /** 文书是否已在自己班级的教学题目中引用，用于教师侧对象级授权。 */
    default boolean isTeachingDocumentVisibleTo(String documentId, String teacherId) {
        return false;
    }

    void saveCaseInfo(String documentId, CaseInfo caseInfo, boolean autoParsed, boolean manualEdited, String operatorId, LocalDateTime time);

    Optional<CaseInfo> findCaseInfo(String documentId);

    void saveRangeChange(String documentId, String beforeRange, String afterRange, String operatorId, LocalDateTime time);

    /** 任务管理者/上传者手工修正自动提取的裁判理由原文。 */
    default void updateReasonText(String documentId, String reasonText) {
    }

    /** 是否已被任务引用；默认实现返回 false，兼容测试替身。 */
    default boolean isReferenced(String documentId) {
        return false;
    }

    /** 是否已作废（软删除）；默认实现返回 false。 */
    default boolean isArchived(String documentId) {
        return false;
    }

    /** 作废已引用的文书，保留历史数据；默认空实现。 */
    default void archive(String documentId, String operatorId, String reason, LocalDateTime time) {
    }

    /** 删除未被任务引用的文书；默认空实现，兼容测试替身。 */
    default void delete(String documentId) {
    }

    /**
     * 引用该文书的全部任务，用于文书对象级授权。
     * 默认返回空列表，兼容测试替身；生产实现按 document_ids JSON 匹配。
     */
    default List<AnnotationTask> findReferencingTasks(String documentId) {
        return List.of();
    }

    /**
     * 该文书是否被教师本人班级的教学题目引用。
     * 默认返回 false，兼容测试替身；归属无法确认时调用方必须拒绝。
     */
    default boolean isTeachingDocumentOwnedBy(String documentId, String teacherId) {
        return false;
    }
}
