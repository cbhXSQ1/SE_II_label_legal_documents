package com.seii.legal.data.entity;

import java.time.LocalDateTime;
import java.util.List;

public record GuideVersion(
        String version,
        String scope,
        LocalDateTime importedAt,
        String operatorId,
        String status,
        List<GuideTypeItem> nonPropositionTypes,
        List<GuideTypeItem> propositionTypes,
        List<GuideRelationItem> relationTypes,
        GuideDiagramRules diagramRules,
        String fileId
) {
}
