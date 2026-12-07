package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.common.SensitiveFields;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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

    private record Login(String username, String password) {}
    public record Registration(String username, String password, String phone) {}
    public record FleetAccount(String fleetName, String username, String password, BigDecimal creditLimit,
                               String contactPhone) {}
    public record Driver(String username, String password, BigDecimal limit, String plateNo, String model,
                         BigDecimal batteryCapacityKwh, BigDecimal maxChargePowerKw, boolean fastChargeSupported,
                         String phone) {}
    public record Review(long id, String username, String legalName) {}
    public record ReviewAudit(long id, long memberId, String memberUsername, String reviewerUsername,
                              String decision, String reference, Instant reviewedAt) {}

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

    public long register(Registration input) {
        String phone = ProfileVehicleService.normalizePhone(input.phone());
        return owner(new Login(input.username(), input.password()), phone, null, null);
    }

    private long owner(Login login, String phone, Long fleet, BigDecimal limit) {
        long account = account(login, "OWNER");
        if (phone != null) vehicles.writeAccountPhone(account, phone);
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
        var pending = db.queryForList("""
                SELECT account_id FROM member_user WHERE id=? AND real_name_status='PENDING' FOR UPDATE
                """, Long.class, id);
        if (pending.isEmpty()) throw BusinessException.conflict("STATE_CONFLICT", "申请已处理或不存在");
        if (pending.get(0).equals(actor.accountId()))
            throw BusinessException.forbidden("不能审核本人的实名申请");
        byte[] referenceCipher = pii.encrypt(reference.strip());
        var at = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        if (db.update("""
                UPDATE member_user SET real_name_status=?,reviewed_by=?,reviewed_at=?,verification_ref_cipher=?
                WHERE id=? AND real_name_status='PENDING'
                """, approved ? "VERIFIED" : "REJECTED", actor.accountId(), at, referenceCipher, id) != 1)
            throw BusinessException.conflict("STATE_CONFLICT", "申请已处理或不存在");
        db.update("""
                INSERT INTO member_identity_review(member_id,reviewer_account_id,decision,
                verification_ref_cipher,reviewed_at) VALUES(?,?,?,?,?)
                """, id, actor.accountId(), approved ? "APPROVED" : "REJECTED", referenceCipher, at);
    }

    public List<ReviewAudit> reviewHistory(CurrentActor actor) {
        manager(actor);
        return db.query("""
                SELECT l.id,l.member_id,mu.username,ra.username,l.decision,l.verification_ref_cipher,l.reviewed_at
                FROM member_identity_review l
                JOIN member_user u ON u.id=l.member_id
                JOIN sys_account mu ON mu.id=u.account_id
                JOIN sys_account ra ON ra.id=l.reviewer_account_id
                ORDER BY l.reviewed_at DESC,l.id DESC LIMIT 50
                """, (rs, n) -> new ReviewAudit(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getString(5), pii.decrypt(rs.getBytes(6)),
                rs.getObject(7, LocalDateTime.class).toInstant(ZoneOffset.UTC)));
    }

    public String claimWelcome(CurrentActor actor) {
        identity.requirePermission(actor, "membership:self", null);
        Long userId = actor.memberUserId();
        var status = db.queryForList("""
                SELECT real_name_status FROM member_user WHERE id=? AND account_id=? AND status='ACTIVE' FOR UPDATE
                """, String.class, userId, actor.accountId());
        if (status.isEmpty()) throw BusinessException.forbidden("当前会员无法领取优惠券");
        var existing = db.queryForList("""
                SELECT i.id FROM coupon_issue i JOIN coupon_activity a ON a.id=i.activity_id
                WHERE a.campaign_key='WELCOME' AND i.user_id=? ORDER BY i.id LIMIT 1
                """, Long.class, userId);
        if (!existing.isEmpty()) return existing.get(0).toString();
        if (!status.equals(List.of("VERIFIED")) || !Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM vehicle_binding b JOIN member_vehicle v ON v.id=b.vehicle_id
                WHERE b.user_id=? AND b.status='ACTIVE' AND v.status='ACTIVE')
                """, Boolean.class, userId))) {
            throw BusinessException.conflict("STATE_CONFLICT", "请先完成实名核验并绑定车辆");
        }
        var now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        if (db.update("""
                UPDATE coupon_activity a JOIN member_user u ON u.id=?
                SET a.issued_count=a.issued_count+1
                WHERE a.campaign_key='WELCOME' AND a.status='ACTIVE' AND ?>=a.valid_from AND ?<a.valid_to
                AND a.issued_count<a.total_quota
                AND (a.target_user_id IS NULL OR a.target_user_id=u.id)
                AND (a.target_member_level IS NULL OR a.target_member_level=u.member_level)
                AND (a.target_fleet_id IS NULL OR a.target_fleet_id=u.fleet_id)
                """, userId, now, now) != 1) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "新人活动未开放、券已领完或您不在发放范围");
        }
        db.update("""
                INSERT INTO coupon_issue(activity_id,user_id,coupon_code,face_value_snapshot,threshold_snapshot,
                valid_from,valid_to,status,issued_at,applicable_station_id_snapshot,target_member_level_snapshot)
                SELECT id,?,?,face_value,threshold_amount,?,
                LEAST(valid_to,DATE_ADD(CAST(? AS DATETIME(3)), INTERVAL 30 DAY)),
                'UNUSED',?,applicable_station_id,target_member_level
                FROM coupon_activity WHERE campaign_key='WELCOME'
                """, userId, "WELCOME-" + userId, now, now, now);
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
                AND u.status='ACTIVE' AND a.status='ACTIVE' ORDER BY a.username LIMIT 30
                """,prefix,prefix);
    }

    public List<Map<String,Object>> membersByPhone(CurrentActor actor, String phone) {
        manager(actor);
        String normalized = ProfileVehicleService.normalizePhone(phone);
        return db.queryForList("""
                SELECT CAST(u.id AS CHAR) id,a.username,u.member_level memberLevel FROM member_user u
                JOIN sys_account a ON a.id=u.account_id
                WHERE a.phone_hash IN (?,?) AND u.status='ACTIVE' AND a.status='ACTIVE' ORDER BY a.username
                """, pii.hmac(normalized), vehicles.legacyMainlandPhoneHash(normalized));
    }

    public void updateMemberLevel(CurrentActor actor, long userId, String level) {
        manager(actor);
        if (level == null || !CouponService.MEMBER_LEVELS.contains(level)) {
            throw BusinessException.invalid("请选择有效的会员等级");
        }
        int changed = db.update("UPDATE member_user SET member_level=? WHERE id=? AND status='ACTIVE'", level, userId);
        if (changed != 1) throw BusinessException.notFound("有效会员不存在");
    }

    public long createFleet(CurrentActor actor, FleetAccount input) {
        manager(actor);
        if (input.fleetName()==null || input.fleetName().isBlank() || input.fleetName().length()>100)
            throw BusinessException.invalid("车队名称无效");
        amount(input.creditLimit());
        long account = account(new Login(input.username(),input.password()), "FLEET");
        db.update("INSERT INTO fleet(account_id,fleet_name,credit_limit,status) VALUES(?,?,?,'ACTIVE')",
                account,input.fleetName().strip(),input.creditLimit());
        long fleetId = lastId();
        if (input.contactPhone() != null) writeContactPhone(fleetId, input.contactPhone());
        return fleetId;
    }

    public void updateContactPhone(CurrentActor actor, long fleetId, String phone) {
        fleets.get(actor, fleetId);
        writeContactPhone(fleetId, phone);
    }

    private void writeContactPhone(long fleetId, String phone) {
        String normalized = phone == null ? null : ProfileVehicleService.normalizePhone(phone);
        db.update("UPDATE fleet SET contact_phone_cipher=?,contact_phone_mask=? WHERE id=?",
                normalized == null ? null : pii.encrypt(normalized),
                normalized == null ? null : ProfileVehicleService.phoneMask(normalized), fleetId);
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
        if (!"ACTIVE".equals(fleets.get(actor, fleetId).status())) {
            throw BusinessException.conflict("STATE_CONFLICT", "停用车队无法开卡");
        }
        if (drivers == null || drivers.isEmpty() || drivers.size()>30)
            throw BusinessException.invalid("每批需包含 1–30 名用车人");
        List<String> ids = new ArrayList<>();
        for (Driver driver : drivers) {
            if (driver == null) throw BusinessException.invalid("请填写用车人信息");
            amount(driver.limit());
            long id = owner(new Login(driver.username(), driver.password()), driver.phone(), fleetId, driver.limit());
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
        fleets.validateMemberLimit(actor, fleetId, memberId, limit);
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
