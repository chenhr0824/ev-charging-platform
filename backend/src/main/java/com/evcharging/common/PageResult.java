package com.evcharging.common;

import java.util.List;

/**
 * 统一分页响应。page 从 1 开始，pageSize 默认 20、范围 1-100。
 */
public record PageResult<T>(List<T> items, long total, int page, int pageSize) {
}
