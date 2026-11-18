package com.evcharging.billing.service;

import com.evcharging.billing.entity.ChargingOrder;
import com.evcharging.common.TimeSupport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 演示用模拟电表：按充电时长 × 配置功率估算电量，末位保留三位小数。
 * 不接收前端传入的电量或金额。接入 C 的采集后替换为可信读数。
 */
@Component
public class SimulatedEnergyMeter implements EnergyMeter {
    private final BigDecimal powerKw;

    public SimulatedEnergyMeter(@Value("${app.billing.simulator-power-kw:30}") BigDecimal powerKw) {
        this.powerKw = powerKw;
    }

    @Override
    public BigDecimal readEndEnergy(ChargingOrder order, Instant endAt) {
        Instant start = TimeSupport.toInstant(order.startTime);
        long millis = Math.max(0, Duration.between(start, endAt).toMillis());
        BigDecimal hours = BigDecimal.valueOf(millis)
                .divide(BigDecimal.valueOf(3_600_000), 9, RoundingMode.HALF_UP);
        return hours.multiply(powerKw).setScale(3, RoundingMode.HALF_UP);
    }
}
