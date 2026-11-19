package com.evcharging.membership.web;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.util.MultiValueMap;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class MembershipWeb {
    private MembershipWeb() {
    }

    public static CurrentActor owner(IdentityFacade identity) {
        var actor = identity.currentActor();
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null) {
            throw new AccessDeniedException("Member identity required");
        }
        return actor;
    }

    public static Pagination page(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw BusinessException.invalid("page 须大于等于 1，pageSize 范围为 1–100");
        }
        return new Pagination(page, pageSize, (long) (page - 1) * pageSize);
    }

    public static Pagination page(MultiValueMap<String, String> query) {
        try {
            var page = query.getFirst("page");
            var size = query.getFirst("pageSize");
            return page(page == null ? 1 : Integer.parseInt(page), size == null ? 20 : Integer.parseInt(size));
        } catch (NumberFormatException failure) {
            throw BusinessException.invalid("分页参数必须为整数");
        }
    }

    public static void query(MultiValueMap<String, String> params, String... allowedFields) {
        var allowed = Set.of(allowedFields);
        params.forEach((name, values) -> {
            if (!allowed.contains(name) || values.size() != 1) {
                throw BusinessException.invalid("不支持或重复的查询参数: " + name);
            }
        });
    }

    public static void fields(JsonNode body, String... allowedFields) {
        if (body == null || !body.isObject()) {
            throw BusinessException.invalid("请求体必须是 JSON 对象");
        }
        Set<String> allowed = Set.of(allowedFields);
        body.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw BusinessException.invalid("不支持字段: " + field);
            }
        });
    }

    public static Long positiveId(JsonNode body, String field) {
        var node = body.get(field);
        if (node == null || !node.isTextual()) {
            throw BusinessException.invalid(field + " 必须是字符串 ID");
        }
        return positiveId(node.textValue(), field);
    }

    public static Long positiveId(String value, String field) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw BusinessException.invalid(field + " 必须是字符串 ID");
        }
        try {
            var id = Long.parseLong(value);
            if (id <= 0) {
                throw BusinessException.invalid(field + " 必须为正数");
            }
            return id;
        } catch (NumberFormatException failure) {
            throw BusinessException.invalid(field + " 必须是有效 ID");
        }
    }

    public static BigDecimal amount(JsonNode body, String field, int precision, int scale) {
        var node = body.get(field);
        if (node == null || !node.isTextual()) {
            throw BusinessException.invalid(field + " 必须是十进制字符串");
        }
        return amount(node.textValue(), field, precision, scale);
    }

    public static BigDecimal amount(String value, String field, int precision, int scale) {
        var decimalPattern = "-?[0-9]+" + (scale == 0 ? "" : "(\\.[0-9]{1," + scale + "})?");
        if (value == null || value.length() > precision + 2 || !value.matches(decimalPattern)) {
            throw BusinessException.invalid(field + " 必须是十进制字符串");
        }
        try {
            var parsed = new BigDecimal(value).setScale(scale, RoundingMode.UNNECESSARY);
            if (parsed.precision() > precision) {
                throw BusinessException.invalid(field + " 超出允许精度");
            }
            return parsed;
        } catch (NumberFormatException | ArithmeticException failure) {
            throw BusinessException.invalid(field + " 的精度或格式无效");
        }
    }

    public static String text(JsonNode body, String field, int maxLength) {
        var node = body.get(field);
        if (node == null || !node.isTextual() || node.textValue().isBlank()
                || node.textValue().length() > maxLength) {
            throw BusinessException.invalid(field + " 必须是 1–" + maxLength + " 个字符");
        }
        return node.textValue().trim();
    }

    public static List<Long> ids(JsonNode body, String field, int maxSize) {
        var node = body.get(field);
        if (node == null || !node.isArray() || node.size() > maxSize) {
            throw BusinessException.invalid(field + " 必须是 ID 数组，最多 " + maxSize + " 项");
        }
        var result = new ArrayList<Long>();
        for (var item : node) {
            if (!item.isTextual()) {
                throw BusinessException.invalid(field + " 的元素必须是字符串 ID");
            }
            result.add(positiveId(item.textValue(), field));
        }
        return result;
    }

    public static Long positiveId(Long value, String field) {
        if (value == null || value <= 0) {
            throw BusinessException.invalid(field + " 必须是正整数");
        }
        return value;
    }

    public record Pagination(int page, int pageSize, long offset) {
    }
}
