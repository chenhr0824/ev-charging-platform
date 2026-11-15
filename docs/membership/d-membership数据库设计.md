# D 用户与会员运营模块数据库设计

- 模块：D 用户与会员运营（`membership`）
- 负责人：刘澈
- 日期：2026-11-15
- 状态：设计稿。本文只定义表、字段、约束和局部 ER 草图；正式建表 SQL 待 A/B 模块表结构整合后写入 `database/schema/membership.sql`。

## 1. 模块边界

D 模块负责两类数据：

1. **会员业务数据**：车主档案、车队、车辆、车辆绑定、余额账户、余额流水、优惠活动、优惠券发放与核销。
2. **共享登录与权限数据**：登录账号、角色、权限、账号角色、角色权限。README 约定 D 维护登录、会话、角色校验和公共导航，因此账号与权限表由 D 设计维护，供 A/B/C/E 共用；会话由 Spring Security/Servlet 容器管理，当前不单独建业务表。

D 模块不拥有场站、充电桩、充电枪、充电订单、支付记录、告警、工单、结算单等表。涉及这些表的外键在本文中标记为“外部依赖”，正式 DDL 需要等对应模块确认表名和主键后再生成。

## 2. 设计约定

| 项目 | 约定 |
| --- | --- |
| 命名 | 表名、列名、索引名使用小写下划线；主键统一 `id`；外键使用被引用实体名加 `_id`。 |
| 主键 | 业务表使用 `BIGINT UNSIGNED` 自增主键；接口中 ID 统一转字符串，避免浏览器大整数精度丢失。 |
| 时间 | 使用 `DATETIME`，业务含义按北京时间解释；区间统一左闭右开。创建/更新时间由数据库默认值维护。 |
| 金额 | 余额、支付、退款、券面额使用 `DECIMAL`，金额单位为元；Java 侧使用 `BigDecimal`。 |
| 电量/功率 | 电池容量使用 `DECIMAL(6,2)`，单位 kWh；最大功率使用 `DECIMAL(6,2)`，单位 kW。 |
| 敏感字段 | 手机号、车牌采用“密文 + 脱敏展示值”双字段；密文由应用层加密后写入，数据库不保存明文。需要唯一检索时另存 HMAC-SHA-256（带密钥的哈希），不使用可被手机号字典枚举的普通 SHA-256。 |
| 状态枚举 | 使用 `VARCHAR` 存储大写枚举值，并在字段字典中列出允许值；正式 DDL 用 `CHECK` 约束限制。 |
| 范式 | 以第三范式为目标。一般不存可由明细重算的统计值；`coupon_activity.issued_count` 是为并发限量发券保留的受控冗余计数器，必须与发券同事务维护并定期对账。余额流水不冗余 `user_id`，通过 `member_account` 关联用户。 |
| 测试数据 | 后续每张表至少准备 20 条贴合业务的测试数据；跨模块共用一组示例 ID。 |

## 3. 表清单总览

| 表名 | 一行代表什么 | 主键 | 外键 |
| --- | --- | --- | --- |
| `sys_account` | 一个可登录系统的账号，包括车主、车队和后台人员 | `id` | 无 |
| `sys_role` | 一个系统角色 | `id` | 无 |
| `sys_permission` | 一个权限点，例如菜单、接口或按钮权限 | `id` | `parent_id → sys_permission.id`（可空，自关联） |
| `sys_user_role` | 一个账号拥有的一个角色 | `(account_id, role_id)` | `account_id → sys_account.id`；`role_id → sys_role.id` |
| `sys_role_permission` | 一个角色拥有的一个权限 | `(role_id, permission_id)` | `role_id → sys_role.id`；`permission_id → sys_permission.id` |
| `member_user` | 一个车主/会员的业务档案 | `id` | `account_id → sys_account.id`；`fleet_id → fleet.id`（可空，当前车队） |
| `fleet` | 一个企业车队 | `id` | `account_id → sys_account.id` |
| `member_vehicle` | 一辆车的物理档案 | `id` | 无 |
| `vehicle_binding` | 一次车辆归属绑定；有效绑定表示当前归属 | `id` | `vehicle_id → member_vehicle.id`；`user_id → member_user.id` |
| `member_account` | 一个会员的余额账户 | `id` | `user_id → member_user.id` |
| `account_transaction` | 一笔余额变动流水 | `id` | `account_id → member_account.id`；`order_id → charging_order.id`（B，外部）；`payment_id → payment_record.id`（B，外部）；`idempotency_key` 唯一 |
| `coupon_activity` | 一个优惠活动/优惠券模板 | `id` | `applicable_station_id → station.id`（A，外部，可空）；`target_fleet_id → fleet.id`（可空）；`target_user_id → member_user.id`（可空）；`created_by → sys_account.id` |
| `coupon_issue` | 一张发放给用户的优惠券实例 | `id` | `activity_id → coupon_activity.id`；`user_id → member_user.id`；`issued_by → sys_account.id`（可空）；场站适用范围为快照值 |
| `coupon_redemption` | 一次优惠券核销，与一张券和一笔订单一一对应 | `id` | `issue_id → coupon_issue.id`；`order_id → charging_order.id`（B，外部）；`redeemed_by → sys_account.id` |

