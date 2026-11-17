package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.MonitorReadingMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 运行数据写入与查询。 */
@Service
public class MonitorReadingService {
    private final MonitorReadingMapper readingMapper;

    public MonitorReadingService(MonitorReadingMapper readingMapper) {
        this.readingMapper = readingMapper;
    }

    /** 写入一条采集。幂等键 (pile_id, gun_key, collected_at) 由数据库唯一索引保证。 */
    @Transactional
    public MonitorReading ingest(ReadingIngestRequest request) {
        if (request.outputVoltageV() == null && request.outputCurrentA() == null
                && request.powerKw() == null && request.moduleTempC() == null
                && request.offlineDurationS() == null && request.faultCode() == null) {
            throw MonitoringException.badRequest("EMPTY_READING",
                    "采集记录至少要包含一项测量值或故障码");
        }
        MonitorReading reading = new MonitorReading();
        reading.setPileId(request.pileId());
        reading.setGunId(request.gunId());
        reading.setCollectedAt(request.collectedAt() == null
                ? LocalDateTime.now() : request.collectedAt());
        reading.setOutputVoltageV(request.outputVoltageV());
        reading.setOutputCurrentA(request.outputCurrentA());
        reading.setPowerKw(request.powerKw());
        reading.setModuleTempC(request.moduleTempC());
        reading.setOfflineDurationS(request.offlineDurationS());
        reading.setFaultCode(request.faultCode());
        readingMapper.insert(reading); // useGeneratedKeys 会把自增主键回填到 id
        return reading;
    }

    public PageResult<MonitorReading> page(Long pileId, LocalDateTime from, LocalDateTime to,
                                           int page, int pageSize) {
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = readingMapper.count(pileId, from, to);
        List<MonitorReading> items = readingMapper.findPage(pileId, from, to,
                PageResult.offset(p, size), size);
        return PageResult.of(items, total, p, size);
    }

    /** 每根桩的最新一条采集，供看板与离线判定使用。 */
    public List<MonitorReading> latestAll() {
        return readingMapper.findPileLatestAll();
    }

    public LocalDateTime lastCollectedAt(Long pileId) {
        return readingMapper.findLastCollectedAt(pileId);
    }
}