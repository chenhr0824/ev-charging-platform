-- 全组结构初始化入口。
-- 在 MySQL 命令行客户端中，从仓库根目录执行 SOURCE database/init.sql。
-- SOURCE 是客户端命令，DBeaver 中请通过本地 MySQL 客户端执行脚本，
-- 或按下列顺序分别执行模块文件，再执行本文件中的 ALTER TABLE。
-- 用于首次初始化空库；已有表时应通过单独迁移更新，避免重复执行。
-- 本文件只安装结构，现有测试数据在 database/seed/ 中单独导入。
-- 各模块的业务查询和高级对象按需执行，E 的快照保护触发器随建表安装。
SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';

CREATE DATABASE IF NOT EXISTS ev_charging CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE ev_charging;

-- 先创建 A、D 基础实体，再创建 B 订单、C 监控，最后创建依赖订单的 E 结算。
SOURCE database/schema/assets.sql;
SOURCE database/schema/membership.sql;
SOURCE database/schema/billing.sql;
SOURCE database/schema/monitoring.sql;
SOURCE database/schema/settlement.sql;
SOURCE database/migrations/20261121_service_request.sql;
SOURCE database/migrations/20261122_direct_fault_reports.sql;
SOURCE database/schema/settlement_audit.sql;

-- 所有表就绪后补齐跨模块外键。保留外键检查，验证引用类型和目标键。
ALTER TABLE pile_status_history
    ADD CONSTRAINT fk_pile_history_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
ALTER TABLE gun_status_history
    ADD CONSTRAINT fk_gun_history_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
ALTER TABLE pile_acceptance
    ADD CONSTRAINT fk_pile_acceptance_inspector FOREIGN KEY (inspector_account_id) REFERENCES sys_account (id);
ALTER TABLE asset_change_request
    ADD CONSTRAINT fk_asset_change_applicant FOREIGN KEY (applicant_account_id) REFERENCES sys_account (id),
    ADD CONSTRAINT fk_asset_change_reviewer FOREIGN KEY (reviewer_account_id) REFERENCES sys_account (id);

-- billing 跨模块引用。
ALTER TABLE charging_rule
  ADD CONSTRAINT fk_charging_rule_station
  FOREIGN KEY (station_id) REFERENCES station (id);
ALTER TABLE charging_order
  ADD CONSTRAINT fk_charging_order_user
    FOREIGN KEY (user_id) REFERENCES member_user (id),
  ADD CONSTRAINT fk_charging_order_vehicle
    FOREIGN KEY (vehicle_id) REFERENCES member_vehicle (id),
  ADD CONSTRAINT fk_charging_order_gun
    FOREIGN KEY (gun_id) REFERENCES charging_gun (id),
  ADD CONSTRAINT fk_charging_order_station
    FOREIGN KEY (station_id_snapshot) REFERENCES station (id),
  ADD CONSTRAINT fk_charging_order_operator
    FOREIGN KEY (operator_id_snapshot) REFERENCES operator (id),
  ADD CONSTRAINT fk_charging_order_fleet
    FOREIGN KEY (fleet_id_snapshot) REFERENCES fleet (id);
-- monitoring 跨模块引用。
ALTER TABLE device_alarm
  ADD CONSTRAINT fk_alarm_station FOREIGN KEY (station_id_snapshot) REFERENCES station (id),
  ADD CONSTRAINT fk_alarm_pile    FOREIGN KEY (pile_id)             REFERENCES charging_pile (id),
  ADD CONSTRAINT fk_alarm_gun     FOREIGN KEY (gun_id)              REFERENCES charging_gun (id);
ALTER TABLE alarm_event
  ADD CONSTRAINT fk_alarm_event_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
ALTER TABLE maintenance_work_order
  ADD CONSTRAINT fk_work_order_assignee FOREIGN KEY (assignee_account_id) REFERENCES sys_account (id);
ALTER TABLE work_order_event
  ADD CONSTRAINT fk_work_order_event_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
-- membership 跨模块引用。
ALTER TABLE account_transaction
  ADD CONSTRAINT fk_account_tx_order FOREIGN KEY (order_id) REFERENCES charging_order (id),
  ADD CONSTRAINT fk_account_tx_payment FOREIGN KEY (payment_id) REFERENCES payment_record (id),
  ADD CONSTRAINT fk_account_tx_refund FOREIGN KEY (payment_refund_id) REFERENCES payment_refund (id);
ALTER TABLE coupon_activity
  ADD CONSTRAINT fk_coupon_activity_station FOREIGN KEY (applicable_station_id) REFERENCES station (id);
ALTER TABLE coupon_redemption
  ADD CONSTRAINT fk_coupon_redemption_order FOREIGN KEY (order_id) REFERENCES charging_order (id);
-- C 的 monitor_reading 是分区表，其设备关联按模块设计由写入业务校验。
SELECT DATABASE() AS active_database, @@session.time_zone AS session_time_zone;
SELECT TABLE_NAME FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME;

-- A backend event idempotency support.
SOURCE database/migrations/20261119_assets_event_receipt.sql;
SOURCE database/migrations/20261120_assets_support.sql;
SOURCE database/migrations/20261120_assets_untimed_receipts.sql;

SOURCE database/migrations/20261121_station_periods.sql;
SOURCE database/migrations/20261121_membership_enrollment.sql;
SOURCE database/migrations/20261122_identity_review_audit.sql;
