package com.evcharging.common;

public final class PageSupport {
    private PageSupport() {
    }

    public static int page(Integer page) {
        int value = page == null ? 1 : page;
        if (value < 1) {
            throw BusinessException.validation("page 从 1 开始");
        }
        return value;
    }

    public static int pageSize(Integer pageSize) {
        int value = pageSize == null ? 20 : pageSize;
        if (value < 1 || value > 100) {
            throw BusinessException.validation("pageSize 必须在 1-100 之间");
        }
        return value;
    }

    public static int offset(int page, int pageSize) {
        return (page - 1) * pageSize;
    }
}
