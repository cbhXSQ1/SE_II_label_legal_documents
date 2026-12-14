package com.seii.legal.data.repository;

import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.StoredFileMeta;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public interface FileRepository {
    String save(String fileName, String format, byte[] content, String uploaderId, LocalDateTime time, String type);

    Optional<StoredFile> find(String fileId);

    /** 批量读取元数据，不加载文件内容；默认实现供测试替身使用。 */
    default Map<String, StoredFileMeta> findMetaByIds(Collection<String> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Map.of();
        }
        return fileIds.stream()
                .distinct()
                .map(this::find)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toMap(StoredFile::fileId,
                        file -> new StoredFileMeta(file.fileId(), file.fileName(), file.format()),
                        (left, right) -> left));
    }

    void delete(String fileId);
}
