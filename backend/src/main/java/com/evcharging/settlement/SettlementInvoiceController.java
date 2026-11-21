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
public class SettlementInvoiceController {
    private final JdbcTemplate db;
    private final SettlementLedger ledger;
    private final SensitiveFields pii;
    private final IdentityFacade identity;
    public SettlementInvoiceController(JdbcTemplate db,SettlementLedger ledger,SensitiveFields pii,IdentityFacade identity){
        this.db=db;this.ledger=ledger;this.pii=pii;this.identity=identity;
    }
    record Blue(int versionNo,String invoiceNo,String title,String taxNo,BigDecimal amount){}
    record Red(String invoiceNo,BigDecimal amount,String reason){}
    static void text(String value,int max){
        if(value==null || value.isBlank() || value.length()>max) throw BusinessException.invalid("必填内容为空或过长");
    }
    static void amount(BigDecimal value){
        if(value==null || value.signum()<=0 || value.scale()>2 || value.precision()-value.scale()>12) throw BusinessException.invalid("金额必须为正且最多两位小数");
    }
    private ApiResponse<Object> result(String no){
        return new ApiResponse<>("OK","成功",db.queryForMap("SELECT id,settlement_id settlementId,version_no versionNo,invoice_no invoiceNo,kind,original_id originalId,title,tax_no_mask taxNoMask,amount,issued_at issuedAt FROM settlement_invoice WHERE invoice_no=?",no));
    }
    private boolean retry(String no,long settlement,String kind,int version,Long original,String title,String tax,BigDecimal amount,String reason){
        var rows=db.queryForList("SELECT * FROM settlement_invoice WHERE invoice_no=? FOR UPDATE",no);
        if(rows.isEmpty()) return false;
        var row=rows.get(0);
        var cipher=(byte[])row.get("tax_no_cipher");
        if(((Number)row.get("settlement_id")).longValue()==settlement && kind.equals(row.get("kind")) &&
           ((Number)row.get("version_no")).intValue()==version && Objects.equals(original,row.get("original_id")==null?null:((Number)row.get("original_id")).longValue()) &&
           title.equals(row.get("title")) && Objects.equals(tax,cipher==null?null:pii.decrypt(cipher)) && amount.compareTo((BigDecimal)row.get("amount"))==0 &&
           (reason==null || db.queryForObject("SELECT COUNT(*) FROM settlement_action_log WHERE resource_type='SETTLEMENT_INVOICE' AND resource_id=? AND reason=?",Integer.class,row.get("id"),reason)>0)) return true;
        throw BusinessException.conflict("IDEMPOTENCY_CONFLICT","发票号已关联其他内容");
    }
    @PostMapping("/settlements/{id}/invoices")
    public ApiResponse<Object> blue(@PathVariable long id,@RequestBody Blue body){
        ledger.authorize(id,"invoice:manage",true);
        text(body.invoiceNo,64);text(body.title,128);amount(body.amount);
        String tax=body.taxNo==null || body.taxNo.isBlank()?null:body.taxNo.trim();
        if(tax!=null) text(tax,64);
        if(retry(body.invoiceNo,id,"BLUE",body.versionNo,null,body.title,tax,body.amount,null)) return result(body.invoiceNo);
        var rows=db.queryForList("SELECT v.payable_amount FROM settlement_version v JOIN settlement s ON s.id=v.settlement_id AND s.version_no=v.version_no WHERE s.id=? AND s.status='CONFIRMED' AND v.version_no=?",BigDecimal.class,id,body.versionNo);
        if(rows.isEmpty()) throw BusinessException.conflict("INVALID_STATE","请先完成该版双签");
        var net=db.queryForObject("SELECT COALESCE(SUM(IF(kind='BLUE',amount,-amount)),0) FROM settlement_invoice WHERE settlement_id=?",BigDecimal.class,id);
        if(body.amount.compareTo(rows.get(0).subtract(net))>0) throw BusinessException.conflict("INVOICE_LIMIT_EXCEEDED","超过剩余可开票金额");
        db.update("INSERT INTO settlement_invoice(settlement_id,version_no,invoice_no,kind,title,tax_no_cipher,tax_no_mask,amount,issued_at) VALUES(?,?,?,'BLUE',?,?,?,?,UTC_TIMESTAMP(3))",id,body.versionNo,body.invoiceNo,body.title,tax==null?null:pii.encrypt(tax),tax==null?null:"****"+tax.substring(Math.max(0,tax.length()-4)),body.amount);
        return result(body.invoiceNo);
    }
    @PostMapping("/settlement-invoices/{invoiceId}/red-invoices")
    public ApiResponse<Object> red(@PathVariable long invoiceId,@RequestBody Red body){
        text(body.invoiceNo,64);text(body.reason,500);amount(body.amount);
        var ids=db.queryForList("SELECT settlement_id FROM settlement_invoice WHERE id=?",Long.class,invoiceId);
        if(ids.isEmpty()) throw BusinessException.notFound("票据不存在");
        long id=ids.get(0);
        ledger.authorize(id,"invoice:manage",true);
        var blue=db.queryForMap("SELECT * FROM settlement_invoice WHERE id=? FOR UPDATE",invoiceId);
        if(!"BLUE".equals(blue.get("kind"))) throw BusinessException.invalid("仅可红冲蓝票");
        var cipher=(byte[])blue.get("tax_no_cipher");
        int version=((Number)blue.get("version_no")).intValue();
        if(retry(body.invoiceNo,id,"RED",version,invoiceId,blue.get("title").toString(),cipher==null?null:pii.decrypt(cipher),body.amount,body.reason)) return result(body.invoiceNo);
        var reversals=db.queryForList("SELECT amount FROM settlement_invoice WHERE original_id=? FOR UPDATE",BigDecimal.class,invoiceId);
        var remaining=(BigDecimal)blue.get("amount");
        for(var value:reversals) remaining=remaining.subtract(value);
        if(body.amount.compareTo(remaining)>0) throw BusinessException.conflict("INVOICE_LIMIT_EXCEEDED","超过原蓝票可红冲余额");
        db.update("INSERT INTO settlement_invoice(settlement_id,version_no,invoice_no,kind,original_id,title,tax_no_cipher,tax_no_mask,amount,issued_at) SELECT settlement_id,version_no,?,'RED',id,title,tax_no_cipher,tax_no_mask,?,UTC_TIMESTAMP(3) FROM settlement_invoice WHERE id=?",body.invoiceNo,body.amount,invoiceId);
        db.update("INSERT INTO settlement_action_log(resource_type,resource_id,action_type,reason,actor_account_id) SELECT 'SETTLEMENT_INVOICE',id,'RED',?,? FROM settlement_invoice WHERE invoice_no=?",body.reason,identity.currentActor().accountId(),body.invoiceNo);
        return result(body.invoiceNo);
    }
}
