-- A模块：场站与充电设施
-- 执行前需要先选择目标数据库
-- 按小组约定，时间点保存为UTC
SET time_zone = '+00:00';

-- 1. 运营商表
CREATE TABLE `operator` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '运营商内部标识',

    `operator_code` VARCHAR(32) NOT NULL
        COMMENT '运营商业务编号，应用层统一大写',

    `operator_name` VARCHAR(100) NOT NULL
        COMMENT '运营商名称',

    `contact_name` VARCHAR(50) NULL
        COMMENT '联系人姓名',

    `contact_phone_cipher` VARBINARY(256) NULL
        COMMENT '联系电话密文，由应用层加密',

    `contact_phone_mask` VARCHAR(32) NULL
        COMMENT '联系电话脱敏展示值',

    `address` VARCHAR(255) NULL
        COMMENT '联系地址',

    `enabled` TINYINT NOT NULL DEFAULT 0
        COMMENT '管理状态：0停用，1启用',

    `remark` VARCHAR(500) NULL
        COMMENT '补充说明',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '创建时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_operator_code`
        UNIQUE (`operator_code`),

    CONSTRAINT `chk_operator_code_not_blank`
        CHECK (CHAR_LENGTH(TRIM(`operator_code`)) > 0),

    CONSTRAINT `chk_operator_name_not_blank`
        CHECK (CHAR_LENGTH(TRIM(`operator_name`)) > 0),

    CONSTRAINT `chk_operator_enabled`
        CHECK (`enabled` IN (0, 1)),

    CONSTRAINT `chk_operator_phone_pair`
        CHECK (
            (`contact_phone_cipher` IS NULL
             AND `contact_phone_mask` IS NULL)
            OR
            (`contact_phone_cipher` IS NOT NULL
             AND `contact_phone_mask` IS NOT NULL)
        )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = '运营商档案';
