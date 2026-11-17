-- 在 MySQL 客户端从仓库根目录执行 SOURCE database/init.sql。
-- 此脚本由 A 汇总。业务表和种子数据随各模块合入。
CREATE DATABASE IF NOT EXISTS ev_charging CHARACTER SET utf8mb4;
USE ev_charging;
SELECT DATABASE() AS active_database;
