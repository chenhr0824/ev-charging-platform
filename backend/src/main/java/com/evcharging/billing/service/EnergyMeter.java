package com.evcharging.billing.service;

import com.evcharging.billing.entity.ChargingOrder;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 结束电量来源。正式联调时由 C 的可信采集或 A 的设备读数提供；
 * 当前用按时长和配置功率估算的模拟器，页面和自测记录标明为模拟数据。
 */
public interface EnergyMeter {
    BigDecimal readEndEnergy(ChargingOrder order, Instant endAt);
}