## 4. 字段字典

### 4.1 `sys_account` 登录账号

一行代表一个可登录账号。车主、车队管理员和后台人员都通过该表认证，具体业务身份由 `member_user`、`fleet` 和角色表表达。

`account_type` 仅表示账号注册/业务身份类别，接口授权的唯一依据是 `sys_user_role` 与 `sys_role_permission`，避免同时用账号类型和角色表做权限判断。登录会话按项目骨架的 Spring Security + Session 管理，当前 servlet session 超时为 30 分钟，由容器维护，不在本模块重复建会话业务表；若以后要求多实例间持久化会话，再统一评估 Spring Session JDBC。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 账号 ID | 主键，自增 |
| `username` | VARCHAR(50) | 是 | 登录名 | 唯一 |
| `password_hash` | VARCHAR(100) | 是 | BCrypt 密码哈希 | 不存明文密码 |
| `account_type` | VARCHAR(20) | 是 | 账号类型 | `OWNER`、`FLEET`、`STAFF` |
| `phone_cipher` | VARBINARY(256) | 否 | 手机号密文 | 应用层加密；后台人员可为空 |
| `phone_mask` | VARCHAR(20) | 否 | 手机号脱敏值 | 例如 `138****1234` |
| `phone_hash` | CHAR(64) | 否 | 手机号哈希 | 用于唯一检索；唯一索引，允许空 |
| `status` | VARCHAR(20) | 是 | 账号状态 | `ACTIVE`、`DISABLED`、`LOCKED` |
| `failed_login_count` | INT | 是 | 连续登录失败次数 | 默认 0，登录成功后清零 |
| `locked_until` | DATETIME | 否 | 临时锁定截止时间 | 为空表示未锁定 |
| `last_login_at` | DATETIME | 否 | 最近登录时间 | 登录成功后更新 |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_sys_account_username(username)`、`uk_sys_account_phone_hash(phone_hash)`、`idx_sys_account_status(status)`。

### 4.2 `sys_role` 角色

一行代表一个系统角色，例如平台管理员、运维工程师、客服结算专员、车主、车队管理员。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 角色 ID | 主键，自增 |
| `role_code` | VARCHAR(32) | 是 | 角色编码 | 唯一，例如 `PLATFORM_ADMIN`、`OWNER` |
| `role_name` | VARCHAR(50) | 是 | 角色名称 | 中文展示名 |
| `description` | VARCHAR(255) | 否 | 角色说明 | 描述职责范围 |
| `status` | VARCHAR(20) | 是 | 角色状态 | `ACTIVE`、`DISABLED` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_sys_role_role_code(role_code)`。

### 4.3 `sys_permission` 权限点

一行代表一个可授权资源，例如菜单、接口或按钮。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 权限 ID | 主键，自增 |
| `permission_code` | VARCHAR(64) | 是 | 权限编码 | 唯一，例如 `membership:coupon:redeem` |
| `permission_name` | VARCHAR(50) | 是 | 权限名称 | 中文展示名 |
| `resource_type` | VARCHAR(20) | 是 | 资源类型 | `MENU`、`API`、`BUTTON` |
| `parent_id` | BIGINT UNSIGNED | 否 | 父权限/父菜单 ID | 外键 → `sys_permission.id`；顶级资源为空；仅菜单资源参与层级 |
| `route_path` | VARCHAR(255) | 否 | 前端路由路径 | 菜单资源填写；API 和按钮资源为空 |
| `component_key` | VARCHAR(100) | 否 | 前端组件标识 | 菜单资源使用的前端组件键；由前端白名单解析，不存任意组件路径 |
| `sort_order` | INT | 是 | 同级显示顺序 | 默认 0；同父级按该值排序 |
| `http_method` | VARCHAR(10) | 否 | API 请求方法 | API 权限使用，例如 `GET`、`POST`；其他类型为空 |
| `resource_path` | VARCHAR(255) | 否 | API 路径模板 | API 权限使用，例如 `/api/coupons/{id}`；其他类型为空 |
| `description` | VARCHAR(255) | 否 | 权限说明 | 描述授权范围 |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |

索引：`uk_sys_permission_code(permission_code)`、`idx_sys_permission_parent_sort(parent_id, sort_order)`、`idx_sys_permission_type(resource_type)`。

资源字段约定：`MENU` 填写 `route_path`、`component_key`；`API` 填写 `http_method`、`resource_path`；`BUTTON` 通过 `permission_code` 标识动作。导航可以由后端按当前账号的 RBAC 权限返回，前端只从本地组件白名单中解析 `component_key`。如果最终实现采用固定前端菜单，则数据库仅存 `API`/`BUTTON` 授权项，并删除 `MENU` 相关字段，避免两套菜单配置。

### 4.4 `sys_user_role` 账号角色

一行代表一个账号拥有的一个角色。账号和角色是多对多关系。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `account_id` | BIGINT UNSIGNED | 是 | 账号 ID | 联合主键；外键 → `sys_account.id` |
| `role_id` | BIGINT UNSIGNED | 是 | 角色 ID | 联合主键；外键 → `sys_role.id` |
| `created_at` | DATETIME | 是 | 授权时间 | 默认当前时间 |

