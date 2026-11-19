package com.evcharging.billing.service.facade;

import com.evcharging.billing.dto.BillingFactViews;
import com.evcharging.common.PageResult;

/**
 * B 向 E 提供的只读事实契约。E 不反写 B 的订单、支付和退款。
 */
public interface BillingFactFacade {
    BillingFactViews.OrderFacts getOrderFacts(long orderId);

    PageResult<BillingFactViews.PeriodOrderFacts> pagePeriodFacts(long operatorId, Long stationId,
                                                                  String period, int page, int pageSize);
}
