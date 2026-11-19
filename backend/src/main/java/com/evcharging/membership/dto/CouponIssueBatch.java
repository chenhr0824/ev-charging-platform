package com.evcharging.membership.dto;

import java.util.List;

public record CouponIssueBatch(List<Coupon> items, int issuedCount) {
    public CouponIssueBatch {
        items = List.copyOf(items);
    }
}
