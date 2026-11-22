package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/service-requests")
@Transactional
public class ServiceRequestController {
    private final IdentityFacade identity;
    private final JdbcTemplate db;

    public ServiceRequestController(IdentityFacade identity, JdbcTemplate db) {
        this.identity = identity;
        this.db = db;
    }
    record Input(String kind, Long orderId, Integer rating, String description) {}
    record Decision(String status, String reply) {}

    private String content(String text) {
        if (text == null || text.isBlank() || text.length() > 500) throw BusinessException.invalid("请输入 1–500 字");
        return text.strip();
    }

    @PostMapping
    public ApiResponse<Long> submit(@RequestBody Input body) {
        var actor = identity.currentActor();
        String kind = body.kind();
        if (kind == null || !Set.of("FAULT","REVIEW","CORPORATE","PRICE").contains(kind))
            throw BusinessException.invalid("请选择业务类型");
        Long fleet = null;
        boolean review = kind.equals("REVIEW");
        if (kind.equals("FAULT") || review) {
            identity.requirePermission(actor,"orders:self",null);
            var states = db.queryForList("SELECT status FROM charging_order WHERE id=? AND user_id=? FOR UPDATE",
                    String.class,body.orderId(),actor.memberUserId());
            if (states.isEmpty()) throw BusinessException.notFound("本人订单不存在");
            if (review && !states.contains("PAID")) throw BusinessException.conflict("STATE_CONFLICT","请先完成订单支付");
        } else {
            identity.requirePermission(actor,"fleet:manage",null);
            fleet = actor.fleetId();
            if (fleet == null || body.orderId()!=null) throw BusinessException.invalid("请使用企业账号提交申请");
        }
        if (review && (body.rating()==null || body.rating()<1 || body.rating()>5) || !review && body.rating()!=null)
            throw BusinessException.invalid("评价需填写 1–5 星");
        try {
            db.update("INSERT INTO service_request(kind,applicant,order_id,fleet_id,rating,description,status) VALUES(?,?,?,?,?,?,?)",
                    kind,actor.accountId(),body.orderId(),fleet,body.rating(),content(body.description()),review?"PUBLISHED":"PENDING");
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("ALREADY_REVIEWED","此订单已评价");
        }
        return new ApiResponse<>("OK","已提交",db.queryForObject("SELECT LAST_INSERT_ID()",Long.class));
    }

    private String staffScope(CurrentActor actor) {
        boolean ops = actor.permissions().contains("monitoring:manage");
        boolean enterprise = actor.allOperators() && actor.permissions().contains("membership:manage");
        if (!ops && !enterprise) throw BusinessException.forbidden("缺少受理权限");
        String scope = "1=0";
        if (ops && (actor.allOperators() || !actor.operatorIds().isEmpty())) {
            scope += " OR (r.kind IN ('FAULT','REVIEW')" + (actor.allOperators() ? "" :
                " AND o.operator_id_snapshot IN (" + String.join(",",actor.operatorIds().stream().map(String::valueOf).toList()) + ")") + ")";
        }
        if (enterprise) scope += " OR r.kind IN ('PRICE','CORPORATE')";
        return "(" + scope + ")";
    }

    @GetMapping
    public ApiResponse<List<Map<String,Object>>> list(@RequestParam(defaultValue="false") boolean staff,
                                                       @RequestParam(defaultValue="0") long before) {
        var actor = identity.currentActor();
        String where = staff ? staffScope(actor) : "r.applicant=?";
        String sql = """
            SELECT r.id,r.kind,r.order_id orderId,r.fleet_id fleetId,r.rating,r.description,r.status,r.reply,
                   r.created_at createdAt,o.gun_id gunId FROM service_request r
            LEFT JOIN charging_order o ON o.id=r.order_id WHERE
            """ + where + " AND (?=0 OR r.id<?) ORDER BY r.id DESC LIMIT 50";
        return new ApiResponse<>("OK","成功",staff ? db.queryForList(sql,before,before) :
                db.queryForList(sql,actor.accountId(),before,before));
    }

    @PostMapping("/{id}/decision")
    public ApiResponse<Void> decide(@PathVariable long id,@RequestBody Decision decision) {
        var actor = identity.currentActor();
        String scope = staffScope(actor);
        if (decision.status()==null || !Set.of("APPROVED","REJECTED","RESOLVED").contains(decision.status()))
            throw BusinessException.invalid("处理状态无效");
        int changed = db.update("""
            UPDATE service_request r LEFT JOIN charging_order o ON o.id=r.order_id
            SET r.status=?,r.reply=?,r.reviewer=?,r.decided_at=UTC_TIMESTAMP(3)
            WHERE r.id=? AND r.status='PENDING' AND ((r.kind='FAULT' AND ?='RESOLVED')
            OR (r.kind IN ('PRICE','CORPORATE') AND ? IN ('APPROVED','REJECTED'))) AND
            """ + scope,decision.status(),content(decision.reply()),actor.accountId(),id,decision.status(),decision.status());
        if(changed!=1) throw BusinessException.conflict("STATE_CONFLICT","记录已处理或超出受理范围");
        return new ApiResponse<>("OK","处理完成",null);
    }
}
