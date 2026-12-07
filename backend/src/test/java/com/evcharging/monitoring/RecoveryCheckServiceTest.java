package com.evcharging.monitoring;

import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.MonitorReadingMapper;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import com.evcharging.monitoring.service.RecoveryCheckService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 不等待真实五分钟；传入固定时刻，验证恢复的边界条件。 */
class RecoveryCheckServiceTest {
    final MonitorReadingMapper readings = mock(MonitorReadingMapper.class);
    final PileHeartbeatMapper piles = mock(PileHeartbeatMapper.class);
    final RecoveryCheckService service = new RecoveryCheckService(readings, piles);
    final LocalDateTime now = LocalDateTime.of(2026, 12, 7, 10, 0);
    DeviceAlarm alarm;
    List<MonitorReading> samples;

    @BeforeEach void prepare() {
        alarm = new DeviceAlarm();
        alarm.setPileId(1L); alarm.setGunId(1L); alarm.setAlarmCode("TEMP_OVER");
        alarm.setRecoveryCheckMinutes(5); alarm.setRecoveryCheckStartedAt(now.minusMinutes(5));
        PileHeartbeat pile = new PileHeartbeat();
        pile.setEnabled(true); pile.setLastHeartbeatAt(now.minusSeconds(10));
        when(piles.findById(1L)).thenReturn(pile);
        samples = new ArrayList<>();
        for (int minute = 5; minute >= 0; minute--) {
            MonitorReading sample = new MonitorReading();
            sample.setCollectedAt(now.minusMinutes(minute)); samples.add(sample);
        }
        when(readings.findObservationSamples(1L, 1L, now.minusMinutes(5), now)).thenReturn(samples);
    }
    @Test void continuousNormalReadingsRecover() { assertThat(service.isHealthy(alarm, now)).isTrue(); }
    @Test void elapsedTimeAloneDoesNotRecover() {
        samples.clear(); assertThat(service.isHealthy(alarm, now)).isFalse();
    }
    @Test void faultDuringObservationBlocksRecovery() {
        samples.get(2).setFaultCode("TEMP_OVER"); assertThat(service.isHealthy(alarm, now)).isFalse();
    }
    @Test void missingSamplesInMiddleBlockRecovery() {
        samples.subList(1, 5).clear(); assertThat(service.isHealthy(alarm, now)).isFalse();
    }
    @Test void missingHeartbeatBlocksRecovery() {
        when(piles.findById(1L)).thenReturn(null); assertThat(service.isHealthy(alarm, now)).isFalse();
    }
    @Test void restartedObservationMustWaitAgain() {
        alarm.setRecoveryCheckStartedAt(now.minusMinutes(1)); assertThat(service.isHealthy(alarm, now)).isFalse();
    }
    @Test void offlineAlarmRecoversFromFreshHeartbeat() {
        alarm.setAlarmCode("PILE_OFFLINE"); samples.clear(); assertThat(service.isHealthy(alarm, now)).isTrue();
    }
}
