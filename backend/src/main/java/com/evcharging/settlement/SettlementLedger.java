package com.evcharging.settlement;

import com.evcharging.billing.dto.BillingFactViews.PeriodOrderFacts;
import com.evcharging.billing.service.facade.BillingFactFacade;
import com.evcharging.common.*;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.*;
import java.time.*;
import java.util.*;

@Service
public class SettlementLedger {
    private final JdbcTemplate db;
    private final BillingFactFacade billing;
    private final IdentityFacade identity;

    private final com.fasterxml.jackson.databind.ObjectMapper json;

    public SettlementLedger(JdbcTemplate db, BillingFactFacade billing, IdentityFacade identity,com.fasterxml.jackson.databind.ObjectMapper json) {
        this.db=db; this.billing=billing; this.identity=identity; this.json=json;
    }
    void permission(String permission, long operator) {
        identity.requirePermission(identity.currentActor(),permission,operator);
    }
    long authorize(long id,String permission,boolean lock) {
        var rows=db.queryForList("SELECT operator_id FROM settlement WHERE id=?"+(lock?" FOR UPDATE":""),Long.class,id);
        if(rows.isEmpty()) throw BusinessException.notFound("结算单不存在");
        permission(permission,rows.get(0));
        return rows.get(0);
    }
    static record Amounts(BigDecimal paid,BigDecimal refund,BigDecimal electric,BigDecimal service,BigDecimal fee){}
    static Amounts amounts(PeriodOrderFacts fact, BigDecimal payable){
        BigDecimal electricity=BigDecimal.ZERO, gross=BigDecimal.ZERO;
        for(var segment:fact.billingSegments()){
            electricity=electricity.add(segment.electricityAmount());
            gross=gross.add(segment.totalAmount());
        }
        BigDecimal paid=BigDecimal.ZERO,refund=BigDecimal.ZERO;
        for(var p:fact.periodPayments()) paid=paid.add(p.amount());
        for(var r:fact.periodRefunds()) refund=refund.add(r.amount());
        BigDecimal net=paid.subtract(refund);
        var paymentIds=new HashSet<Long>();
        var refundIds=new HashSet<Long>();
        fact.periodPayments().forEach(p->paymentIds.add(p.id()));
        fact.periodRefunds().forEach(r->refundIds.add(r.id()));
        var receipts=fact.allSuccessfulPayments().stream().sorted(Comparator.comparing(com.evcharging.billing.dto.BillingViews.Payment::paidAt).thenComparing(com.evcharging.billing.dto.BillingViews.Payment::id)).toList();
        var refunds=fact.allSuccessfulRefunds().stream().sorted(Comparator.comparing(com.evcharging.billing.dto.BillingViews.Refund::completedAt).thenComparing(com.evcharging.billing.dto.BillingViews.Refund::id)).toList();
        BigDecimal allocated=BigDecimal.ZERO,cumulative=BigDecimal.ZERO,previous=BigDecimal.ZERO;
        for(var p:receipts){
            cumulative=cumulative.add(p.amount());
            var split=cumulative.compareTo(payable)==0 ? share(payable,electricity,gross).subtract(previous) : share(p.amount(),electricity,gross);
            if(paymentIds.contains(p.id())) allocated=allocated.add(split);
            previous=previous.add(split);
        }
        BigDecimal totalPaid=cumulative,totalElectricPaid=previous;
        cumulative=BigDecimal.ZERO; previous=BigDecimal.ZERO;
        for(var r:refunds){
            cumulative=cumulative.add(r.amount());
            var split=cumulative.compareTo(totalPaid)==0 ? totalElectricPaid.subtract(previous) : share(r.amount(),electricity,gross);
            if(refundIds.contains(r.id())) allocated=allocated.subtract(split);
            previous=previous.add(split);
        }
        return new Amounts(paid,refund,allocated,net.subtract(allocated),net.movePointLeft(1).setScale(2,RoundingMode.HALF_UP));
    }
    private static BigDecimal share(BigDecimal amount,BigDecimal electric,BigDecimal gross){
        if(gross.signum()==0 && amount.signum()!=0) throw BusinessException.conflict("BILLING_FACT_CONFLICT","订单缺少分摊依据");
        return gross.signum()==0?BigDecimal.ZERO:amount.multiply(electric).divide(gross,2,RoundingMode.HALF_UP);
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public long create(long operator,long station,String period){
        permission("settlement:prepare",operator);
        YearMonth month;
        try {month=YearMonth.parse(period);} catch(RuntimeException ex){throw BusinessException.invalid("账期应为 YYYY-MM");}
        if(!month.isBefore(YearMonth.now(TimeSupport.SHANGHAI))) throw BusinessException.invalid("只能生成已结束月份的结算单");
        if(db.queryForObject("SELECT COUNT(*) FROM station WHERE id=? AND operator_id=?",Integer.class,station,operator)==0
                && billing.pagePeriodFacts(operator,station,period,1,1).total()==0)
            throw BusinessException.invalid("场站与运营商在该账期没有对应关系");
        try{db.update("INSERT INTO settlement(operator_id,station_id,period_start,status,version_no) VALUES(?,?,?,'DRAFT',1)",operator,station,month.atDay(1));}
        catch(DuplicateKeyException ex){throw BusinessException.conflict("SETTLEMENT_EXISTS","该账期已生成");}
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        readFacts(id,operator,station,period,false);
        return id;
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public void reconcile(long id){
        long operator=authorize(id,"settlement:prepare",true);
        var row=db.queryForMap("SELECT station_id,DATE_FORMAT(period_start,'%Y-%m') period,status FROM settlement WHERE id=?",id);
        if(!Set.of("DRAFT","RECONCILING","REJECTED").contains(row.get("status"))) throw BusinessException.conflict("INVALID_STATE","当前状态不能对账");
        readFacts(id,operator,((Number)row.get("station_id")).longValue(),row.get("period").toString(),true);
        db.update("UPDATE settlement SET status='RECONCILING' WHERE id=?",id);
    }
    private void readFacts(long id,long operator,long station,String period,boolean compare){
        var existing=new HashMap<Long,Map<String,Object>>();
        if(compare) for(var line:db.queryForList("SELECT * FROM settlement_line WHERE settlement_id=?",id))
            existing.put(((Number)line.get("order_id")).longValue(),line);
        for(int page=1;;page++){
            var facts=billing.pagePeriodFacts(operator,station,period,page,100);
            for(var f:facts.items()){
                var a=amounts(f,billing.getOrderFacts(f.orderId()).order().payableAmount());
                var old=existing.remove(f.orderId());
                if(old==null){
                    db.update("INSERT INTO settlement_line(settlement_id,order_id,energy_kwh,paid_amount,refund_amount,electric_share,service_share,platform_fee,basis_ref) VALUES(?,?,?,?,?,?,?,?,?)",
                        id,f.orderId(),f.periodEnergyKwh(),a.paid,a.refund,a.electric,a.service,a.fee,"DEMO_V1:10%:"+period+":order:"+f.orderId());
                    long line=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
                    try {
                        db.update("INSERT INTO settlement_line_source(line_id,source_facts) VALUES(?,?)",line,json.writeValueAsString(f));
                    } catch(com.fasterxml.jackson.core.JsonProcessingException e) {
                        throw new IllegalStateException("无法保存订单分摊依据",e);
                    }
                }else{
                    long line=((Number)old.get("id")).longValue();
                    difference(line,"ENERGY",BigDecimal.ZERO,f.periodEnergyKwh().subtract((BigDecimal)old.get("energy_kwh")),"电量");
                    difference(line,"PAYMENT",a.paid.subtract((BigDecimal)old.get("paid_amount")),null,"收款");
                    difference(line,"PAYMENT",((BigDecimal)old.get("refund_amount")).subtract(a.refund),null,"退款");
                    difference(line,"PRICE",a.electric.subtract((BigDecimal)old.get("electric_share")),null,"电费分成");
                    difference(line,"PRICE",a.service.subtract((BigDecimal)old.get("service_share")),null,"服务费分成");
                    difference(line,"PRICE",((BigDecimal)old.get("platform_fee")).subtract(a.fee),null,"平台费");
                }
            }
            if((long)page*100>=facts.total()) break;
        }
        if(!existing.isEmpty()) throw BusinessException.conflict("BILLING_FACT_CONFLICT","结算明细存在已失去来源的订单，请核对原始流水");
    }
    private void difference(long line,String type,BigDecimal amount,BigDecimal energy,String finding){
        if((energy==null?amount:energy).signum()==0)return;
        db.update("""
            INSERT INTO reconciliation_difference(line_id,difference_type,amount_delta,energy_delta_kwh,finding,status,found_at)
            SELECT ?,?,?,?,?,'OPEN',UTC_TIMESTAMP(3) WHERE NOT EXISTS
            (SELECT 1 FROM reconciliation_difference WHERE line_id=? AND finding=? AND amount_delta=? AND energy_delta_kwh <=> ?)
            """,line,type,amount,energy,finding,line,finding,amount,energy);
    }
}
