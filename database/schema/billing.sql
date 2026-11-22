-- =====================================================================
-- B 充电订单与计费模块（billing）建表脚本
-- 依据：docs/billing/数据库设计.md V1.1
--       docs/shared/总体数据库设计.md V1.1
-- 日期：2026-11-17
--
-- 执行方式：先执行 database/init.sql 创建并选中 ev_charging，
--           再 SOURCE database/schema/billing.sql；
--           或在独立测试库中 USE 目标库后直接执行本脚本。
-- 约定：InnoDB、utf8mb4、小写下划线命名；普通表主键 id BIGINT UNSIGNED 自增；
--       时间点 DATETIME(3) 存 UTC；金额 DECIMAL 单位元；枚举存英文大写代码。
-- 跨模块外键（A 的 operator/station/charging_gun，D 的 member_user/member_vehicle/fleet）
-- 见文件末尾说明，待 A/D 表合入后由统一初始化脚本启用。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. charging_time_period 峰谷平时段定义
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS charging_time_period (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '分时段定义ID',
  station_id BIGINT UNSIGNED NOT NULL,
  time_type  VARCHAR(8)      NOT NULL COMMENT '时段代码：PEAK/ VALLEY/ FLAT',
  start_time TIME            NOT NULL COMMENT '每日开始时刻（Asia/Shanghai）',
  end_time   TIME            NOT NULL COMMENT '每日结束时刻（Asia/Shanghai）；跨午夜由业务拆分',
  updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                             ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_charging_time_period_type (station_id,time_type),
  CONSTRAINT fk_period_station FOREIGN KEY (station_id) REFERENCES station(id) ON DELETE CASCADE,
  CONSTRAINT chk_charging_time_period_type
    CHECK (time_type IN ('PEAK', 'VALLEY', 'FLAT')),
  CONSTRAINT chk_charging_time_period_range
    CHECK (start_time < end_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '峰谷平时段定义';

-- ---------------------------------------------------------------------
-- 2. charging_rule 计费规则（按生效区间追加版本，不覆盖历史）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS charging_rule (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '规则ID',
  station_id          BIGINT UNSIGNED NOT NULL COMMENT '场站ID（A station.id）',
  time_type           VARCHAR(8)      NOT NULL COMMENT '时段代码：PEAK/ VALLEY/ FLAT',
  version_no          INT UNSIGNED    NOT NULL COMMENT '规则版本号，同场站同时段递增',
  electricity_price   DECIMAL(10, 4)  NOT NULL COMMENT '电价（元/kWh）',
  service_fee_price   DECIMAL(10, 4)  NOT NULL COMMENT '服务费单价，单位由 service_fee_mode 解释',
  service_fee_mode    VARCHAR(16)     NOT NULL COMMENT '服务费计费方式：BY_ENERGY/BY_DURATION',
  free_minutes        INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '免费服务时长（分钟）',
  minimum_amount      DECIMAL(10, 2)  NOT NULL DEFAULT 0.00 COMMENT '起步金额（元）',
  effective_from      DATETIME(3)     NOT NULL COMMENT '生效时间（UTC）',
  effective_to        DATETIME(3)     NULL     COMMENT '失效时间（UTC）；空表示长期有效',
  created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_charging_rule_station_type_from (station_id, time_type, effective_from),
  UNIQUE KEY uk_charging_rule_station_type_version (station_id, time_type, version_no),
  KEY idx_charging_rule_lookup (station_id, time_type, effective_from, effective_to),
  CONSTRAINT fk_charging_rule_period FOREIGN KEY (station_id,time_type)
    REFERENCES charging_time_period (station_id,time_type),
  CONSTRAINT chk_charging_rule_time_type
    CHECK (time_type IN ('PEAK', 'VALLEY', 'FLAT')),
  CONSTRAINT chk_charging_rule_mode
    CHECK (service_fee_mode IN ('BY_ENERGY', 'BY_DURATION')),
  CONSTRAINT chk_charging_rule_prices
    CHECK (electricity_price >= 0 AND service_fee_price >= 0),
  CONSTRAINT chk_charging_rule_minimum
    CHECK (minimum_amount >= 0),
  CONSTRAINT chk_charging_rule_effective
    CHECK (effective_to IS NULL OR effective_to > effective_from)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '场站分时计费规则';

-- ---------------------------------------------------------------------
-- 3. charging_order 充电订单
--    active_gun_id 是并发占枪唯一键（非业务字段）：
--    仅 status='CHARGING' 时取 gun_id，其余为 NULL。
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS charging_order (
  id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '订单ID',
  order_no              VARCHAR(32)     NOT NULL COMMENT '订单业务编号',
  user_id               BIGINT UNSIGNED NOT NULL COMMENT '会员ID（D member_user.id）',
  vehicle_id            BIGINT UNSIGNED NOT NULL COMMENT '车辆ID（D member_vehicle.id）',
  gun_id                BIGINT UNSIGNED NOT NULL COMMENT '充电枪ID（A charging_gun.id）',
  station_id_snapshot   BIGINT UNSIGNED NOT NULL COMMENT '下单时场站归属快照（A station.id）',
  operator_id_snapshot  BIGINT UNSIGNED NOT NULL COMMENT '下单时运营商归属快照（A operator.id）',
  fleet_id_snapshot     BIGINT UNSIGNED NULL     COMMENT '下单时车队归属快照（D fleet.id）；个人为空',
  quota_period_start    DATE            NOT NULL COMMENT '额度归属月首日（北京时间自然月）',
  quota_reserved_amount DECIMAL(12, 2)  NULL     COMMENT '额度预占上限（元）；无额度限制时为空',
  start_time            DATETIME(3)     NOT NULL COMMENT '充电开始时间（UTC）',
  end_time              DATETIME(3)     NULL     COMMENT '充电结束时间（UTC）；进行中为空',
  last_meter_at         DATETIME(3) NULL COMMENT '最近可信电量的采集时间（UTC）',
  energy_kwh            DECIMAL(10, 3)  NOT NULL DEFAULT 0.000 COMMENT '订单总电量（kWh）',
  start_soc             DECIMAL(5, 2)   NULL     COMMENT '起始SOC（%）',
  end_soc               DECIMAL(5, 2)   NULL     COMMENT '结束SOC（%）',
  status                VARCHAR(20)     NOT NULL COMMENT '订单状态：CHARGING/PENDING_PAYMENT/PAID/CANCELLED/REVIEWING',
  total_amount          DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '优惠前订单费用（元）',
  discount_amount       DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '已确认优惠金额（元）',
  payable_amount        DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '优惠后应付金额（元）',
  active_gun_id         BIGINT UNSIGNED GENERATED ALWAYS AS
                        (CASE WHEN status = 'CHARGING' THEN gun_id ELSE NULL END) STORED
                        COMMENT '并发占枪唯一键，非业务字段',
  created_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_charging_order_no (order_no),
  UNIQUE KEY uk_charging_order_active_gun (active_gun_id),
  KEY idx_charging_order_user_start (user_id, start_time),
  KEY idx_charging_order_vehicle_start (vehicle_id, start_time),
  KEY idx_charging_order_gun_start (gun_id, start_time),
  KEY idx_charging_order_station_start (station_id_snapshot, start_time),
  KEY idx_charging_order_operator_start (operator_id_snapshot, start_time),
  KEY idx_charging_order_status_start (status, start_time),
  KEY idx_charging_order_fleet (fleet_id_snapshot),
  CONSTRAINT chk_charging_order_time
    CHECK (end_time IS NULL OR end_time >= start_time),
  CONSTRAINT chk_charging_order_energy
    CHECK (energy_kwh >= 0),
  CONSTRAINT chk_charging_order_soc
    CHECK ((start_soc IS NULL OR start_soc BETWEEN 0 AND 100)
       AND (end_soc IS NULL OR end_soc BETWEEN 0 AND 100)),
  CONSTRAINT chk_charging_order_status
    CHECK (status IN ('CHARGING', 'PENDING_PAYMENT', 'PAID', 'CANCELLED', 'REVIEWING')),
  CONSTRAINT chk_charging_order_amounts
    CHECK (total_amount >= 0 AND discount_amount >= 0 AND payable_amount >= 0),
  CONSTRAINT chk_charging_order_payable
    CHECK (payable_amount = total_amount - discount_amount),
  CONSTRAINT chk_charging_order_discount
    CHECK (discount_amount <= total_amount),
  CONSTRAINT chk_charging_order_quota
    CHECK (quota_reserved_amount IS NULL OR quota_reserved_amount > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电订单';

-- ---------------------------------------------------------------------
-- 4. order_billing_detail 订单连续计费明细
--    每个连续计费片段一行，保存当时规则、费率和金额快照。
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS order_billing_detail (
  id                          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '计费明细ID',
  order_id                    BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
  segment_no                  SMALLINT UNSIGNED NOT NULL COMMENT '订单内片段顺序',
  time_type                   VARCHAR(8)      NOT NULL COMMENT '时段代码：PEAK/ VALLEY/ FLAT',
  segment_start_at            DATETIME(3)     NOT NULL COMMENT '片段开始时间（UTC）',
  segment_end_at              DATETIME(3)     NOT NULL COMMENT '片段结束时间（UTC）',
  rule_id                     BIGINT UNSIGNED NOT NULL COMMENT '实际采用规则ID',
  energy_kwh                  DECIMAL(10, 3)  NOT NULL COMMENT '本片段电量（kWh）',
  electricity_price_snapshot  DECIMAL(10, 4)  NOT NULL COMMENT '实际电价快照（元/kWh）',
  service_fee_mode_snapshot   VARCHAR(16)     NOT NULL COMMENT '服务费计费方式快照：BY_ENERGY/BY_DURATION',
  service_fee_price_snapshot  DECIMAL(10, 4)  NOT NULL COMMENT '实际服务费单价快照',
  electricity_amount          DECIMAL(12, 2)  NOT NULL COMMENT '本片段电费（元）',
  service_fee_amount          DECIMAL(12, 2)  NOT NULL COMMENT '本片段服务费（元）',
  total_amount                DECIMAL(12, 2)  NOT NULL COMMENT '本片段费用合计（元）',
  created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_billing_detail_order_segment (order_id, segment_no),
  KEY idx_order_billing_detail_order_time (order_id, segment_start_at),
  KEY idx_order_billing_detail_rule (rule_id),
  CONSTRAINT fk_order_billing_detail_order FOREIGN KEY (order_id)
    REFERENCES charging_order (id),
  CONSTRAINT fk_order_billing_detail_rule FOREIGN KEY (rule_id)
    REFERENCES charging_rule (id),
  CONSTRAINT chk_order_billing_detail_segment
    CHECK (segment_no >= 1),
  CONSTRAINT chk_order_billing_detail_time_type
    CHECK (time_type IN ('PEAK', 'VALLEY', 'FLAT')),
  CONSTRAINT chk_order_billing_detail_range
    CHECK (segment_end_at > segment_start_at),
  CONSTRAINT chk_order_billing_detail_energy
    CHECK (energy_kwh >= 0),
  CONSTRAINT chk_order_billing_detail_prices
    CHECK (electricity_price_snapshot >= 0 AND service_fee_price_snapshot >= 0),
  CONSTRAINT chk_order_billing_detail_mode
    CHECK (service_fee_mode_snapshot IN ('BY_ENERGY', 'BY_DURATION')),
  CONSTRAINT chk_order_billing_detail_amounts
    CHECK (electricity_amount >= 0 AND service_fee_amount >= 0 AND total_amount >= 0),
  CONSTRAINT chk_order_billing_detail_total
    CHECK (total_amount = electricity_amount + service_fee_amount)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '订单连续计费明细';

-- ---------------------------------------------------------------------
-- 5. payment_record 支付记录（只记录成功支付）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payment_record (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '支付记录ID',
  payment_no      VARCHAR(32)     NOT NULL COMMENT '支付业务编号',
  order_id        BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
  payment_channel VARCHAR(24)     NOT NULL COMMENT '支付渠道：BALANCE/WECHAT/ALIPAY/BANK_TRANSFER/CASH',
  transaction_no  VARCHAR(64)     NOT NULL COMMENT '第三方/渠道交易号',
  amount          DECIMAL(12, 2)  NOT NULL COMMENT '本次成功收款金额（元）',
  paid_at         DATETIME(3)     NOT NULL COMMENT '支付成功时间（UTC）',
  created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入库时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_record_no (payment_no),
  UNIQUE KEY uk_payment_record_transaction (transaction_no),
  KEY idx_payment_record_order_paid (order_id, paid_at),
  CONSTRAINT fk_payment_record_order FOREIGN KEY (order_id)
    REFERENCES charging_order (id),
  CONSTRAINT chk_payment_record_channel
    CHECK (payment_channel IN ('BALANCE', 'WECHAT', 'ALIPAY', 'BANK_TRANSFER', 'CASH')),
  CONSTRAINT chk_payment_record_amount
    CHECK (amount > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '订单支付记录';

-- ---------------------------------------------------------------------
-- 6. payment_refund 退款记录（一笔原支付可多次部分退款）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payment_refund (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '退款记录ID',
  refund_no        VARCHAR(32)     NOT NULL COMMENT '退款业务编号',
  idempotency_key  VARCHAR(80)     CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL
                    COMMENT '退款幂等键，大小写敏感',
  order_id         BIGINT UNSIGNED NOT NULL COMMENT '原订单ID',
  payment_id       BIGINT UNSIGNED NOT NULL COMMENT '原支付ID',
  transaction_no   VARCHAR(64)     NULL     COMMENT '渠道退款交易号',
  amount           DECIMAL(12, 2)  NOT NULL COMMENT '申请退款金额（元）',
  status           VARCHAR(16)     NOT NULL COMMENT '退款状态：PENDING/SUCCEEDED/FAILED/CANCELLED',
  requested_at     DATETIME(3)     NOT NULL COMMENT '申请时间（UTC）',
  completed_at     DATETIME(3)     NULL     COMMENT '退款完成时间（UTC）；仅成功时必填',
  reason           VARCHAR(255)    NULL     COMMENT '退款原因',
  created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                    ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_refund_no (refund_no),
  UNIQUE KEY uk_payment_refund_idempotency (idempotency_key),
  UNIQUE KEY uk_payment_refund_transaction (transaction_no),
  KEY idx_payment_refund_payment_status (payment_id, status, completed_at),
  KEY idx_payment_refund_order (order_id),
  CONSTRAINT fk_payment_refund_order FOREIGN KEY (order_id)
    REFERENCES charging_order (id),
  CONSTRAINT fk_payment_refund_payment FOREIGN KEY (payment_id)
    REFERENCES payment_record (id),
  CONSTRAINT chk_payment_refund_amount
    CHECK (amount > 0),
  CONSTRAINT chk_payment_refund_status
    CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
  CONSTRAINT chk_payment_refund_completed
    CHECK (completed_at IS NULL OR completed_at >= requested_at),
  CONSTRAINT chk_payment_refund_succeeded
    CHECK (status <> 'SUCCEEDED' OR completed_at IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '订单退款记录';

-- =====================================================================
-- 跨模块外键（默认注释）
--
-- 依赖 A：operator、station、charging_gun
-- 依赖 D：member_user、member_vehicle、fleet
-- 待 A/D 的 schema 就位后，由 database/init.sql 统一执行以下约束；
-- 在此之前 B 的建表脚本可独立运行。
-- =====================================================================
--
-- ALTER TABLE charging_rule
--   ADD CONSTRAINT fk_charging_rule_station
--   FOREIGN KEY (station_id) REFERENCES station (id);
--
-- ALTER TABLE charging_order
--   ADD CONSTRAINT fk_charging_order_user
--     FOREIGN KEY (user_id) REFERENCES member_user (id),
--   ADD CONSTRAINT fk_charging_order_vehicle
--     FOREIGN KEY (vehicle_id) REFERENCES member_vehicle (id),
--   ADD CONSTRAINT fk_charging_order_gun
--     FOREIGN KEY (gun_id) REFERENCES charging_gun (id),
--   ADD CONSTRAINT fk_charging_order_station
--     FOREIGN KEY (station_id_snapshot) REFERENCES station (id),
--   ADD CONSTRAINT fk_charging_order_operator
--     FOREIGN KEY (operator_id_snapshot) REFERENCES operator (id),
--   ADD CONSTRAINT fk_charging_order_fleet
--     FOREIGN KEY (fleet_id_snapshot) REFERENCES fleet (id);
-- =====================================================================
