package com.evcharging.monitoring.service;

import com.evcharging.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 只作用于 monitoring 包，避免影响其他模块的异常处理。
 */
@RestControllerAdvice(basePackages = "com.evcharging.monitoring")
public class MonitoringExceptionHandler {

    @ExceptionHandler(MonitoringException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(MonitoringException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(new ApiResponse<>(ex.getCode(), ex.getMessage(), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(err -> err.getField() + " " + err.getDefaultMessage())
                .orElse("参数校验失败");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiResponse<>("INVALID_PARAMETER", message, null));
    }
}