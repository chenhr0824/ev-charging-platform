package com.evcharging.common;

import org.springframework.http.HttpStatus;

/**
 * 业务异常。code 使用 docs/shared/业务接口规范.md 第 2.3 节的统一错误码。
 */
public class BusinessException extends RuntimeException {
    private final String code;
    private final HttpStatus status;

    public BusinessException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public static BusinessException invalid(String message) {
        return validation(message);
    }

    public static BusinessException validation(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    public static BusinessException invalidTimeRange(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", message);
    }

    public static BusinessException unauthenticated(String message) {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", message);
    }

    public static BusinessException forbidden(String code, String message) {
        return new BusinessException(HttpStatus.FORBIDDEN, code, message);
    }

    public static BusinessException forbidden(String message) {
        return new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", message);
    }

    public static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }
}
