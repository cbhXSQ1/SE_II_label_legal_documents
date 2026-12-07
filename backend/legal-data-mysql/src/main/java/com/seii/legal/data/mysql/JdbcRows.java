package com.seii.legal.data.mysql;

import com.seii.legal.common.page.PageResult;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

final class JdbcRows {
    private JdbcRows() {}

    static String id(String supplied) {
        return supplied == null || supplied.isBlank() ? UUID.randomUUID().toString() : supplied;
    }

    // The FROM and ORDER BY fragments are fixed by the repository. User values are bound separately.
    static <T> PageResult<T> page(JdbcTemplate jdbc, RowMapper<T> mapper, String from,
                                  String order, int page, int size, Object... filters) {
        if (page < 1 || size < 1) throw new IllegalArgumentException("页码和页大小必须为正数");
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Long.class, filters);
        Object[] args = Arrays.copyOf(filters, filters.length + 2);
        args[filters.length] = size;
        args[filters.length + 1] = (long) (page - 1) * size;
        var records = jdbc.query("SELECT * FROM " + from + " ORDER BY " + order + " LIMIT ? OFFSET ?", mapper, args);
        return new PageResult<>(records, total, page, size);
    }
}
