package com.evcharging.settlement;

import com.evcharging.common.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 调用方须先通过 IdentityFacade 校验权限和运营商范围。账号取自会话。 */
@Service
public class SettlementReviewService {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public SettlementReviewService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    private record Header(String status, int version) {}

    private Header lock(long id) {
        return db.queryForObject("SELECT status,version_no FROM settlement WHERE id=? FOR UPDATE",
                (rs, n) -> new Header(rs.getString(1), rs.getInt(2)), id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int submit(long id, int expectedVersion) {
        Header head = lock(id);
        if (head.version != expectedVersion) throw BusinessException.conflict("VERSION_CONFLICT","版本已更新，请刷新");
        if (!head.status.equals("RECONCILING")) throw BusinessException.conflict("INVALID_STATE","当前结算状态不允许此操作");
        var differences = db.queryForList("""
                SELECT d.* FROM reconciliation_difference d JOIN settlement_line l ON l.id=d.line_id
                WHERE l.settlement_id=? ORDER BY d.id
                """, id);
        if (differences.stream().anyMatch(d -> !List.of("RESOLVED","CLOSED").contains(d.get("status")))) {
            throw BusinessException.conflict("UNRESOLVED_DIFFERENCE","请先处理所有对账差异");
        }
        int existing = db.queryForObject("SELECT COUNT(*) FROM settlement_version WHERE settlement_id=? AND version_no=?",
                Integer.class, id, expectedVersion);
        int version = expectedVersion + existing;
        db.update("""
                UPDATE settlement_adjustment a JOIN reconciliation_difference d ON d.id=a.difference_id
                JOIN settlement_line l ON l.id=d.line_id SET a.version_no=?
                WHERE l.settlement_id=? AND a.status='PROPOSED'
                """, version, id);
        var lines = db.queryForList("SELECT * FROM settlement_line WHERE settlement_id=? ORDER BY order_id", id);
        var adjustments = db.queryForList("""
                SELECT a.* FROM settlement_adjustment a JOIN reconciliation_difference d ON d.id=a.difference_id
                JOIN settlement_line l ON l.id=d.line_id WHERE l.settlement_id=? AND a.status='PROPOSED'
                ORDER BY a.id
                """, id);
        BigDecimal amount = BigDecimal.ZERO;
        for (var line : lines) {
            amount = amount.add((BigDecimal)line.get("electric_share")).add((BigDecimal)line.get("service_share"))
                    .subtract((BigDecimal)line.get("platform_fee"));
        }
        for (var adjustment : adjustments) amount = amount.add((BigDecimal)adjustment.get("amount_delta"));
        Map<String,Object> snapshot = new LinkedHashMap<>();
        snapshot.put("policyVersion","DEMO_V1");
        snapshot.put("platformFeeRate","0.10");
        var sources=db.queryForList("SELECT l.order_id orderId,s.source_facts sourceFacts FROM settlement_line_source s JOIN settlement_line l ON l.id=s.line_id WHERE l.settlement_id=? ORDER BY l.order_id",id);
        for(var source:sources){
            try {source.put("sourceFacts",json.readTree(source.get("sourceFacts").toString()));}
            catch(JsonProcessingException ex){throw new IllegalStateException("订单依据无效",ex);}
        }
        snapshot.put("sourceFacts",sources);
        snapshot.put("lines",lines);
        snapshot.put("differences",differences);
        snapshot.put("adjustments",adjustments);
        try {
            db.update("INSERT INTO settlement_version(settlement_id,version_no,snapshot,payable_amount) VALUES(?,?,?,?)",
                    id, version, json.writeValueAsString(snapshot), amount);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("结算快照序列化失败", ex);
        }
        db.update("UPDATE settlement SET status='PENDING_CONFIRMATION',version_no=? WHERE id=?",version,id);
        return version;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(long id, int version, String party, String decision, String comment, long accountId) {
        if (party == null || decision == null || !List.of("PLATFORM","OPERATOR").contains(party) || !List.of("APPROVE","REJECT").contains(decision)
                || ("REJECT".equals(decision) && (comment == null || comment.isBlank()))) {
            throw BusinessException.invalid("审核决定无效或缺少驳回意见");
        }
        Header head = lock(id);
        if (head.version != version) throw BusinessException.conflict("VERSION_CONFLICT","版本已更新，请刷新");
        var decisions = db.queryForList("SELECT party,decision,actor_account_id FROM settlement_confirmation WHERE settlement_id=? AND version_no=?",id,version);
        for (var row : decisions) {
            boolean sameActor = ((Number)row.get("actor_account_id")).longValue() == accountId;
            if (row.get("party").equals(party)) {
                if (row.get("decision").equals(decision) && sameActor) return;
                throw BusinessException.conflict("CONFIRMATION_CONFLICT","签署人与已有确认记录冲突");
            }
            if (sameActor) throw BusinessException.conflict("CONFIRMATION_CONFLICT","签署人与已有确认记录冲突");
        }
        if (!head.status.equals("PENDING_CONFIRMATION")) throw BusinessException.conflict("INVALID_STATE","当前结算状态不允许此操作");
        db.update("""
                INSERT INTO settlement_confirmation(settlement_id,version_no,party,decision,comment,actor_account_id,decided_at)
                VALUES(?,?,?,?,?,?,UTC_TIMESTAMP(3))
                """, id,version,party,decision,comment,accountId);
        if (decision.equals("REJECT")) {
            db.update("UPDATE settlement SET status='REJECTED' WHERE id=?",id);
        } else if (!decisions.isEmpty()) {
            db.update("""
                    UPDATE settlement_adjustment a JOIN reconciliation_difference d ON d.id=a.difference_id
                    JOIN settlement_line l ON l.id=d.line_id SET a.status='APPLIED'
                    WHERE l.settlement_id=? AND a.version_no=? AND a.status='PROPOSED'
                    """,id,version);
            db.update("UPDATE settlement SET status='CONFIRMED' WHERE id=?",id);
        }
    }
}