索引：主键 `(account_id, role_id)`；`idx_sys_user_role_role(role_id)`。

### 4.5 `sys_role_permission` 角色权限

一行代表一个角色拥有的一个权限。角色和权限是多对多关系。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `role_id` | BIGINT UNSIGNED | 是 | 角色 ID | 联合主键；外键 → `sys_role.id` |
| `permission_id` | BIGINT UNSIGNED | 是 | 权限 ID | 联合主键；外键 → `sys_permission.id` |
| `created_at` | DATETIME | 是 | 授权时间 | 默认当前时间 |

索引：主键 `(role_id, permission_id)`；`idx_sys_role_permission_perm(permission_id)`。

### 4.6 `member_user` 会员档案

一行代表一个车主/会员的业务档案。登录认证信息在 `sys_account`，会员等级、实名状态、注册渠道和车队归属在本表。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 会员 ID | 主键，自增；B 模块订单引用该 ID |
| `account_id` | BIGINT UNSIGNED | 是 | 登录账号 ID | 唯一；外键 → `sys_account.id` |
| `real_name_status` | VARCHAR(20) | 是 | 实名状态 | `UNVERIFIED`、`PENDING`、`VERIFIED`、`REJECTED` |
| `member_level` | VARCHAR(20) | 是 | 会员等级 | `NORMAL`、`SILVER`、`GOLD`、`PLATINUM` |
| `register_channel` | VARCHAR(20) | 是 | 注册渠道 | `APP`、`WEB`、`WECHAT`、`ADMIN` |
| `registered_at` | DATETIME | 是 | 注册时间 | 业务注册时间 |
| `fleet_id` | BIGINT UNSIGNED | 否 | 当前所属车队 ID | 外键 → `fleet.id`；为空表示当前为个人车主；仅表示当前归属，不用于回算历史订单 |
| `member_monthly_limit` | DECIMAL(12,2) | 否 | 车队成员月度消费上限 | 单位元，按自然月统计该成员订单实付金额；大于等于 0；为空表示不设个人上限；扣减和并发规则需由 B 调用 D 的额度服务 |
| `status` | VARCHAR(20) | 是 | 会员状态 | `ACTIVE`、`DISABLED` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_member_user_account(account_id)`、`idx_member_user_fleet(fleet_id)`、`idx_member_user_level(member_level)`。

额度校验：若成员有 `member_monthly_limit`，其自然月实付累计额必须不超过该值；同时车队自然月实付累计额必须不超过 `fleet.credit_limit`，两项分别校验。`NULL` 成员上限表示不设个人上限；车队额度为 0 表示本月不可产生车队额度内的消费。订单创建时由 B 将当时的 `fleet_id`（以及适用时的额度/价格规则标识）写入订单快照；E 按订单快照归集车队账单，不通过会员当前 `fleet_id` 回算历史订单。若团队希望追踪完整成员转队历史，再单独增加 `fleet_membership(user_id, fleet_id, valid_from, valid_to)`，并约定时间边界和禁止有效区间重叠的实现；当前设计以订单快照作为课设最小闭环。

### 4.7 `fleet` 车队

一行代表一个企业车队。车队有自己的登录账号和信用额度，车队成员通过 `member_user.fleet_id` 关联。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 车队 ID | 主键，自增 |
| `account_id` | BIGINT UNSIGNED | 是 | 车队登录账号 ID | 唯一；外键 → `sys_account.id` |
| `fleet_name` | VARCHAR(100) | 是 | 车队名称 | 企业或车队展示名 |
| `contact_phone_cipher` | VARBINARY(256) | 否 | 联系电话密文 | 应用层加密 |
| `contact_phone_mask` | VARCHAR(20) | 否 | 联系电话脱敏值 | 展示用 |
| `credit_limit` | DECIMAL(12,2) | 是 | 车队月度消费额度上限 | 单位元，按自然月汇总车队订单实付金额；默认 0；大于等于 0；具体生效周期需通过账期和额度校验服务执行 |
| `status` | VARCHAR(20) | 是 | 车队状态 | `ACTIVE`、`DISABLED` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_fleet_account(account_id)`、`idx_fleet_status(status)`。

### 4.8 `member_vehicle` 车辆档案

