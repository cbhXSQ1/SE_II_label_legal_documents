package com.seii.legal.data.repository;

import com.seii.legal.data.entity.GuideDocument;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import java.util.List;
import java.util.Optional;

public interface GuideRepository {
    Optional<GuideVersion> findVersion(String version);

    /** 可用于新任务/新材料的版本（ACTIVE、兼容旧 AVAILABLE），按导入时间倒序。 */
    List<GuideVersion> findAvailable();

    /** 全部版本（含 ARCHIVED），用于版本生命周期展示与“当前生效版本”计算。 */
    List<GuideVersion> findAll();

    String saveVersion(GuideVersion version);

    /** 某指南版本被任务、材料、练习、题目引用的总次数；>0 时禁止删除。 */
    default int countReferences(String version) {
        throw new UnsupportedOperationException("指南引用统计未实现");
    }

    /** 删除未被任何业务对象引用的指南版本。 */
    default void deleteVersion(String version) {
        throw new UnsupportedOperationException("指南版本删除未实现");
    }

    void saveReference(String objectType, String objectId, String version);

    Optional<String> findReference(String objectType, String objectId);

    void saveReadingRecord(ReadingRecord record);

    Optional<ReadingRecord> findReadingRecord(String userId, String version);

    /** 指南完整文档（网页预览 HTML 缓存）。 */
    default Optional<GuideDocument> findDocument(String version) {
        return Optional.empty();
    }

    default void saveDocument(GuideDocument document) {
        // 测试替身默认忽略文档缓存
    }
}
