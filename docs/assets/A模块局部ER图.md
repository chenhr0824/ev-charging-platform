# A 模块局部 E-R 图

依据 A 模块 V1.1 与总体 V1.1。8 张 A 模块表；sys_account 是 D 模块外部实体。

本图采用逻辑型 ER 表示，展示主外键、关键属性及基数。图中的 bigint 主外键均为 BIGINT UNSIGNED，时间点采用 DATETIME(3)；完整类型、必填、默认值及约束以字段字典为准。

```mermaid
erDiagram
    direction TB
    operator ||--o{ station : 运营
    station ||--o{ charging_pile : 包含
    charging_pile ||--o{ charging_gun : 配备
    charging_pile ||--o{ pile_status_history : 记录
    charging_gun ||--o{ gun_status_history : 记录
    charging_pile ||--o{ pile_acceptance : 验收
    station |o--o{ asset_change_request : 目标_三选一
    charging_pile |o--o{ asset_change_request : 目标_三选一
    charging_gun |o--o{ asset_change_request : 目标_三选一
    sys_account |o--o{ pile_status_history : actor_account_id
    sys_account |o--o{ gun_status_history : actor_account_id
    sys_account ||--o{ pile_acceptance : inspector_account_id
    sys_account ||--o{ asset_change_request : applicant_account_id
    sys_account |o--o{ asset_change_request : reviewer_account_id
    operator {
        bigint id PK
        varchar operator_code UK
        varchar operator_name
    }
    station {
        bigint id PK
        bigint operator_id FK
        varchar station_code UK
        varchar station_name
    }
    charging_pile {
        bigint id PK
        bigint station_id FK
        varchar pile_code UK
        decimal rated_power_kw
        smallint gun_capacity
    }
    charging_gun {
        bigint id PK
        bigint pile_id FK
        varchar gun_code UK
        smallint gun_no
        decimal max_power_kw
    }
    pile_status_history {
        bigint id PK
        bigint pile_id FK
        bigint actor_account_id FK
        varchar old_status
        varchar new_status
        datetime occurred_at
        varchar source_module
        varchar source_event_id
    }
    gun_status_history {
        bigint id PK
        bigint gun_id FK
        bigint actor_account_id FK
        varchar old_status
        varchar new_status
        datetime occurred_at
        varchar source_module
        varchar source_event_id
    }
    pile_acceptance {
        bigint id PK
        bigint pile_id FK
        bigint inspector_account_id FK
        varchar protocol_test_result
        varchar acceptance_result
        json config_snapshot
    }
    asset_change_request {
        bigint id PK
        bigint station_id FK
        bigint pile_id FK
        bigint gun_id FK
        bigint applicant_account_id FK
        bigint reviewer_account_id FK
        varchar change_type
        varchar status
    }
    sys_account {
        bigint id PK
    }
```

## 约束说明

- 变更申请 station_id、pile_id、gun_id 恰有一个非空；三条目标关系是互斥选择，不能同时选择多个目标。
- 申请人、验收人必填；审核人待审时为空；两种历史记录的操作账号在系统事件时可空。申请人与审核人不得相同。
- charging_gun 的 (pile_id, gun_no) 为复合唯一键。
- 两张状态历史表分别以 (source_module, source_event_id, pile_id/gun_id) 为复合唯一键。
- old_status 仅初始化记录允许为空；当前状态与历史更新须同事务完成。
- 0..N 允许建档阶段暂时没有子记录；初始化历史、投运配置及有效验收仍按业务规则执行。
- 所有 FK 引用对应实体的 id；sys_account 由 D 提供，不在 A 模块重复建账号表。
- B 订单、C 告警、E 结算等外部实体在全局 UML 中整合；本图聚焦 A 内部实体及其账号依赖。

## 图片及可编辑源

- A模块局部ER图.png：报告用图片。
- A模块局部ER图.svg：可缩放矢量图。
- A模块局部ER图.drawio：可在 diagrams.net 编辑的图源。
- A模块局部ER图.mmd：Mermaid 图源，与上方代码一致。

建议在新开发分支 docs/assets/ 保存本说明及图源，并更新数据库设计.md 第6节引用。
