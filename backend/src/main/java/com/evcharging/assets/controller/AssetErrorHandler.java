package com.evcharging.assets.controller;

import com.evcharging.assets.service.AssetException;
import com.evcharging.common.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = AssetController.class)
public class AssetErrorHandler {
    private static final Logger LOG = LoggerFactory.getLogger(AssetErrorHandler.class);
    @ExceptionHandler(AssetException.class)
    ResponseEntity<?> business(AssetException error) {
        String code = error.code();
        if (error.status() == 409 && !java.util.Set.of("STATE_CONFLICT", "VERSION_CONFLICT",
                "GUN_UNAVAILABLE", "IDEMPOTENCY_CONFLICT").contains(code)) {
            code = "STATE_CONFLICT";
        }
        return response(error.status(), code, error.getMessage());
    }
    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class})
    ResponseEntity<?> invalid(Exception error) {
        return response(400, "VALIDATION_ERROR", "参数类型、格式或取值不合法");
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> integrity(Exception error) {
        return response(409, "STATE_CONFLICT", "编号重复、引用无效或数据违反业务约束");
    }
    @ExceptionHandler(ConcurrencyFailureException.class)
    ResponseEntity<?> concurrency(Exception error) {
        return response(409, "VERSION_CONFLICT", "数据正在被其他操作修改，请刷新后重试");
    }
    @ExceptionHandler(org.springframework.jdbc.BadSqlGrammarException.class)
    ResponseEntity<?> invalidSchema(org.springframework.jdbc.BadSqlGrammarException error) {
        var cause = error.getSQLException();
        if (cause != null && cause.getMessage() != null) {
            String message = cause.getMessage().toLowerCase(java.util.Locale.ROOT);
            boolean missingAssetTable = cause.getErrorCode() == 1146
                    && (message.contains("asset_change_applied_snapshot") || message.contains("asset_event_receipt"));
            boolean missingAssetColumn = cause.getErrorCode() == 1054 && message.contains("event_occurred_at");
            boolean missingGunIndex = cause.getErrorCode() == 1176 && message.contains("idx_gun_pile_id");
            if (missingAssetTable || missingAssetColumn || missingGunIndex) {
                LOG.error("A-module database migration is missing", error);
                return response(503, "ASSETS_SCHEMA_NOT_READY", "A 模块数据库尚未完成升级，请先运行 A 数据库检查");
            }
        }
        return unexpected(error);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception error) {
        LOG.error("Asset request failed", error);
        return response(500, "INTERNAL_ERROR", "服务暂时不可用");
    }
    private ResponseEntity<?> response(int status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiResponse<>(code, message, null));
    }
}
