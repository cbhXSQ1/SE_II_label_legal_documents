package com.seii.legal.rule.impl;

import com.seii.legal.rule.common.CommonRule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultCommonRule implements CommonRule {

    private static final Set<String> READABLE_FORMATS = Set.of(
            "doc", "docx", "pdf", "txt", "xlsx", "xls", "csv", "json", "zip", "png", "jpg", "svg");
    private static final Object ABSENT = new Object();

    public DefaultCommonRule() {
    }

    @Override
    public List<String> missingFields(Object form, List<String> required) {
        if (required == null || required.isEmpty()) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        if (form == null) {
            missing.addAll(required);
            return missing;
        }
        for (String field : required) {
            if (field == null || field.isBlank()) {
                continue;
            }
            Object value = read(form, field);
            if (value == ABSENT || isBlank(value)) {
                missing.add(field);
            }
        }
        return missing;
    }

    @Override
    public boolean readableFile(String fileName, String format) {
        String extension = extensionOf(fileName);
        if (extension == null) {
            extension = extensionOf(format);
        }
        if (extension == null) {
            extension = format == null ? null : format.trim().toLowerCase(Locale.ROOT);
        }
        return extension != null && READABLE_FORMATS.contains(extension);
    }

    @Override
    public String percent(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0.0%";
        }
        return String.format(Locale.ROOT, "%.1f%%", value * 100.0);
    }

    @Override
    public boolean duplicateRequest(String requestId, List<String> processed) {
        if (requestId == null || requestId.isBlank() || processed == null) {
            return false;
        }
        for (String item : processed) {
            if (requestId.equals(item)) {
                return true;
            }
        }
        return false;
    }

    private static Object read(Object form, String field) {
        if (form instanceof Map<?, ?> map) {
            return map.containsKey(field) ? map.get(field) : ABSENT;
        }
        try {
            Method accessor = form.getClass().getMethod(field);
            if (accessor.getParameterCount() == 0) {
                return accessor.invoke(form);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        String capitalized = field.substring(0, 1).toUpperCase(Locale.ROOT) + field.substring(1);
        for (String name : List.of("get" + capitalized, "is" + capitalized)) {
            try {
                Method getter = form.getClass().getMethod(name);
                if (getter.getParameterCount() == 0) {
                    return getter.invoke(form);
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        try {
            Field member = form.getClass().getField(field);
            return member.get(form);
        } catch (ReflectiveOperationException ignored) {
            return ABSENT;
        }
    }

    private static boolean isBlank(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof CharSequence text) {
            return text.toString().isBlank();
        }
        if (value instanceof Collection<?> collection) {
            return collection.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (value instanceof Optional<?> optional) {
            return optional.isEmpty();
        }
        if (value.getClass().isArray()) {
            return java.lang.reflect.Array.getLength(value) == 0;
        }
        return false;
    }

    private static String extensionOf(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        int dot = trimmed.lastIndexOf('.');
        if (dot < 0 || dot == trimmed.length() - 1) {
            return null;
        }
        return trimmed.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
