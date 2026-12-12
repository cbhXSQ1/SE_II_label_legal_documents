package com.seii.legal.function.dto.adjudication;

/** 标注员提交的图示快照，供仲裁员裁定前对照。 */
public record SubmissionDiagramView(
        String annotatorId,
        String annotatorName,
        String diagramId,
        String diagramJson
) {
}
