package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.common.SensitiveFields;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class EnrollmentService {
    private final JdbcTemplate db;
    private final SensitiveFields pii;
    private final IdentityFacade identity;
    private final FleetService fleets;
    private final ProfileVehicleService vehicles;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public EnrollmentService(JdbcTemplate db, SensitiveFields pii, IdentityFacade identity,
                             FleetService fleets, ProfileVehicleService vehicles) {
        this.db = db;
        this.pii = pii;
        this.identity = identity;
        this.fleets = fleets;
        this.vehicles = vehicles;
    }

    public record Login(String username, String password) {}
    public record FleetAccount(String fleetName, String username, String password, BigDecimal creditLimit) {}
    public record Driver(String username, String password, BigDecimal limit, String plateNo, String model,
                         BigDecimal batteryCapacityKwh, BigDecimal maxChargePowerKw, boolean fastChargeSupported) {}
    public record Review(long id, String username, String legalName) {}

    private long lastId() {
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long account(Login login, String type) {
        if (login == null || login.username() == null || !login.username().matches("[a-zA-Z0-9_]{4,40}")
                || login.password() == null || login.password().length() < 8
                || login.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw BusinessException.invalid("账号需 4–40 个字母、数字或下划线，密码至少 8 位且最多 72 字节");
        }
        try {
            db.update("INSERT INTO sys_account(username,password_hash,account_type,status) VALUES(?,?,?,'ACTIVE')",
                    login.username(), encoder.encode(login.password()), type);
        } catch (DuplicateKeyException ex) {
            throw BusinessException.conflict("STATE_CONFLICT", "该账号已使用");
        }
        long id = lastId();
        if (db.update("""
                INSERT INTO sys_user_role(account_id,role_id) SELECT ?,id FROM sys_role
                WHERE role_code=? AND status='ACTIVE'
                """, id, type) != 1) throw BusinessException.conflict("STATE_CONFLICT", "缺少业务角色配置");
        return id;
    }

    public long register(Login login) {
        return owner(login, null, null);
    }

    private long owner(Login login, Long fleet, BigDecimal limit) {
        long account = account(login, "OWNER");
        db.update("""
                INSERT INTO member_user(account_id,real_name_status,member_level,register_channel,registered_at,
                fleet_id,member_monthly_limit,status) VALUES(?,'UNVERIFIED','NORMAL',?,UTC_TIMESTAMP(3),?,?,'ACTIVE')
                """, account, fleet == null ? "WEB" : "ADMIN", fleet, limit);
        long member = lastId();
        db.update("INSERT INTO member_account(user_id,status) VALUES(?,'ACTIVE')", member);
        return member;
    }

    public void submitIdentity(CurrentActor actor, String name) {
        identity.requirePermission(actor, "membership:self", null);
        if (name == null || name.isBlank() || name.length() > 60) throw BusinessException.invalid("请填写姓名");
        if (db.update("""
                UPDATE member_user SET legal_name_cipher=?,real_name_status='PENDING'
                WHERE id=? AND account_id=? AND real_name_status IN ('UNVERIFIED','REJECTED')
                """, pii.encrypt(name.strip()), actor.memberUserId(), actor.accountId()) != 1)
            throw BusinessException.conflict("STATE_CONFLICT", "当前状态无法提交实名申请");
    }

    public List<Review> pending(CurrentActor actor) {
        manager(actor);
        return db.query("""
                SELECT u.id,a.username,u.legal_name_cipher FROM member_user u JOIN sys_account a ON a.id=u.account_id
                WHERE u.real_name_status='PENDING' AND u.legal_name_cipher IS NOT NULL ORDER BY u.id LIMIT 100
                """, (rs,n) -> new Review(rs.getLong(1),rs.getString(2),pii.decrypt(rs.getBytes(3))));
    }

    public void review(CurrentActor actor, long id, boolean approved, String reference) {
        manager(actor);
        if (reference == null || reference.isBlank() || reference.length() > 100)
            throw BusinessException.invalid("请填写人工核验记录编号");
        if (db.update("""
                UPDATE member_user SET real_name_status=?,reviewed_by=?,reviewed_at=UTC_TIMESTAMP(3),
                verification_ref_cipher=? WHERE id=? AND real_name_status='PENDING'
                """, approved ? "VERIFIED" : "REJECTED", actor.accountId(), pii.encrypt(reference.strip()), id) != 1)
            throw BusinessException.conflict("STATE_CONFLICT", "申请已处理或不存在");
    }

    public String claimWelcome(CurrentActor actor) {
        identity.requirePermission(actor, "membership:self", null);
        var status = db.queryForList("SELECT real_name_status FROM member_user WHERE id=? FOR UPDATE",
                String.class, actor.memberUserId());
        if (!status.equals(List.of("VERIFIED")) || db.queryForObject(
                "SELECT COUNT(*) FROM vehicle_binding WHERE user_id=? AND status='ACTIVE'", Long.class, actor.memberUserId()) == 0)
            throw BusinessException.conflict("STATE_CONFLICT", "请先完成实名核验并绑定车辆");
        String code = "WELCOME-" + actor.memberUserId();
        var existing = db.queryForList("SELECT id FROM coupon_issue WHERE coupon_code=? AND user_id=?",
                Long.class, code, actor.memberUserId());
        if (!existing.isEmpty()) return existing.get(0).toString();
        if (db.update("""
                UPDATE coupon_activity SET issued_count=issued_count+1 WHERE campaign_key='WELCOME'
                AND status='ACTIVE' AND UTC_TIMESTAMP(3)>=valid_from AND UTC_TIMESTAMP(3)<valid_to AND issued_count<total_quota
                """) != 1) throw BusinessException.conflict("COUPON_UNAVAILABLE", "新人活动未开放或券已领完");
        db.update("""
                INSERT INTO coupon_issue(activity_id,user_id,coupon_code,face_value_snapshot,threshold_snapshot,
                valid_from,valid_to,status,issued_at,applicable_station_id_snapshot,target_member_level_snapshot)
                SELECT id,?,?,face_value,threshold_amount,UTC_TIMESTAMP(3),
                LEAST(valid_to,UTC_TIMESTAMP(3)+INTERVAL 30 DAY),'UNUSED',UTC_TIMESTAMP(3),applicable_station_id,target_member_level
                FROM coupon_activity WHERE campaign_key='WELCOME'
                """,actor.memberUserId(),code);
        return Long.toString(lastId());
    }

    private void manager(CurrentActor actor) {
        identity.requirePermission(actor, "membership:manage", null);
        if (!actor.allOperators()) throw BusinessException.forbidden("需要平台会员管理权限");
    }

    public List<Map<String,Object>> members(CurrentActor actor, String prefix) {
        manager(actor);
        if (prefix == null || prefix.isBlank() || prefix.length()>50) return List.of();
        return db.queryForList("""
                SELECT CAST(u.id AS CHAR) id,a.username,u.member_level memberLevel FROM member_user u
                JOIN sys_account a ON a.id=u.account_id WHERE LEFT(a.username,CHAR_LENGTH(?))=?
                AND u.status='ACTIVE' ORDER BY a.username LIMIT 30
                """,prefix,prefix);
    }

    public long createFleet(CurrentActor actor, FleetAccount input) {
        manager(actor);
        if (input.fleetName()==null || input.fleetName().isBlank() || input.fleetName().length()>100)
            throw BusinessException.invalid("车队名称无效");
        amount(input.creditLimit());
        long account = account(new Login(input.username(),input.password()), "FLEET");
        db.update("INSERT INTO fleet(account_id,fleet_name,credit_limit,status) VALUES(?,?,?,'ACTIVE')",
                account,input.fleetName().strip(),input.creditLimit());
        return lastId();
    }

    private static void amount(BigDecimal value) {
        if (value==null || value.signum()<0 || value.scale()>2 || value.compareTo(new BigDecimal("9999999999.99"))>0)
            throw BusinessException.invalid("额度必须为非负两位小数");
    }

    public List<Map<String,Object>> fleetDirectory(CurrentActor actor) {
        identity.requirePermission(actor,"fleet:manage",null);
        if (actor.roles().contains("ADMIN") && actor.allOperators())
            return db.queryForList("SELECT CAST(id AS CHAR) id,fleet_name fleetName FROM fleet ORDER BY id");
        return db.queryForList("SELECT CAST(id AS CHAR) id,fleet_name fleetName FROM fleet WHERE account_id=?",
                actor.accountId());
    }

    public List<String> addDrivers(CurrentActor actor, long fleetId, List<Driver> drivers) {
        fleets.get(actor,fleetId);
        if (drivers == null || drivers.isEmpty() || drivers.size()>30)
            throw BusinessException.invalid("每批需包含 1–30 名用车人");
        List<String> ids = new ArrayList<>();
        for (Driver driver : drivers) {
            if (driver == null) throw BusinessException.invalid("请填写用车人信息");
            amount(driver.limit());
            long id = owner(new Login(driver.username(),driver.password()),fleetId,driver.limit());
            vehicles.bindVehicle(id,driver.plateNo(),driver.model(),driver.batteryCapacityKwh(),
                    driver.maxChargePowerKw(),driver.fastChargeSupported());
            ids.add(Long.toString(id));
        }
        return ids;
    }

    public void transferDriver(CurrentActor actor, long fleetId, long memberId, BigDecimal limit) {
        manager(actor);
        fleets.get(actor, fleetId);
        amount(limit);
        if (db.queryForList("SELECT id FROM member_user WHERE id=? AND status='ACTIVE' FOR UPDATE",
                Long.class, memberId).isEmpty()) throw BusinessException.notFound("会员不存在");
        ensureNoActiveOrder(memberId);
        db.update("UPDATE member_user SET fleet_id=?,member_monthly_limit=? WHERE id=?",fleetId,limit,memberId);
    }

    private void ensureNoActiveOrder(long memberId) {
        if (db.queryForObject("SELECT COUNT(*) FROM charging_order WHERE user_id=? AND status IN ('CHARGING','REVIEWING')",
                Long.class,memberId)>0) throw BusinessException.conflict("STATE_CONFLICT","存在进行中的订单");
    }

    public void removeDriver(CurrentActor actor,long fleetId,long userId) {
        fleets.get(actor,fleetId);
        var members=db.queryForList("SELECT id FROM member_user WHERE id=? AND fleet_id=? FOR UPDATE",Long.class,userId,fleetId);
        if (members.isEmpty()) throw BusinessException.notFound("车队成员不存在");
        ensureNoActiveOrder(userId);
        db.update("UPDATE member_user SET fleet_id=NULL,member_monthly_limit=NULL WHERE id=?",userId);
    }
}