一行代表一辆车的物理档案。车辆当前归属不直接放在本表，而由 `vehicle_binding` 的有效绑定表达，以便保留历史归属。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 车辆 ID | 主键，自增；B 模块订单引用该 ID |
| `plate_hash` | CHAR(64) | 是 | 车牌哈希 | 唯一；用于加密车牌的唯一检索 |
| `plate_cipher` | VARBINARY(256) | 是 | 车牌密文 | 应用层加密，不存明文 |
| `plate_mask` | VARCHAR(20) | 是 | 车牌脱敏值 | 例如 `京A****5` |
| `model` | VARCHAR(50) | 否 | 车型 | 品牌型号展示文本 |
| `battery_capacity_kwh` | DECIMAL(6,2) | 是 | 电池容量 | 单位 kWh；大于 0 |
| `max_charge_power_kw` | DECIMAL(6,2) | 是 | 最大充电功率 | 单位 kW；大于 0 |
| `fast_charge_supported` | TINYINT(1) | 是 | 是否支持快充 | 0 否，1 是 |
| `status` | VARCHAR(20) | 是 | 车辆状态 | `ACTIVE`、`DISABLED` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_member_vehicle_plate_hash(plate_hash)`、`idx_member_vehicle_status(status)`。

### 4.9 `vehicle_binding` 车辆绑定

一行代表一次车辆归属绑定。`ACTIVE` 表示当前归属，`ENDED` 表示历史归属。同一车辆同一时间只能有一条有效绑定。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 绑定记录 ID | 主键，自增 |
| `vehicle_id` | BIGINT UNSIGNED | 是 | 车辆 ID | 外键 → `member_vehicle.id` |
| `user_id` | BIGINT UNSIGNED | 是 | 当前/历史绑定的会员 ID | 外键 → `member_user.id` |
| `bound_at` | DATETIME | 是 | 绑定开始时间 | 左闭区间起点 |
| `unbound_at` | DATETIME | 否 | 解绑时间 | 有效绑定必须为空；历史绑定必须非空 |
| `status` | VARCHAR(20) | 是 | 绑定状态 | `ACTIVE`、`ENDED` |
| `active_vehicle_id` | BIGINT UNSIGNED | 否 | 有效绑定车辆 ID | 生成列：`IF(status='ACTIVE', vehicle_id, NULL)`；用于保证每辆车最多一条当前有效绑定 |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |

约束：

- `uk_vehicle_binding_active(active_vehicle_id)`：唯一索引。MySQL 唯一索引允许多个 NULL，因此同一车辆只能有一条 `ACTIVE` 记录，历史 `ENDED` 记录不受限制。
- `CHECK (status IN ('ACTIVE','ENDED'))`。
- `CHECK ((status='ACTIVE' AND unbound_at IS NULL) OR (status='ENDED' AND unbound_at IS NOT NULL))`。
- `CHECK (unbound_at IS NULL OR unbound_at > bound_at)`。

上述规则限制“一辆车最多一个当前归属”，但不限制“一个会员只能绑定一辆车”，因此符合一个会员多车的要求。唯一索引通过可空生成列实现；跨行历史时间段不重叠不由 CHECK 约束表达，历史绑定在换绑事务中先结束旧记录，再创建新记录。

索引：`idx_vehicle_binding_vehicle_status(vehicle_id, status)`、`idx_vehicle_binding_user_status(user_id, status)`。

### 4.10 `member_account` 余额账户

一行代表一个会员的余额账户。余额变动必须通过事务同时写入 `account_transaction`，不允许只改余额不留流水。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 账户 ID | 主键，自增 |
| `user_id` | BIGINT UNSIGNED | 是 | 会员 ID | 唯一；外键 → `member_user.id` |
| `balance` | DECIMAL(12,2) | 是 | 可用余额 | 默认 0.00；大于等于 0 |
| `frozen_amount` | DECIMAL(12,2) | 是 | 冻结金额 | 默认 0.00；大于等于 0 |
| `version` | INT | 是 | 乐观锁版本 | 默认 0；每次余额变动加 1 |
| `status` | VARCHAR(20) | 是 | 账户状态 | `ACTIVE`、`FROZEN`、`CLOSED` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`uk_member_account_user(user_id)`、`idx_member_account_status(status)`。

### 4.11 `account_transaction` 余额流水

一行代表一笔余额变动。充值为正数，支付为负数，退款为正数，人工调整可正可负。本表不冗余 `user_id`，避免 `account_id → user_id` 的传递依赖。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 流水 ID | 主键，自增 |
| `account_id` | BIGINT UNSIGNED | 是 | 余额账户 ID | 外键 → `member_account.id` |
| `biz_type` | VARCHAR(20) | 是 | 业务类型 | `RECHARGE`、`PAYMENT`、`REFUND`、`ADJUST` |
| `idempotency_key` | VARCHAR(80) | 是 | 业务幂等键 | 全局唯一且区分大小写；同一笔业务重试必须复用同一键，重复提交返回已存在流水而不再次改余额；正式 DDL 使用二进制排序规则 |
| `amount` | DECIMAL(12,2) | 是 | 变动金额 | 不等于 0；正数入账，负数出账 |
| `balance_after` | DECIMAL(12,2) | 是 | 变动后余额 | 大于等于 0；用于对账 |
| `order_id` | BIGINT UNSIGNED | 否 | 关联充电订单 ID | 外部依赖 → B `charging_order.id` |
| `payment_id` | BIGINT UNSIGNED | 否 | 关联支付记录 ID | 外部依赖 → B `payment_record.id` |
| `remark` | VARCHAR(255) | 否 | 备注 | 人工调整或异常说明 |
| `created_at` | DATETIME | 是 | 发生时间 | 默认当前时间；应使用 `DATETIME(3)` 还是 `DATETIME` 与全组统一 |

索引：`uk_account_tx_idempotency(idempotency_key)`、`idx_account_tx_account_time(account_id, created_at)`、`idx_account_tx_order(order_id)`、`idx_account_tx_payment(payment_id)`。

业务组合：`RECHARGE` 必须关联充值支付记录且不关联充电订单；`PAYMENT` 必须关联订单，可带支付记录；`REFUND` 必须关联原订单及退款对应支付记录；`ADJUST` 不得关联订单或支付记录，且必须填写 `remark`。MySQL 的普通 `CHECK` 不能查询其他表，因此类型与外键组合由余额 Service/存储过程校验，并通过 CHECK 限制同一行的金额正负规则。执行扣款时在事务中锁定账户行（`SELECT ... FOR UPDATE`）或使用 `version` 条件更新，检查余额、写流水并更新账户；幂等键唯一约束负责处理重试。

### 4.12 `coupon_activity` 优惠活动

一行代表一个优惠活动/优惠券模板。活动定义券面额、门槛、适用场站、有效期、发放总量和核销规则。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 活动 ID | 主键，自增 |
| `activity_name` | VARCHAR(100) | 是 | 活动名称 | 展示名 |
| `face_value` | DECIMAL(10,2) | 是 | 券面额 | 大于 0 |
| `threshold_amount` | DECIMAL(10,2) | 是 | 使用门槛 | 默认 0.00；大于等于 0 |
| `applicable_station_id` | BIGINT UNSIGNED | 否 | 单场站适用 ID | 外部依赖 → A `station.id`；NULL 表示不限制场站。当前方案每个活动只支持一个场站；若确认需要多场站，改为 `coupon_activity_station` 关联表 |
| `target_member_level` | VARCHAR(20) | 否 | 定向会员等级 | 为空表示不限等级；否则取 `NORMAL`、`SILVER`、`GOLD`、`PLATINUM` 之一，并只发给该等级会员 |
| `target_fleet_id` | BIGINT UNSIGNED | 否 | 定向车队 ID | 外键 → `fleet.id`；为空表示不限车队 |
| `target_user_id` | BIGINT UNSIGNED | 否 | 定向会员 ID | 外键 → `member_user.id`；为空表示不限单个会员 |
| `target_rule` | VARCHAR(500) | 否 | 受众规则补充说明 | 仅展示说明；可执行筛选只依据结构化字段，禁止仅依赖自由文本 |
| `valid_from` | DATETIME | 是 | 有效期开始 | 左闭区间起点 |
| `valid_to` | DATETIME | 是 | 有效期结束 | 必须晚于 `valid_from` |
| `total_quota` | INT | 是 | 发放总量上限 | 大于 0；统计和领取时必须防止并发超发 |
| `issued_count` | INT | 是 | 已发放数量计数 | 默认 0；与发放记录在同一事务更新，要求 `0 <= issued_count <= total_quota`；可由后台对账重算 |
| `redeem_rule` | VARCHAR(500) | 否 | 核销规则说明 | 描述人群、时段、叠加等规则 |
| `status` | VARCHAR(20) | 是 | 活动状态 | `DRAFT`、`ACTIVE`、`PAUSED`、`ENDED` |
| `created_by` | BIGINT UNSIGNED | 是 | 创建人账号 ID | 外键 → `sys_account.id` |
| `created_at` | DATETIME | 是 | 创建时间 | 默认当前时间 |
| `updated_at` | DATETIME | 是 | 更新时间 | 自动更新 |

索引：`idx_coupon_activity_station(applicable_station_id)`、`idx_coupon_activity_status_valid(status, valid_from, valid_to)`。

发券并发规则：在同一事务中按主键锁定活动行，检查活动状态、有效期、定向条件及 `issued_count < total_quota`，创建 `coupon_issue` 后递增 `issued_count`；任一步失败整体回滚。`issued_count` 是用于原子限额控制的计数器，不作为独立事实来源，需可由 `coupon_issue` 重算校验。

定向条件规则：`target_member_level`、`target_fleet_id`、`target_user_id` 中非空项按 AND 关系同时满足；全部为空表示不限人群。若业务需要“满足任意条件”，应另行设计明确的受众规则结构，不从 `target_rule` 文本推断可执行条件。

### 4.13 `coupon_issue` 优惠券发放

一行代表一张发放给用户的优惠券实例。发放时快照券面额、门槛、有效期、适用场站和定向等级，避免活动后续修改影响已发放券。`applicable_station_id_snapshot` 是审计快照，不设外键，避免场站归档/删除破坏历史记录。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 优惠券实例 ID | 主键，自增 |
| `activity_id` | BIGINT UNSIGNED | 是 | 活动 ID | 外键 → `coupon_activity.id` |
| `user_id` | BIGINT UNSIGNED | 是 | 持有会员 ID | 外键 → `member_user.id` |
| `coupon_code` | VARCHAR(32) | 是 | 券码 | 唯一 |
| `face_value_snapshot` | DECIMAL(10,2) | 是 | 发放时券面额 | 大于 0 |
| `threshold_snapshot` | DECIMAL(10,2) | 是 | 发放时使用门槛 | 大于等于 0 |
| `valid_from` | DATETIME | 是 | 券有效期开始 | 发放时快照，必须不早于活动开始时间 |
| `valid_to` | DATETIME | 是 | 券有效期结束 | 发放时快照，必须晚于 `valid_from` 且不晚于活动结束时间 |
| `applicable_station_id_snapshot` | BIGINT UNSIGNED | 否 | 发放时适用场站 | 冗余快照；NULL 表示不限场站，避免活动修改改变已发优惠券的使用范围 |
| `target_member_level_snapshot` | VARCHAR(20) | 否 | 发放时目标等级 | 记录发放依据，便于审计；实际使用仍以券实例规则为准 |
| `status` | VARCHAR(20) | 是 | 券状态 | `UNUSED`、`USED`、`EXPIRED`、`REVOKED` |
| `issued_at` | DATETIME | 是 | 发放时间 | 业务发放时间 |
| `issued_by` | BIGINT UNSIGNED | 否 | 发放人账号 ID | 外键 → `sys_account.id`；系统发放可为空 |

索引：`uk_coupon_issue_code(coupon_code)`、`idx_coupon_issue_user_status_valid(user_id, status, valid_to)`、`idx_coupon_issue_activity(activity_id)`。

### 4.14 `coupon_redemption` 优惠券核销

一行代表一次优惠券核销。核销与优惠券实例一一对应，也与充电订单一一对应，防止重复核销。订单金额快照记录核销时优惠前金额，实际抵扣金额不能大于券面额、订单优惠前金额或订单当前可抵扣金额；退款后的券恢复/不恢复规则由 B 与 D 在退款流程中统一确认。

| 字段名 | 类型 | 必填 | 含义 | 约束/说明 |
| --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 是 | 核销记录 ID | 主键，自增 |
| `issue_id` | BIGINT UNSIGNED | 是 | 优惠券实例 ID | 唯一；外键 → `coupon_issue.id` |
| `order_id` | BIGINT UNSIGNED | 是 | 充电订单 ID | 唯一；外部依赖 → B `charging_order.id`；按任务书口径，一笔订单最多核销一张券 |
| `redeemed_amount` | DECIMAL(10,2) | 是 | 实际抵扣金额 | 大于 0；不超过券面额和订单应付金额 |
| `order_amount_snapshot` | DECIMAL(12,2) | 是 | 核销时订单优惠前金额 | 供门槛校验和审计使用；应与 B 确认订单费用口径 |
| `redeemed_at` | DATETIME | 是 | 核销时间 | 业务核销时间 |
| `redeemed_by` | BIGINT UNSIGNED | 是 | 核销操作账号 ID | 外键 → `sys_account.id` |

索引：`uk_coupon_redemption_issue(issue_id)`、`uk_coupon_redemption_order(order_id)`。

### 4.15 关系模式与函数依赖（第三范式检查）

下表列出各表的候选键及主要函数依赖；`K → A` 表示候选键 `K` 唯一决定非键属性 `A`。除 `coupon_activity.issued_count` 这一项为并发限量发券设置的受控冗余外，非键属性都依赖于键、依赖于整个键，且不依赖其他非键属性。

| 表 | 候选键 | 主要函数依赖/说明 |
| --- | --- | --- |
| `sys_account` | `id`、`username`、非空时的 `phone_hash` | 每个候选键决定账号认证、联系方式、状态和时间属性。 |
| `sys_role` | `id`、`role_code` | 候选键决定角色名称、说明和状态。 |
| `sys_permission` | `id`、`permission_code` | 候选键决定资源类型、父级、路由/API 信息和说明。 |
| `sys_user_role` | `(account_id, role_id)` | 联合键决定授权时间；两列单独均不能决定另一列。 |
| `sys_role_permission` | `(role_id, permission_id)` | 联合键决定授权时间；两列单独均不能决定另一列。 |
| `member_user` | `id`、`account_id` | 候选键决定等级、实名状态、当前车队和会员状态。 |
| `fleet` | `id`、`account_id` | 候选键决定车队名称、额度和状态。 |
| `member_vehicle` | `id`、`plate_hash` | 候选键决定车辆型号、容量、功率和状态。 |
| `vehicle_binding` | `id` | 主键决定车辆、会员、绑定区间和状态；非空 `active_vehicle_id` 另由唯一索引限制。 |
| `member_account` | `id`、`user_id` | 候选键决定余额、冻结金额、版本和账户状态。 |
| `account_transaction` | `id`、`idempotency_key` | 候选键决定账户、业务类型、金额、余额快照及关联业务。 |
| `coupon_activity` | `id` | 主键决定活动规则和发放上限；`issued_count` 为事务维护的计数器，可按发放明细重算。 |
| `coupon_issue` | `id`、`coupon_code` | 候选键决定持有人、活动、规则快照、有效期和状态。 |
| `coupon_redemption` | `id`、`issue_id`、`order_id` | 每个候选键决定核销金额、时间和操作人；唯一券键与唯一订单键落实一券一单。 |

`account_transaction` 不保存 `user_id`，因为 `account_id → member_account.user_id`，否则会产生跨表可更新不一致；`coupon_issue` 中的规则快照有意保存发券时的历史值，后续以实例快照为准，不跟随活动模板变更。

## 5. 局部 ER 草图

下图为 D 模块局部 ER 草图。`station`、`charging_order`、`payment_record` 是外部模块实体，仅用于表达跨模块外键方向，正式全局 E-R 图由 A 汇总。

```mermaid
erDiagram
    sys_account {
        bigint id PK
        varchar username UK
        varchar account_type
        varchar status
    }
    sys_role {
        bigint id PK
        varchar role_code UK
        varchar role_name
    }
    sys_permission {
        bigint id PK
        varchar permission_code UK
        varchar resource_type
        bigint parent_id FK
    }
    sys_user_role {
        bigint account_id PK,FK
        bigint role_id PK,FK
    }
    sys_role_permission {
        bigint role_id PK,FK
        bigint permission_id PK,FK
    }
    member_user {
        bigint id PK
        bigint account_id FK,UK
        bigint fleet_id FK
        decimal member_monthly_limit
        varchar member_level
        varchar real_name_status
    }
    fleet {
        bigint id PK
        bigint account_id FK,UK
        varchar fleet_name
        decimal credit_limit
    }
    member_vehicle {
        bigint id PK
        char plate_hash UK
        varchar plate_mask
        decimal battery_capacity_kwh
        decimal max_charge_power_kw
    }
    vehicle_binding {
        bigint id PK
        bigint vehicle_id FK
        bigint user_id FK
        bigint active_vehicle_id UK
        varchar status
        datetime bound_at
        datetime unbound_at
    }
    member_account {
        bigint id PK
        bigint user_id FK,UK
        decimal balance
        int version
    }
    account_transaction {
        bigint id PK
        bigint account_id FK
        varchar biz_type
        varchar idempotency_key UK
        decimal amount
        bigint order_id FK
        bigint payment_id FK
    }
    coupon_activity {
        bigint id PK
        varchar activity_name
        decimal face_value
        bigint applicable_station_id FK
        bigint target_fleet_id FK
        bigint target_user_id FK
        varchar target_member_level
        int issued_count
        bigint created_by FK
    }
    coupon_issue {
        bigint id PK
        bigint activity_id FK
        bigint user_id FK
        varchar coupon_code UK
        bigint applicable_station_id_snapshot
        varchar target_member_level_snapshot
        varchar status
    }
    coupon_redemption {
        bigint id PK
        bigint issue_id FK,UK
        bigint order_id FK,UK
        decimal redeemed_amount
        decimal order_amount_snapshot
    }
    station {
        bigint id PK
    }
    charging_order {
        bigint id PK
    }
    payment_record {
        bigint id PK
    }

    sys_account ||--o| member_user : account_id
    sys_account ||--o| fleet : account_id
    fleet o|--o{ member_user : current_fleet_id
    sys_permission o|--o{ sys_permission : parent_id
    member_user ||--o{ vehicle_binding : user_id
    member_vehicle ||--o{ vehicle_binding : vehicle_id
    member_user ||--o| member_account : user_id
    member_account ||--o{ account_transaction : account_id
    coupon_activity ||--o{ coupon_issue : activity_id
    member_user ||--o{ coupon_issue : user_id
    coupon_issue ||--o| coupon_redemption : issue_id
    sys_account ||--o{ sys_user_role : account_id
    sys_role ||--o{ sys_user_role : role_id
    sys_role ||--o{ sys_role_permission : role_id
    sys_permission ||--o{ sys_role_permission : permission_id
    sys_account ||--o{ coupon_activity : created_by
    sys_account o|--o{ coupon_issue : issued_by
    sys_account ||--o{ coupon_redemption : redeemed_by
    station o|--o{ coupon_activity : applicable_station_id
    fleet o|--o{ coupon_activity : target_fleet_id
    member_user o|--o{ coupon_activity : target_user_id
    charging_order ||--o| coupon_redemption : order_id
    charging_order o|--o{ account_transaction : order_id
    payment_record o|--o{ account_transaction : payment_id
```

## 6. 跨模块依赖

### 6.1 D 引用外部模块

| D 表.字段 | 外部表 | 所属模块 | 整合说明 |
| --- | --- | --- | --- |
| `coupon_activity.applicable_station_id` | `station.id` | A | A 确认场站表名和主键后再生成外键；NULL 表示全部场站。 |
| `coupon_redemption.order_id` | `charging_order.id` | B | B 确认订单表名和主键后再生成外键；唯一约束保证一单一券。 |
| `account_transaction.order_id` | `charging_order.id` | B | 支付、退款流水关联订单；允许为空以支持充值和人工调整。 |
| `account_transaction.payment_id` | `payment_record.id` | B | B 确认支付记录表名和主键后再生成外键。 |

### 6.2 外部模块引用 D

| 外部模块 | 预期引用 | 用途 |
| --- | --- | --- |
| B 订单与计费 | `charging_order.user_id → member_user.id` | 校验下单用户、余额和车辆归属。 |
| B 订单与计费 | `charging_order.vehicle_id → member_vehicle.id` | 校验车辆与用户绑定关系。 |
| B 订单与计费 | 支付/退款流程调用 D 的余额与优惠券服务 | 扣款、用券、退款必须与订单事务一致。 |
| E 结算与对账 | 通过订单关联会员和车队 | 车队月结、对账差异追溯。 |
| A/C 后台页面 | 使用 `sys_account`、`sys_role`、`sys_permission` | 登录、菜单和接口权限。 |

### 6.3 电子发票业务边界

任务书包含用户申请电子发票的业务。发票申请依附于已支付订单，建议由 B/E 在订单或结算侧确认责任模块并设计发票申请/开票记录；D 只提供申请人的 `member_user.id` 和登录身份，不在本模块重复保存订单、抬头或开票状态。整合前需确认发票是按订单申请还是按月结账单申请，并确定重开、红冲和退款后的状态流转。

## 7. 关键业务规则与实现建议

| 规则 | 设计落点 | 实现建议 |
| --- | --- | --- |
| 手机号、车牌加密存储、脱敏展示 | `phone_cipher/phone_mask`、`plate_cipher/plate_mask` | 应用层加密后写入；查询视图默认返回脱敏值；导出另查权限。 |
| 一个用户可绑定多辆车 | `vehicle_binding.user_id` 非唯一 | 一个用户可有多条绑定记录。 |
| 一辆车同一时间只能归属一个用户 | `vehicle_binding.active_vehicle_id` 唯一 | 生成列 + 唯一索引；换绑时在同一事务内结束旧绑定并创建新绑定。 |
| 优惠券发放与核销分离 | `coupon_issue`、`coupon_redemption` | 发放写实例，核销写核销记录；核销时校验券状态、有效期、门槛和适用场站。 |
| 不允许重复核销 | `coupon_redemption.issue_id` 唯一、`order_id` 唯一 | 数据库唯一约束兜底；服务层核销前锁定券实例并检查状态。 |
| 余额变动必须留痕 | `member_account` + `account_transaction` | 同一事务更新余额并插入流水；使用 `version` 乐观锁或行锁防止并发覆盖。 |
| 登录失败限制与会话超时 | `sys_account.failed_login_count`、`locked_until` | Spring Security 认证失败更新计数；30 分钟 session 超时由 servlet 配置控制。 |
| RBAC | `sys_user_role`、`sys_role_permission` | 后端按权限编码校验接口；前端按角色和权限渲染菜单。 |
| 车队数据隔离 | `member_user.fleet_id`、`fleet` | 车队账号只能查询本车队成员、车辆和订单汇总。 |

## 8. 后续数据库对象候选

正式对象脚本将在 `database/objects/membership.sql` 中实现。候选如下：

### 8.1 视图候选（至少 3 个）

| 视图名 | 用途 |
| --- | --- |
| `v_member_account_summary` | 展示会员、脱敏手机号、会员等级、余额和账户状态。 |
| `v_vehicle_current_owner` | 展示车辆当前归属会员、绑定时间和车辆脱敏车牌。 |
| `v_user_coupon_wallet` | 展示用户可用券、已用券、过期券及活动信息。 |
| `v_coupon_activity_redemption_rate` | 按活动统计发放量、核销量和核销率。 |
| `v_account_transaction_detail` | 展示余额流水、账户归属会员和关联订单号。 |

### 8.2 存储过程候选（至少 1 个）

| 过程名 | 用途 |
| --- | --- |
| `sp_redeem_coupon` | 校验券状态、有效期、门槛和适用场站后写入核销记录，并返回抵扣金额。 |
| `sp_adjust_member_balance` | 在事务中调整余额并写入流水，保证余额与流水一致。 |

### 8.3 触发器候选（至少 1 个）

| 触发器名 | 用途 |
| --- | --- |
| `trg_coupon_redemption_mark_issue_used` | `coupon_redemption` 插入成功后将对应 `coupon_issue.status` 更新为 `USED`；核销过程由存储过程先锁定并校验券实例，再在同一事务插入核销记录，失败则整体回滚。 |

余额表不采用“触发器自动拦截所有余额更新”的模糊方案；余额只允许通过 D 的余额 Service/存储过程修改，并用数据库事务、行锁/版本号和唯一幂等键保证余额与流水一致。

## 9. 正式 DDL 前置条件

写 `database/schema/membership.sql` 前，需要完成以下整合：

1. A 确认 `station` 表名、主键类型和场站状态枚举。
2. B 确认 `charging_order`、`payment_record` 表名、主键类型，以及订单引用 `member_user.id`、`member_vehicle.id` 的方式。
3. 全组确认 ID 生成策略：自增、雪花或业务编号；本文暂按 `BIGINT UNSIGNED` 自增设计。
4. 全组确认敏感字段加密算法、密钥管理方式和脱敏规则。
5. A 确认 `database/init.sql` 的建表顺序：先 D 的账号/角色/权限和会员基础表，再 A/B 业务表，最后包含跨模块外键的 D 表。
6. 各模块提供共用示例 ID，保证种子数据可联调。
