-- 在已有统一库升级：移除重复审计触发器，安装工单状态保护。
DROP TRIGGER IF EXISTS trg_work_order_status_event;
DROP TRIGGER IF EXISTS trg_work_order_transition_guard;
DELIMITER $$
-- 数据库兜底：禁止跳步；事件由应用写入，保留真实操作人和说明。
CREATE TRIGGER trg_work_order_transition_guard
BEFORE UPDATE ON maintenance_work_order
FOR EACH ROW
BEGIN
  IF NEW.status <> OLD.status AND NOT (
       (OLD.status = 'ASSIGNED' AND NEW.status = 'ACCEPTED')
    OR (OLD.status = 'ACCEPTED' AND NEW.status = 'ARRIVED')
    OR (OLD.status = 'ARRIVED' AND NEW.status = 'REPAIRED')
    OR (OLD.status = 'REPAIRED' AND NEW.status = 'VERIFIED')
    OR (OLD.status = 'VERIFIED' AND NEW.status = 'CLOSED')
    OR (OLD.status IN ('ASSIGNED','ACCEPTED','ARRIVED','REPAIRED','VERIFIED') AND NEW.status = 'CANCELLED')
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '工单状态不能跳步或修改终态';
  END IF;
END$$
DELIMITER ;
