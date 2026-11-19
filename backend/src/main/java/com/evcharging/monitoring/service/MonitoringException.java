package com.evcharging.monitoring.service;

import org.springframework.http.HttpStatus;

/**
 * C 模块业务异常。错误码按《业务接口规范》2.3 节统一：
 * 400 VALIDATION_ERROR / 404 RESOURCE_NOT_FOUND / 403 FORBIDDEN / 409 STATE_CONFLICT。
 */
public class MonitoringException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public MonitoringException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /** 404 资源不存在。 */
    public static MonitoringException notFound(String message) {
        return new MonitoringException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", message);
    }

    /** 400 参数、枚举、精度或时间范围错误。 */
    public static MonitoringException invalid(String message) {
        return new MonitoringException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    /** 400 时间区间错误。 */
    public static MonitoringException invalidTimeRange(String message) {
        return new MonitoringException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", message);
    }

    /** 409 非法状态动作，可用细码覆盖（如 ACTIVE_WORK_ORDER_EXISTS）。 */
    public static MonitoringException stateConflict(String message) {
        return new MonitoringException(HttpStatus.CONFLICT, "STATE_CONFLICT", message);
    }

    public static MonitoringException stateConflict(String code, String message) {
        return new MonitoringException(HttpStatus.CONFLICT, code, message);
    }

    /** 403 权限或角色不足。 */
    public static MonitoringException forbidden(String message) {
        return new MonitoringException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}