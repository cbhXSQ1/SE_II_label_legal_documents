package com.seii.legal.function.dto.export;

public record ExportResult(
        String exportId,
        String downloadUrl,
        String fileName
) {
}
