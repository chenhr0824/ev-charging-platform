package com.evcharging.monitoring.dto;

import java.util.List;

/** 统一分页响应：items / total / page / pageSize。 */
public record PageResult<T>(List<T> items, long total, int page, int pageSize) {

    public static <T> PageResult<T> of(List<T> items, long total, int page, int pageSize) {
        return new PageResult<>(items, total, page, pageSize);
    }

    /** 把 1 基页码换算成 SQL 的 offset。 */
    public static int offset(int page, int pageSize) {
        return (Math.max(page, 1) - 1) * pageSize;
    }

    /** 页码与页长收敛到接口约定：page 从 1 开始，pageSize 默认 20、最大 100。 */
    public static int normalizePage(int page) {
        return page < 1 ? 1 : page;
    }

    public static int normalizePageSize(int pageSize) {
        if (pageSize < 1) {
            return 20;
        }
        return Math.min(pageSize, 100);
    }
}