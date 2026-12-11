package com.seii.legal.rule.guide;

import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import java.util.List;

public interface GuideRule {
    boolean canSaveVersion(String version, List<GuideVersion> existing);

    /**
     * 兼容入口：只返回解析内容。解析校验（数量/警告/错误）请使用 {@link #parseLabels(byte[], String)}。
     */
    GuideContent readLabels(byte[] guideFile, String format);

    /**
     * 严格解析指南文件：不填充默认标签；零标签、缺少要素/关系、代码冲突都通过 errors 返回。
     */
    GuideParseResult parseLabels(byte[] guideFile, String format);

    void ensureReadOnly(GuideVersion version);

    void registerReference(String objectType, String objectId, String version);

    record GuideContent(
            List<GuideTypeItem> nonPropositionTypes,
            List<GuideTypeItem> propositionTypes,
            List<GuideRelationItem> relationTypes,
            GuideDiagramRules diagramRules
    ) {
    }

    record GuideParseResult(
            GuideContent content,
            int parsedCount,
            List<String> warnings,
            List<String> errors
    ) {
        public boolean hasErrors() {
            return errors != null && !errors.isEmpty();
        }

        public boolean canSave() {
            return parsedCount > 0 && !hasErrors();
        }
    }
}
