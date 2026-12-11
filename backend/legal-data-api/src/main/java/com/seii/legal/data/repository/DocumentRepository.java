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

    PageResult<Document> search(String keyword, SystemType system, int page, int size);

    void saveCaseInfo(String documentId, CaseInfo caseInfo, boolean autoParsed, boolean manualEdited, String operatorId, LocalDateTime time);

    Optional<CaseInfo> findCaseInfo(String documentId);

    void saveRangeChange(String documentId, String beforeRange, String afterRange, String operatorId, LocalDateTime time);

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
