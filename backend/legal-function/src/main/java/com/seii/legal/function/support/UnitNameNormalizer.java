package com.seii.legal.function.support;

import java.text.Normalizer;
import java.util.Locale;

/** 单位名称归一化：用于“其他（新单位）”的查重与唯一约束。 */
public final class UnitNameNormalizer {

    private UnitNameNormalizer() {
    }

    public static String normalize(String value) {
        if (value == null) return "";
        String text = Normalizer.normalize(value, Normalizer.Form.NFKC);
        text = text.trim().replaceAll("\\s+", " ");
        return text.toLowerCase(Locale.ROOT);
    }
}
