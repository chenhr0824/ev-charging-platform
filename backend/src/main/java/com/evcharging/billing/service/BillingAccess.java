package com.evcharging.billing.service;

import com.evcharging.billing.entity.ChargingOrder;
import com.evcharging.common.BusinessException;
import com.evcharging.security.CurrentActor;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * B 模块的数据范围校验：车主只能看自己的订单，后台需 billing:manage 并受运营商范围限制。
 */
@Component
public class BillingAccess {

    public boolean canManage(CurrentActor actor) {
        return actor != null && actor.hasPermission("billing:manage");
    }

    public void requireOrdersSelf(CurrentActor actor) {
        if (actor == null) {
            throw BusinessException.unauthenticated("请先登录");
        }
        if (!actor.hasPermission("orders:self") && !canManage(actor)) {
            throw BusinessException.forbidden("缺少 orders:self 权限");
        }
    }

    public void requireBillingManage(CurrentActor actor) {
        if (actor == null) {
            throw BusinessException.unauthenticated("请先登录");
        }
        if (!canManage(actor)) {
            throw BusinessException.forbidden("缺少 billing:manage 权限");
        }
    }

    /** 返回 null 表示不限会员；否则为强制会员范围。 */
    public Long ownerScope(CurrentActor actor) {
        if (canManage(actor)) {
            return null;
        }
        requireOrdersSelf(actor);
        if (actor.memberUserId() == null) {
            throw BusinessException.forbidden("MEMBER_REQUIRED", "当前账号没有会员身份");
        }
        return actor.memberUserId();
    }

    /** 返回 null 表示不限运营商；受限运营商用哨兵 -1 表示无可见数据。 */
    public List<Long> operatorScope(CurrentActor actor) {
        if (!canManage(actor) || actor.allOperators()) {
            return null;
        }
        return actor.operatorIds() == null || actor.operatorIds().isEmpty()
                ? List.of(-1L) : List.copyOf(actor.operatorIds());
    }

    public void requireRead(CurrentActor actor, ChargingOrder order) {
        if (order == null) {
            throw BusinessException.notFound("订单不存在");
        }
        if (canManage(actor)) {
            if (!actor.allOperators()) {
                if (actor.operatorIds() == null
                        || !actor.operatorIds().contains(order.operatorIdSnapshot)) {
                    throw BusinessException.notFound("订单不存在");
                }
            }
            return;
        }
        requireOrdersSelf(actor);
        if (actor.memberUserId() == null || !actor.memberUserId().equals(order.userId)) {
            throw BusinessException.notFound("订单不存在");
        }
    }

    public void requireOperator(CurrentActor actor, long operatorId) {
        if (!canManage(actor)) {
            throw BusinessException.forbidden("缺少 billing:manage 权限");
        }
        if (!actor.allOperators()
                && (actor.operatorIds() == null || !actor.operatorIds().contains(operatorId))) {
            throw BusinessException.forbidden("无权访问该运营商的计费规则");
        }
    }
}
