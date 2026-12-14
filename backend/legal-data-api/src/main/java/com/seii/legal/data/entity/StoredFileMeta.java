package com.seii.legal.data.entity;

/** 文件元数据：列表页只需要文件名/格式，不加载 LONGBLOB 正文。 */
public record StoredFileMeta(
        String fileId,
        String fileName,
        String format
) {
}
