package com.seii.legal.function.dto.publicquery;

import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import java.util.List;

/** 只读指南内容：供学生按练习绑定版本查看要素/关系定义。 */
public record GuideContentView(
        String version,
        String scope,
        List<GuideTypeItem> nonProps,
        List<GuideTypeItem> props,
        List<GuideRelationItem> relations,
        GuideDiagramRules diagramRules
) {
    public GuideContentView {
        if (nonProps == null) nonProps = List.of();
        if (props == null) props = List.of();
        if (relations == null) relations = List.of();
    }
}
