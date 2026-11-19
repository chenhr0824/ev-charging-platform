package com.evcharging.settlement;

import com.evcharging.common.*;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class SettlementController {
    private final SettlementLedger ledger;
    private final SettlementReviewService review;
    private final IdentityFacade identity;
    private final NamedParameterJdbcTemplate db;

    public SettlementController(SettlementLedger ledger, SettlementReviewService review, IdentityFacade identity, NamedParameterJdbcTemplate db) {
        this.ledger=ledger;
        this.review=review;
        this.identity=identity;
        this.db=db;
    }

    private static final String HEADER = """
        SELECT s.id,s.operator_id operatorId,s.station_id stationId,DATE_FORMAT(s.period_start,'%Y-%m') period,
        s.status,s.version_no versionNo,s.created_at createdAt,s.updated_at updatedAt,
        COALESCE(l.energy,0) energyKwh,COALESCE(l.paid,0) paidAmount,COALESCE(l.refund,0) refundAmount,
        COALESCE(l.electric,0) electricShare,COALESCE(l.service,0) serviceShare,COALESCE(l.fee,0) platformFee,
        COALESCE(l.base,0) basePayableAmount,COALESCE(a.proposed,0) proposedAdjustmentAmount,
        COALESCE(a.applied,0) appliedAdjustmentAmount,v.payable_amount submittedPayableAmount,
        COALESCE(l.base,0)+COALESCE(a.applied,0) payableAmount,COALESCE(i.net,0) netInvoicedAmount,
        IF(s.status='CONFIRMED',GREATEST(0,COALESCE(l.base,0)+COALESCE(a.applied,0)-COALESCE(i.net,0)),0) remainingInvoiceAmount
        FROM settlement s
        LEFT JOIN (SELECT settlement_id,SUM(energy_kwh) energy,SUM(paid_amount) paid,SUM(refund_amount) refund,
          SUM(electric_share) electric,SUM(service_share) service,SUM(platform_fee) fee,SUM(electric_share+service_share-platform_fee) base
          FROM settlement_line GROUP BY settlement_id) l ON l.settlement_id=s.id
        LEFT JOIN (SELECT l.settlement_id,SUM(IF(a.status='PROPOSED',a.amount_delta,0)) proposed,SUM(IF(a.status='APPLIED',a.amount_delta,0)) applied
          FROM settlement_adjustment a JOIN reconciliation_difference d ON d.id=a.difference_id JOIN settlement_line l ON l.id=d.line_id GROUP BY l.settlement_id) a ON a.settlement_id=s.id
        LEFT JOIN settlement_version v ON v.settlement_id=s.id AND v.version_no=s.version_no
        LEFT JOIN (SELECT settlement_id,SUM(IF(kind='BLUE',amount,-amount)) net FROM settlement_invoice GROUP BY settlement_id) i ON i.settlement_id=s.id
        """;
    private static final Map<String,String> CHILDREN=Map.of(
        "lines","SELECT id,settlement_id settlementId,order_id orderId,energy_kwh energyKwh,paid_amount paidAmount,refund_amount refundAmount,electric_share electricShare,service_share serviceShare,platform_fee platformFee,basis_ref basisRef FROM settlement_line WHERE settlement_id=:id",
        "differences","SELECT d.id,d.found_at foundAt,d.resolved_at resolvedAt,d.line_id lineId,d.finding,d.difference_type differenceType,d.amount_delta amountDelta,d.energy_delta_kwh energyDeltaKwh,d.resolution,d.status FROM reconciliation_difference d JOIN settlement_line l ON l.id=d.line_id WHERE l.settlement_id=:id",
        "versions","SELECT id,settlement_id settlementId,version_no versionNo,payable_amount payableAmount,created_at createdAt FROM settlement_version WHERE settlement_id=:id",
        "adjustments","SELECT a.id,a.difference_id differenceId,a.amount_delta amountDelta,a.reason,a.status,a.version_no versionNo FROM settlement_adjustment a JOIN reconciliation_difference d ON d.id=a.difference_id JOIN settlement_line l ON l.id=d.line_id WHERE l.settlement_id=:id",
        "confirmations","SELECT id,settlement_id settlementId,version_no versionNo,party,decision,comment,actor_account_id actorAccountId,decided_at decidedAt FROM settlement_confirmation WHERE settlement_id=:id",
        "invoices","SELECT i.id,i.settlement_id settlementId,i.version_no versionNo,i.original_id originalId,i.tax_no_mask taxNoMask,i.issued_at issuedAt,i.invoice_no invoiceNo,i.title,i.kind,i.amount,COALESCE(SUM(r.amount),0) redAmount,IF(i.kind='BLUE',i.amount-COALESCE(SUM(r.amount),0),0) remainingRedAmount,CASE WHEN i.kind='RED' THEN 'ISSUED' WHEN COALESCE(SUM(r.amount),0)>=i.amount THEN 'FULLY_REVERSED' WHEN SUM(r.amount)>0 THEN 'PARTIALLY_REVERSED' ELSE 'ISSUED' END derivedStatus FROM settlement_invoice i LEFT JOIN settlement_invoice r ON r.original_id=i.id WHERE i.settlement_id=:id GROUP BY i.id"
    );
    private ApiResponse<Object> ok(Object value){return new ApiResponse<>("OK","成功",value);}
    private Object header(long id){return db.queryForMap(HEADER+" WHERE s.id=:id",Map.of("id",id));}
    private Object page(String sql,Map<String,Object> args,int page,int pageSize){
        PageSupport.page(page); PageSupport.pageSize(pageSize);
        long total=db.queryForObject("SELECT COUNT(*) FROM ("+sql+") entries",args,Long.class);
        args.put("offset",(long)(page-1)*pageSize);
        args.put("size",pageSize);
        var rows=db.queryForList(sql+" ORDER BY 1 DESC LIMIT :size OFFSET :offset",args);
        return new PageResult<>(rows,total,page,pageSize);
    }
    private String scope(String column,Map<String,Object> args){
        var actor=identity.currentActor();
        if(actor.allOperators()) return "";
        if(actor.operatorIds().isEmpty()) return " AND 1=0";
        args.put("allowed",actor.operatorIds());
        return " AND "+column+" IN (:allowed)";
    }
    @GetMapping("/settlements")
    public ApiResponse<Object> list(@RequestParam Optional<Long> operatorId,@RequestParam Optional<Long> stationId,
            @RequestParam Optional<String> period,@RequestParam Optional<String> status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize){
        identity.requirePermission(identity.currentActor(),"settlement:read",operatorId.orElse(null));
        var args=new HashMap<String,Object>();
        String sql=HEADER+" WHERE 1=1"+scope("s.operator_id",args);
        if(operatorId.isPresent()){sql+=" AND s.operator_id=:operator"; args.put("operator",operatorId.get());}
        if(stationId.isPresent()){sql+=" AND s.station_id=:station"; args.put("station",stationId.get());}
        if(period.isPresent()){sql+=" AND s.period_start=CONCAT(:period,'-01')"; args.put("period",period.get());}
        if(status.isPresent()){sql+=" AND s.status=:status"; args.put("status",status.get());}
        return ok(page(sql,args,page,pageSize));
    }
    @GetMapping("/settlements/{id}")
    public ApiResponse<Object> detail(@PathVariable long id){ledger.authorize(id,"settlement:read",false);return ok(header(id));}
    @GetMapping("/settlements/{id}/{kind:lines|differences|adjustments|versions|confirmations|invoices}")
    public ApiResponse<Object> children(@PathVariable long id,@PathVariable String kind,@RequestParam Optional<String> status,@RequestParam Optional<Integer> versionNo,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize){
        ledger.authorize(id,"settlement:read",false);
        var args=new HashMap<String,Object>(Map.of("id",id));
        String sql=CHILDREN.get(kind);
        if(kind.equals("differences") && status.isPresent()){sql+=" AND d.status=:status";args.put("status",status.get());}
        if(kind.equals("confirmations") && versionNo.isPresent()){sql+=" AND version_no=:version";args.put("version",versionNo.get());}
        return ok(page(sql,args,page,pageSize));
    }
    @GetMapping("/settlements/{id}/versions/{version}")
    public ApiResponse<Object> version(@PathVariable long id,@PathVariable int version){
        ledger.authorize(id,"settlement:read",false);
        return ok(snapshot(id,version));
    }
    private Map<String,Object> snapshot(long id,int version){
        var rows=db.queryForList("SELECT id,settlement_id settlementId,version_no versionNo,snapshot,payable_amount payableAmount,created_at createdAt FROM settlement_version WHERE settlement_id=:id AND version_no=:version",Map.of("id",id,"version",version));
        if(rows.isEmpty()) throw BusinessException.notFound("送审版本不存在");
        var row=rows.get(0);
        try {row.put("snapshot",new com.fasterxml.jackson.databind.ObjectMapper().readTree(row.get("snapshot").toString()));}
        catch(java.io.IOException e){throw new IllegalStateException("无法读取快照",e);}
        return row;
    }
    record Generate(long operatorId,long stationId,String period){}
    record Submit(int expectedVersionNo){}
    record Confirm(int versionNo,String party,String decision,String comment){}
    @PostMapping("/settlements")
    public ApiResponse<Object> create(@RequestBody Generate body){return ok(header(ledger.create(body.operatorId,body.stationId,body.period)));}
    @PostMapping("/settlements/{id}/reconcile")
    public ApiResponse<Object> reconcile(@PathVariable long id){ledger.reconcile(id);return ok(header(id));}
    @PostMapping("/settlements/{id}/submit")
    public ApiResponse<Object> submit(@PathVariable long id,@RequestBody Submit body){
        ledger.authorize(id,"settlement:prepare",false);
        int version=review.submit(id,body.expectedVersionNo);
        return ok(snapshot(id,version));
    }
    @PostMapping("/settlements/{id}/confirmations")
    public ApiResponse<Object> confirm(@PathVariable long id,@RequestBody Confirm body){
        if(!"PLATFORM".equals(body.party) && !"OPERATOR".equals(body.party)) throw BusinessException.invalid("请选择签署方");
        ledger.authorize(id,"settlement:confirm-"+body.party.toLowerCase(Locale.ROOT),false);
        review.confirm(id,body.versionNo,body.party,body.decision,body.comment,identity.currentActor().accountId());
        return ok(header(id));
    }
    @GetMapping({"/me/invoice-applications","/invoice-applications"})
    public ApiResponse<Object> applications(jakarta.servlet.http.HttpServletRequest request,@RequestParam Optional<String> status,@RequestParam Optional<Long> orderId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize){
        boolean self=request.getServletPath().equals("/api/me/invoice-applications");
        var actor=identity.currentActor();
        identity.requirePermission(actor,self?"invoice:self":"invoice:manage",null);
        var args=new HashMap<String,Object>();
        String sql="SELECT i.id,i.application_no applicationNo,i.order_id orderId,i.title,i.amount,i.kind,i.status,i.invoice_no invoiceNo,i.tax_no_mask taxNoMask,i.delivery_email_mask deliveryEmailMask,i.member_user_id memberUserId,i.original_id originalId,i.applied_at appliedAt,i.issued_at issuedAt, (i.kind='BLUE' AND i.status='ISSUED' AND i.amount-COALESCE((SELECT SUM(r.amount) FROM customer_invoice_record r WHERE r.original_id=i.id),0)>COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id=i.order_id),0)-COALESCE((SELECT SUM(f.amount) FROM payment_refund f WHERE f.order_id=i.order_id AND f.status='SUCCEEDED'),0)) needsReversal "+(self?"":",i.file_reference fileReference ")+"FROM customer_invoice_record i JOIN charging_order o ON o.id=i.order_id WHERE 1=1";
        if(self){sql+=" AND i.member_user_id=:member";args.put("member",actor.memberUserId());}
        else sql+=scope("o.operator_id_snapshot",args);
        if(status.isPresent()){sql+=" AND i.status=:status";args.put("status",status.get());}
        if(orderId.isPresent()){sql+=" AND i.order_id=:orderId";args.put("orderId",orderId.get());}
        return ok(page(sql,args,page,pageSize));
    }
}
