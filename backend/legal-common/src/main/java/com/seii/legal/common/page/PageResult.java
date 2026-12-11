package com.seii.legal.common.page;

import java.util.List;

public record PageResult<T>(List<T> records, long total, int page, int size) {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 20;
    /** 统一分页上限：任何入口的单页条数都不得超过该值，避免单请求拉取全表。 */
    public static final int MAX_SIZE = 100;

    public int totalPages() {
        return size <= 0 ? 0 : (int) Math.ceil((double) total / size);
    }

    public static <T> PageResult<T> empty(int page, int size) {
        return new PageResult<>(List.of(), 0L, normalizePage(page), normalizeSize(size));
    }

    public static int normalizePage(Integer page) {
        return page == null || page < 1 ? DEFAULT_PAGE : page;
    }

    public static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return DEFAULT_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }
}
