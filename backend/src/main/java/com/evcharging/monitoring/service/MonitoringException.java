package com.evcharging.monitoring.service;

import org.springframework.http.HttpStatus;

/** C 模块业务异常，携带 HTTP 状态与稳定错误码。 */
public class MonitoringException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public MonitoringException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static MonitoringException notFound(String message) {
        return new MonitoringException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    public static MonitoringException badRequest(String code, String message) {
        return new MonitoringException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static MonitoringException conflict(String code, String message) {
        return new MonitoringException(HttpStatus.CONFLICT, code, message);
    }

    public static MonitoringException forbidden(String code, String message) {
        return new MonitoringException(HttpStatus.FORBIDDEN, code, message);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}