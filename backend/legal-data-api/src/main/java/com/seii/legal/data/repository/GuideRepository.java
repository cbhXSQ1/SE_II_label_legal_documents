package com.seii.legal.data.repository;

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

    void saveReference(String objectType, String objectId, String version);

    Optional<String> findReference(String objectType, String objectId);

    void saveReadingRecord(ReadingRecord record);

    Optional<ReadingRecord> findReadingRecord(String userId, String version);
}
