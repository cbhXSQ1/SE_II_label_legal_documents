package com.seii.legal.rule.export;

import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import java.util.List;

public interface ExportRule {
    String assemble(FinalVersion version, String selection);

    String toJson(FinalVersion version);

    String toExcel(FinalVersion version);

    boolean fileNameExists(String fileName, List<String> existing);

    byte[] toPackage(ExportPackageContext context);

    ImportPreview parseImport(byte[] file, String currentGuideVersion);

    record Annotator(String id, String name) {
    }

    record ExportPackageContext(
            FinalVersion version,
            String taskId,
            String taskName,
            String guideVersion,
            List<String> documentIds,
            String documentId,
            String documentTitle,
            List<Annotator> annotators,
            Annotator arbiter,
            GuideVersion guide,
            String exportedAt,
            String dataFormat,
            String diagramFormat,
            String content
    ) {
    }

    record ImportPreview(
            String taskName,
            int documentCount,
            int submissionCount,
            boolean guideVersionMatch,
            List<String> errors,
            String taskId,
            String guideVersion,
            String currentGuideVersion,
            String documentId,
            String documentTitle,
            List<String> documentIds,
            List<String> annotatorIds,
            List<String> annotatorNames,
            String arbiterId,
            String arbiterName,
            String exportedAt,
            List<String> warnings
    ) {
        public ImportPreview(
                String taskName,
                int documentCount,
                int submissionCount,
                boolean guideVersionMatch,
                List<String> errors) {
            this(taskName, documentCount, submissionCount, guideVersionMatch, errors,
                    null, null, null, null, null, List.of(), List.of(), List.of(),
                    null, null, null, List.of());
        }
    }
}
