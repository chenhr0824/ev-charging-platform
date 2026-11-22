-- 已有库升级：安装会员实名审核历史表。
-- 先执行 database/migrations/20261121_membership_enrollment.sql。
-- 本脚本可重复执行。
CREATE TABLE IF NOT EXISTS member_identity_review (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    member_id               BIGINT UNSIGNED NOT NULL,
    reviewer_account_id     BIGINT UNSIGNED NOT NULL,
    decision                VARCHAR(20)     NOT NULL,
    verification_ref_cipher VARBINARY(512)  NOT NULL,
    reviewed_at             DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_member_identity_review_member (member_id, reviewed_at),
    KEY idx_member_identity_review_reviewer (reviewer_account_id, reviewed_at),
    CONSTRAINT fk_member_identity_review_member FOREIGN KEY (member_id) REFERENCES member_user (id),
    CONSTRAINT fk_member_identity_review_reviewer FOREIGN KEY (reviewer_account_id) REFERENCES sys_account (id),
    CONSTRAINT chk_member_identity_review_decision CHECK (decision IN ('APPROVED', 'REJECTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '会员实名审核历史';
