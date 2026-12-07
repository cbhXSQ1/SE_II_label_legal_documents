package com.seii.legal.rule.export;

import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import java.util.List;

public interface ExportRule {
    String assemble(FinalVersion version, String selection);

    String toJson(ExportPackageContext context);

    /**
     * 生成可被 Excel 直接打开的表格文本（制表符分隔）。导出包中的 Excel 文件与再导入使用的机器可读表格都以此为准。
     */
    String toExcel(ExportPackageContext context);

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
            String content,
            List<Submission> submissions,
            CutVersion cutVersion,
            List<Element> elements,
            List<Relation> relations,
            Diagram diagram
    ) {
        public ExportPackageContext(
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
                String content) {
            this(version, taskId, taskName, guideVersion, documentIds, documentId, documentTitle,
                    annotators, arbiter, guide, exportedAt, dataFormat, diagramFormat, content,
                    List.of(), null, List.of(), List.of(), null);
        }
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
            List<String> warnings,
            String fingerprint
    ) {
        public ImportPreview(
                String taskName,
                int documentCount,
                int submissionCount,
                boolean guideVersionMatch,
                List<String> errors) {
            this(taskName, documentCount, submissionCount, guideVersionMatch, errors,
                    null, null, null, null, null, List.of(), List.of(), List.of(),
                    null, null, null, List.of(), null);
        }
    }
}
