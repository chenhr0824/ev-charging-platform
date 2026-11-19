DROP TABLE IF EXISTS sys_role_permission;
DROP TABLE IF EXISTS sys_user_role;
DROP TABLE IF EXISTS sys_permission;
DROP TABLE IF EXISTS sys_role;
DROP TABLE IF EXISTS member_user;
DROP TABLE IF EXISTS fleet;
DROP TABLE IF EXISTS sys_account;

CREATE TABLE sys_account (
    id BIGINT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    account_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    failed_login_count INT NOT NULL DEFAULT 0,
    locked_until TIMESTAMP NULL,
    last_login_at TIMESTAMP NULL
);
CREATE TABLE sys_role (id BIGINT PRIMARY KEY, role_code VARCHAR(32), status VARCHAR(20));
CREATE TABLE sys_permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(64), resource_type VARCHAR(20));
CREATE TABLE sys_user_role (account_id BIGINT NOT NULL, role_id BIGINT NOT NULL);
CREATE TABLE sys_role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL);
CREATE TABLE member_user (id BIGINT PRIMARY KEY, account_id BIGINT NOT NULL, fleet_id BIGINT NULL);
CREATE TABLE fleet (id BIGINT PRIMARY KEY, account_id BIGINT NOT NULL);

INSERT INTO sys_account (id, username, password_hash, account_type, status) VALUES
    (1, 'demo_owner_01', 'temporary', 'OWNER', 'ACTIVE'),
    (21, 'demo_fleet_01', 'temporary', 'FLEET', 'ACTIVE'),
    (42, 'demo_staff_02', 'temporary', 'STAFF', 'ACTIVE'),
    (90, 'disabled', 'temporary', 'STAFF', 'DISABLED'),
    (91, 'locked', 'temporary', 'STAFF', 'LOCKED');
INSERT INTO sys_role (id, role_code, status) VALUES (1, 'OWNER', 'ACTIVE'), (2, 'FLEET', 'ACTIVE'),
    (3, 'FINANCE_OPERATOR', 'ACTIVE');
INSERT INTO sys_permission (id, permission_code, resource_type) VALUES
    (1, 'assets:read', 'API'), (2, 'membership:self', 'API'), (3, 'fleet:manage', 'API'),
    (4, 'settlement:confirm-operator', 'API'), (5, 'test:action:99', 'API');
INSERT INTO sys_user_role (account_id, role_id) VALUES (1, 1), (21, 2), (42, 3);
INSERT INTO sys_role_permission (role_id, permission_id) VALUES (1, 1), (1, 2), (2, 1), (2, 3), (3, 4), (3, 5);
INSERT INTO member_user (id, account_id, fleet_id) VALUES (101, 1, NULL);
INSERT INTO fleet (id, account_id) VALUES (201, 21);
