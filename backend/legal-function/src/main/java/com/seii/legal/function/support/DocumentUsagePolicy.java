package com.seii.legal.function.support;

import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.repository.DocumentRepository;
import org.springframework.stereotype.Component;

/**
 * 业务对象引用文书时的归属校验。
 *
 * <p>“谁能读一篇文书”和“谁能把这篇文书放进任务/题目”必须是同一套规则。
 * 历史实现只在读取时按“存在一个引用任务”判权，却允许任何人新建任务任意引用文书，
 * 导致先伪造引用、再由引用获得读写权的水平越权。这里把“可使用”收敛为：</p>
 *
 * <ul>
 *   <li>任务管理者：自己上传的文书，或自己已发布任务中已引用的文书（兼容历史任务）；</li>
 *   <li>教师：自己上传的教学文书，或自己班级题目中已引用的教学文书。</li>
 * </ul>
 */
@Component
public class DocumentUsagePolicy {

    private final DocumentRepository documentRepository;

    public DocumentUsagePolicy(DocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    /** 返回 null 表示可用，否则返回给用户看的原因。 */
    public String taskDocumentError(String accountId, String documentId) {
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return "文书不存在";
        }
        if (documentRepository.isArchived(documentId)) {
            return "文书已作废，不能用于任务";
        }
        if (accountId != null && accountId.equals(document.uploaderId())) {
            return null;
        }
        boolean referencedByOwnTask = documentRepository.findReferencingTasks(documentId).stream()
                .anyMatch(task -> task != null && accountId != null
                        && accountId.equals(task.publisherId()));
        return referencedByOwnTask ? null : "只能使用自己上传或自己任务已引用的文书";
    }

    /** 返回 null 表示可用，否则返回给用户看的原因。 */
    public String teachingDocumentError(String accountId, String documentId) {
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return "文书不存在";
        }
        if (document.sourceSystem() != SystemType.TEACHING) {
            return "只能使用教学系统文书";
        }
        if (documentRepository.isArchived(documentId)) {
            return "文书已作废，不能用于题目";
        }
        if (accountId != null && accountId.equals(document.uploaderId())) {
            return null;
        }
        boolean referencedByOwnClass = documentRepository.isTeachingDocumentVisibleTo(
                documentId, accountId);
        return referencedByOwnClass ? null : "只能使用自己上传或自己班级已引用的教学文书";
    }
}
