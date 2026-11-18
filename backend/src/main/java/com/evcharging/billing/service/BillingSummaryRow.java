package com.evcharging.billing.service;

import java.math.BigDecimal;

public class BillingSummaryRow {
    public long orderCount;
    public BigDecimal energyKwh;
    public BigDecimal totalAmount;
    public BigDecimal discountAmount;
    public BigDecimal payableAmount;
}
