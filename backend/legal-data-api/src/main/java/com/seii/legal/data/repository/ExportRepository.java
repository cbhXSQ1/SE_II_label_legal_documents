package com.seii.legal.data.repository;

import com.seii.legal.data.entity.ExportFile;
import com.seii.legal.data.entity.ExportRecord;
import com.seii.legal.data.entity.ImportPreviewRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ExportRepository {
    String saveRecord(ExportRecord record, String requestId);

    String saveFile(ExportFile file, String exportId);

    List<ExportRecord> findRecords(String taskId);

    String saveImportPreview(ImportPreviewRecord preview);

    Optional<ImportPreviewRecord> findImportPreview(String taskId);

    void deleteImportPreview(String taskId);

    /**
     * 导出包指纹是否已经导入过（用于给出明确业务提示）。
     */
    boolean importFingerprintExists(String fingerprint);

    /**
     * 抢占导出包指纹。依赖主键唯一约束保证并发导入同一导出包时只有一次成功。
     *
     * @return 抢占成功返回 true；已经存在相同指纹返回 false
     */
    boolean claimImportFingerprint(String fingerprint, String importerId, String sourceFileId, LocalDateTime time);

    /**
     * 导入草稿创建成功后，把指纹记录关联到新建任务。
     */
    void bindImportFingerprint(String fingerprint, String taskId);
}
