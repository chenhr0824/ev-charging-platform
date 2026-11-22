package com.evcharging.settlement;

import com.evcharging.billing.dto.BillingViews.Order;
import com.evcharging.billing.service.facade.BillingFactFacade;
import com.evcharging.common.*;
import com.evcharging.membership.service.facade.IdentityFacade;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static com.evcharging.settlement.SettlementInvoiceController.amount;
import static com.evcharging.settlement.SettlementInvoiceController.text;

@RestController
@RequestMapping("/api")
@Transactional(isolation=Isolation.READ_COMMITTED)
public class CustomerInvoiceController {
    private final JdbcTemplate db;
    private final BillingFactFacade billing;
    private final IdentityFacade identity;
    private final SensitiveFields pii;

    public CustomerInvoiceController(JdbcTemplate db,BillingFactFacade billing,IdentityFacade identity,SensitiveFields pii){
        this.db=db;this.billing=billing;this.identity=identity;this.pii=pii;
    }
    record Application(String applicationNo,long orderId,String title,String taxNo,String deliveryEmail,BigDecimal amount){}
    record Issue(String invoiceNo,String fileReference){}
    record Reason(String reason){}
    record Red(String applicationNo,String invoiceNo,String fileReference,BigDecimal amount,String reason){}
    private Order order(long id,boolean self){
        var actor=identity.currentActor();
        identity.requirePermission(actor,self?"invoice:self":"invoice:manage",null);
        if(db.queryForList("SELECT id FROM charging_order WHERE id=? FOR UPDATE",Long.class,id).isEmpty()) throw BusinessException.notFound("订单不存在");
        var order=billing.getOrderFacts(id).order();
        if(self && !Objects.equals(order.userId(),actor.memberUserId())) throw BusinessException.forbidden("仅限本人订单");
        if(!self) identity.requirePermission(actor,"invoice:manage",order.operatorIdSnapshot());
        return order;
    }
    private Order invoiceOrder(long id,boolean self){
        var ids=db.queryForList("SELECT order_id FROM customer_invoice_record WHERE id=?",Long.class,id);
        if(ids.isEmpty()) throw BusinessException.notFound("发票申请不存在");
        return order(ids.get(0),self);
    }
    private Map<String,Object> row(long id){return db.queryForMap("SELECT * FROM customer_invoice_record WHERE id=?",id);}
    private ApiResponse<Object> result(long id){
        return new ApiResponse<>("OK","成功",db.queryForMap("SELECT id,application_no applicationNo,member_user_id memberUserId,order_id orderId,invoice_no invoiceNo,kind,original_id originalId,title,tax_no_mask taxNoMask,delivery_email_mask deliveryEmailMask,amount,status,applied_at appliedAt,issued_at issuedAt FROM customer_invoice_record WHERE id=?",id));
    }
    private void audit(long id,String action,String reason){
        db.update("INSERT INTO settlement_action_log(resource_type,resource_id,action_type,reason,actor_account_id) VALUES('CUSTOMER_INVOICE',?,?,?,?)",id,action,reason,identity.currentActor().accountId());
    }
    private void validate(Application body){
        text(body.title,128);text(body.deliveryEmail,128);amount(body.amount);
        if(!body.deliveryEmail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw BusinessException.invalid("邮箱格式错误");
        if(body.taxNo!=null && !body.taxNo.isBlank()) text(body.taxNo,64);
    }
    private static String tax(Application body){return body.taxNo==null || body.taxNo.isBlank()?null:body.taxNo.trim();}
    private static String taxMask(String tax){return tax==null?null:"****"+tax.substring(Math.max(0,tax.length()-4));}
    private static String emailMask(String email){return "***"+email.substring(email.indexOf('@'));}
    private static void limit(BigDecimal requested,BigDecimal available){
        if(requested.compareTo(available)>0) throw BusinessException.conflict("INVOICE_LIMIT_EXCEEDED","金额超过可开票或可红冲余额");
    }
    private BigDecimal availableToInvoice(Order order, long excludedId) {
        var reserved = db.queryForObject("""
                SELECT COALESCE(SUM(IF(kind='RED',-amount,amount)),0) FROM customer_invoice_record
                WHERE order_id=? AND id<>? AND status IN ('APPLIED','PROCESSING','ISSUED')
                """, BigDecimal.class, order.id(), excludedId);
        return order.netPaidAmount().subtract(reserved);
    }

    private static void state(Map<String,Object> row,String... states){
        if(!"BLUE".equals(row.get("kind")) || !Arrays.asList(states).contains(row.get("status"))) throw BusinessException.conflict("INVALID_STATE","当前票据状态不允许此操作");
    }
    @PostMapping("/me/invoice-applications")
    public ApiResponse<Object> apply(@RequestBody Application body){
        validate(body);text(body.applicationNo,32);
        var order=order(body.orderId,true);
        var existing=db.queryForList("SELECT * FROM customer_invoice_record WHERE application_no=?",body.applicationNo);
        String tax=tax(body);
        if(!existing.isEmpty()){
            var r=existing.get(0);
            var cipher=(byte[])r.get("tax_no_cipher");
            if(((Number)r.get("order_id")).longValue()==body.orderId && "BLUE".equals(r.get("kind")) && body.title.equals(r.get("title"))
                && Objects.equals(tax,cipher==null?null:pii.decrypt(cipher)) && body.deliveryEmail.equals(pii.decrypt((byte[])r.get("delivery_email_cipher")))
                && body.amount.compareTo((BigDecimal)r.get("amount"))==0) return result(((Number)r.get("id")).longValue());
            throw BusinessException.conflict("IDEMPOTENCY_CONFLICT","申请号已关联其他内容");
        }
        limit(body.amount,availableToInvoice(order,0));
        db.update("INSERT INTO customer_invoice_record(application_no,member_user_id,order_id,kind,title,tax_no_cipher,tax_no_mask,delivery_email_cipher,delivery_email_mask,amount,status,applied_at) VALUES(?,?,?,'BLUE',?,?,?,?,?,?,'APPLIED',UTC_TIMESTAMP(3))",
                body.applicationNo,order.userId(),body.orderId,body.title,tax==null?null:pii.encrypt(tax),taxMask(tax),pii.encrypt(body.deliveryEmail),emailMask(body.deliveryEmail),body.amount);
        return result(db.queryForObject("SELECT LAST_INSERT_ID()",Long.class));
    }
    @PostMapping("/me/invoice-applications/{id}/resubmit")
    public ApiResponse<Object> resubmit(@PathVariable long id,@RequestBody Application body){
        validate(body);
        var order=invoiceOrder(id,true);
        state(row(id),"REJECTED");limit(body.amount,availableToInvoice(order,id));
        var tax=tax(body);
        db.update("UPDATE customer_invoice_record SET title=?,tax_no_cipher=?,tax_no_mask=?,delivery_email_cipher=?,delivery_email_mask=?,amount=?,status='APPLIED',applied_at=UTC_TIMESTAMP(3) WHERE id=?",
                body.title,tax==null?null:pii.encrypt(tax),taxMask(tax),pii.encrypt(body.deliveryEmail),emailMask(body.deliveryEmail),body.amount,id);
        return result(id);
    }
    @PostMapping("/invoice-applications/{id}/process")
    public ApiResponse<Object> process(@PathVariable long id){
        invoiceOrder(id,false);state(row(id),"APPLIED");
        db.update("UPDATE customer_invoice_record SET status='PROCESSING' WHERE id=?",id);
        return result(id);
    }
    @PostMapping("/invoice-applications/{id}/reject")
    public ApiResponse<Object> reject(@PathVariable long id,@RequestBody Reason body){
        invoiceOrder(id,false);state(row(id),"APPLIED","PROCESSING");text(body.reason,500);
        db.update("UPDATE customer_invoice_record SET status='REJECTED' WHERE id=?",id);
        audit(id,"REJECT",body.reason);
        return result(id);
    }
    private static Path file(String reference){
        String directory=System.getenv("EV_INVOICE_FILE_DIR");
        if(reference==null || reference.length()>240 || !reference.matches("(?:[a-zA-Z0-9_-]{1,64}/)*[a-zA-Z0-9_-]{1,100}\\.pdf")) throw BusinessException.invalid("请填写票据目录内的 PDF 文件名");
        if(directory==null || directory.isBlank()) throw BusinessException.notFound("未配置票据文件目录");
        var file=Path.of(directory);
        for(var part:reference.split("/")){
            file=file.resolve(part);
            if(Files.isSymbolicLink(file)) throw BusinessException.invalid("文件目录不允许符号链接");
        }
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw BusinessException.notFound("票据文件不存在");
        return file;
    }
    @PostMapping("/invoice-applications/{id}/issue")
    public ApiResponse<Object> issue(@PathVariable long id,@RequestBody Issue body){
        var order=invoiceOrder(id,false);var r=row(id);
        text(body.invoiceNo,64);file(body.fileReference);
        if("ISSUED".equals(r.get("status")) && body.invoiceNo.equals(r.get("invoice_no")) && body.fileReference.equals(r.get("file_reference"))) return result(id);
        state(r,"PROCESSING");limit((BigDecimal)r.get("amount"),availableToInvoice(order,id));
        db.update("UPDATE customer_invoice_record SET status='ISSUED',invoice_no=?,file_reference=?,issued_at=UTC_TIMESTAMP(3) WHERE id=?",body.invoiceNo,body.fileReference,id);
        return result(id);
    }
    @PostMapping("/customer-invoices/{id}/red-invoices")
    public ApiResponse<Object> red(@PathVariable long id,@RequestBody Red body){
        invoiceOrder(id,false);var blue=row(id);state(blue,"ISSUED");
        text(body.applicationNo,32);text(body.invoiceNo,64);text(body.reason,500);amount(body.amount);file(body.fileReference);
        var prior=db.queryForList("SELECT id FROM customer_invoice_record WHERE original_id=? AND application_no=? AND invoice_no=? AND file_reference=? AND amount=?",Long.class,id,body.applicationNo,body.invoiceNo,body.fileReference,body.amount);
        if(!prior.isEmpty() && db.queryForObject("SELECT COUNT(*) FROM settlement_action_log WHERE resource_type='CUSTOMER_INVOICE' AND resource_id=? AND reason=?",Integer.class,prior.get(0),body.reason)>0) return result(prior.get(0));
        if(db.queryForObject("SELECT COUNT(*) FROM customer_invoice_record WHERE invoice_no=? OR application_no=?",Integer.class,body.invoiceNo,body.applicationNo)>0) throw BusinessException.conflict("IDEMPOTENCY_CONFLICT","票据编号已被使用");
        var reversed=db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM customer_invoice_record WHERE original_id=?",BigDecimal.class,id);
        limit(body.amount,((BigDecimal)blue.get("amount")).subtract(reversed));
        db.update("INSERT INTO customer_invoice_record(application_no,invoice_no,member_user_id,order_id,kind,original_id,title,tax_no_cipher,tax_no_mask,delivery_email_cipher,delivery_email_mask,amount,status,applied_at,issued_at,file_reference) SELECT ?,?,member_user_id,order_id,'RED',id,title,tax_no_cipher,tax_no_mask,delivery_email_cipher,delivery_email_mask,?,'ISSUED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3),? FROM customer_invoice_record WHERE id=?",body.applicationNo,body.invoiceNo,body.amount,body.fileReference,id);
        long red=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);audit(red,"RED",body.reason);
        return result(red);
    }
    private String ownedFile(long id){
        invoiceOrder(id,true);var r=row(id);
        if(!"ISSUED".equals(r.get("status"))) throw BusinessException.conflict("INVALID_STATE","票据尚未开具");
        String ref=(String)r.get("file_reference");file(ref);return ref;
    }
    private record Ticket(String token,Instant expires){}
    @GetMapping("/me/invoice-applications/{id}/file")
    public ApiResponse<Object> link(@PathVariable long id,HttpSession session){
        String ref=ownedFile(id);
        var ticket=new Ticket(UUID.randomUUID().toString(),Instant.now().plusSeconds(120));
        session.setAttribute("invoice-file-"+id,ticket);
        return new ApiResponse<>("OK","成功",Map.of("fileName",file(ref).getFileName().toString(),"downloadUrl","/api/me/invoice-applications/"+id+"/download?token="+ticket.token,"expiresAt",ticket.expires));
    }
    @GetMapping("/me/invoice-applications/{id}/download")
    public ResponseEntity<FileSystemResource> download(@PathVariable long id,@RequestParam String token,HttpSession session){
        var ticket=(Ticket)session.getAttribute("invoice-file-"+id);
        if(ticket==null || !ticket.expires.isAfter(Instant.now()) || !ticket.token.equals(token)) throw BusinessException.forbidden("下载链接已失效");
        String ref=ownedFile(id);
        audit(id,"DOWNLOAD","本人下载电子票据");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file(ref).getFileName().toString()).build().toString()).body(new FileSystemResource(file(ref)));
    }
}
