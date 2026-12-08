package com.seii.legal.function.dto.annotation;

import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import java.util.List;

public record TaskGuideView(
        String version,
        String scope,
        boolean confirmed,
        List<GuideTypeItem> nonProps,
        List<GuideTypeItem> props,
        List<GuideRelationItem> relations,
        GuideDiagramRules diagramRules
) {
}
