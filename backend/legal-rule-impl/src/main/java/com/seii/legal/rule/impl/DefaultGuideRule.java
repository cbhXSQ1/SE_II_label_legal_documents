package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.guide.GuideRule;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultGuideRule implements GuideRule {

    private static final List<String> DEFAULT_NON_PROPOSITION_TYPES = List.of(
            "IS", "AS", "SS", "JG", "JD", "Non-O");
    private static final List<String> DEFAULT_PROPOSITION_TYPES = List.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final List<String> DEFAULT_RELATION_TYPES = List.of("S", "J", "M", "A", "I");
    private static final List<String> DEFAULT_DIAGRAM_RULES = List.of("实心圆", "空心圆", "带+圆", "/");

    private static final List<String> NON_PROPOSITION_PREFIXES = List.of(
            "非命题要素", "非命题类型", "非命题", "nonProposition", "non-proposition", "nonprop");
    private static final List<String> PROPOSITION_PREFIXES = List.of(
            "命题要素", "命题类型", "命题", "proposition", "prop");
    private static final List<String> RELATION_PREFIXES = List.of(
            "关系类型", "关系", "relations", "relation");
    private static final List<String> DIAGRAM_PREFIXES = List.of(
            "图示规则", "图示", "diagramRules", "diagram");

    public DefaultGuideRule() {
    }

    @Override
    public boolean canSaveVersion(String version, List<GuideVersion> existing) {
        if (version == null || version.isBlank()) {
            return false;
        }
        if (existing == null || existing.isEmpty()) {
            return true;
        }
        String candidate = version.trim();
        for (GuideVersion item : existing) {
            if (item != null && item.version() != null
                    && candidate.equalsIgnoreCase(item.version().trim())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public GuideContent readLabels(byte[] guideFile, String format) {
        Set<String> nonPropositionTypes = new LinkedHashSet<>();
        Set<String> propositionTypes = new LinkedHashSet<>();
        Set<String> relationTypes = new LinkedHashSet<>();
        Set<String> diagramRules = new LinkedHashSet<>();
        if (guideFile != null && guideFile.length > 0) {
            String text = new String(guideFile, StandardCharsets.UTF_8);
            for (String rawLine : text.split("\\R")) {
                String line = rawLine.replace("\uFEFF", "").trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                    continue;
                }
                collect(line, NON_PROPOSITION_PREFIXES, nonPropositionTypes, true);
                collect(line, PROPOSITION_PREFIXES, propositionTypes, true);
                collect(line, RELATION_PREFIXES, relationTypes, true);
                collect(line, DIAGRAM_PREFIXES, diagramRules, false);
            }
        }
        return new GuideContent(
                defaults(nonPropositionTypes, DEFAULT_NON_PROPOSITION_TYPES),
                defaults(propositionTypes, DEFAULT_PROPOSITION_TYPES),
                defaults(relationTypes, DEFAULT_RELATION_TYPES),
                defaults(diagramRules, DEFAULT_DIAGRAM_RULES));
    }

    @Override
    public void ensureReadOnly(GuideVersion version) {
    }

    @Override
    public void registerReference(String objectType, String objectId, String version) {
    }

    private static void collect(String line, List<String> prefixes, Set<String> target, boolean split) {
        for (String prefix : prefixes) {
            if (!line.regionMatches(true, 0, prefix, 0, prefix.length())) {
                continue;
            }
            String payload = line.substring(prefix.length()).trim();
            while (!payload.isEmpty()
                    && (payload.charAt(0) == ':' || payload.charAt(0) == '：'
                    || payload.charAt(0) == '=' || payload.charAt(0) == '-'
                    || payload.charAt(0) == '、')) {
                payload = payload.substring(1).trim();
            }
            if (payload.isEmpty()) {
                return;
            }
            if (split) {
                for (String value : payload.split("[,，、;；\\s]+")) {
                    if (!value.isBlank()) {
                        target.add(value.trim());
                    }
                }
            } else {
                target.add(payload);
            }
            return;
        }
    }

    private static List<String> defaults(Set<String> values, List<String> fallback) {
        return values.isEmpty() ? fallback : List.copyOf(new ArrayList<>(values));
    }
}
