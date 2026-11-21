package com.evcharging.settlement;

import com.evcharging.common.*;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api")
@Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class DifferenceController {
    private final JdbcTemplate db;
    private final SettlementLedger ledger;
    private final IdentityFacade identity;
    public DifferenceController(JdbcTemplate db,SettlementLedger ledger,IdentityFacade identity){
        this.db=db;this.ledger=ledger;this.identity=identity;
    }
    record Finding(long lineId,String differenceType,BigDecimal amountDelta,BigDecimal energyDeltaKwh,String finding){}
    record Resolution(String status,String resolution){}
    record Proposal(BigDecimal amountDelta,String reason){}
    record VoidReason(String reason){}
    private void editable(long id){
        ledger.authorize(id,"settlement:prepare",true);
        if(!"RECONCILING".equals(db.queryForObject("SELECT status FROM settlement WHERE id=?",String.class,id)))
            throw BusinessException.conflict("INVALID_STATE","请先进入对账状态");
    }
    private long fromDifference(long id){
        var ids=db.queryForList("SELECT l.settlement_id FROM settlement_line l JOIN reconciliation_difference d ON d.line_id=l.id WHERE d.id=?",Long.class,id);
        if(ids.isEmpty()) throw BusinessException.notFound("差异不存在");
        return ids.get(0);
    }
    private static void reason(String value){
        if(value==null || value.isBlank() || value.length()>500) throw BusinessException.invalid("说明须为 1 至 500 字");
    }
    private ApiResponse<Object> difference(long id){
        return new ApiResponse<>("OK","成功",db.queryForMap("SELECT id,line_id lineId,difference_type differenceType,amount_delta amountDelta,energy_delta_kwh energyDeltaKwh,finding,status,resolution,found_at foundAt,resolved_at resolvedAt FROM reconciliation_difference WHERE id=?",id));
    }
    private ApiResponse<Object> adjustment(long id){
        return new ApiResponse<>("OK","成功",db.queryForMap("SELECT id,difference_id differenceId,amount_delta amountDelta,reason,status,version_no versionNo,proposed_by_account_id proposedByAccountId,proposed_at proposedAt FROM settlement_adjustment WHERE id=?",id));
    }
    @PostMapping("/settlements/{id}/differences")
    public ApiResponse<Object> add(@PathVariable long id,@RequestBody Finding body){
        editable(id);reason(body.finding);
        if(body.differenceType==null || !Set.of("ENERGY","PRICE","PAYMENT").contains(body.differenceType) || body.amountDelta==null
                || ("ENERGY".equals(body.differenceType) && body.energyDeltaKwh==null)) throw BusinessException.invalid("差异类型或差额无效");
        int count=db.update("INSERT INTO reconciliation_difference(line_id,difference_type,amount_delta,energy_delta_kwh,finding,status,found_at) SELECT id,?,?,?,?,'OPEN',UTC_TIMESTAMP(3) FROM settlement_line WHERE settlement_id=? AND id=?",
                body.differenceType,body.amountDelta,body.energyDeltaKwh,body.finding,id,body.lineId);
        if(count!=1) throw BusinessException.invalid("明细不属于本结算单");
        return difference(db.queryForObject("SELECT LAST_INSERT_ID()",Long.class));
    }
    @PatchMapping("/settlement-differences/{id}")
    public ApiResponse<Object> resolve(@PathVariable long id,@RequestBody Resolution body){
        editable(fromDifference(id));
        if(body.status==null || !Set.of("OPEN","IN_REVIEW","RESOLVED","CLOSED").contains(body.status)) throw BusinessException.invalid("差异状态无效");
        boolean closed=Set.of("RESOLVED","CLOSED").contains(body.status);
        if(closed) reason(body.resolution);
        db.update("UPDATE reconciliation_difference SET status=?,resolution=?,resolved_at=IF(?,UTC_TIMESTAMP(3),NULL) WHERE id=?",body.status,body.resolution,closed,id);
        return difference(id);
    }
    @PostMapping("/settlement-differences/{id}/adjustments")
    public ApiResponse<Object> propose(@PathVariable long id,@RequestBody Proposal body){
        long settlement=fromDifference(id);
        editable(settlement);reason(body.reason);
        if(body.amountDelta==null || body.amountDelta.signum()==0 || body.amountDelta.scale()>2) throw BusinessException.invalid("请填写非零的调整金额，最多两位小数");
        db.update("INSERT INTO settlement_adjustment(difference_id,amount_delta,reason,proposed_by_account_id,proposed_at,version_no,status) SELECT ?,?,?,?,UTC_TIMESTAMP(3),version_no,'PROPOSED' FROM settlement WHERE id=?",
                id,body.amountDelta,body.reason,identity.currentActor().accountId(),settlement);
        return adjustment(db.queryForObject("SELECT LAST_INSERT_ID()",Long.class));
    }
    @PostMapping("/settlement-adjustments/{id}/void")
    public ApiResponse<Object> cancel(@PathVariable long id,@RequestBody VoidReason body){
        reason(body.reason);
        var ids=db.queryForList("SELECT difference_id FROM settlement_adjustment WHERE id=?",Long.class,id);
        if(ids.isEmpty()) throw BusinessException.notFound("调整不存在");
        editable(fromDifference(ids.get(0)));
        if(db.update("UPDATE settlement_adjustment SET status='VOID' WHERE id=? AND status='PROPOSED'",id)!=1)
            throw BusinessException.conflict("INVALID_STATE","只有未生效提议可以作废");
        db.update("INSERT INTO settlement_action_log(resource_type,resource_id,action_type,reason,actor_account_id) VALUES('ADJUSTMENT',?,'VOID',?,?)",id,body.reason,identity.currentActor().accountId());
        return adjustment(id);
    }
}
