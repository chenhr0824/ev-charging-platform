# A 模块后端接口与数据库交付

## 业务入口

运营商支持新增、详情、条件分页和 PATCH 更新，`enabled` 控制启停。场站、桩、枪支持建档、详情及条件分页。档案变更统一通过 `POST /api/asset-change-requests` 申请，由有权限的管理员通过 `POST /api/asset-change-requests/{id}/review` 审核。通过时在同一事务中应用，拒绝时保留理由。申请列表支持 `status=PENDING`，申请详情返回 `beforeData`、`requestedData` 和有记录时的 `afterData`。现场历史和历史订单保留引用，退役使用软退役。

桩枪状态历史支持 `from`、`to`、`sourceModule`、`page`、`pageSize`。场站汇总按实际桩枪数量统计。普通会员通过 D 登录后可以读取运营场站和启用设施的公开档案。后台接口依据 D 返回的授权运营商范围及 `assets:read`、`assets:write`、`assets:review` 执行。写入联系电话前设置 `ASSETS_PHONE_KEY`，值为 32 字节密钥的 Base64 编码。档案响应只返回联系电话掩码。

## 验收和变更

`POST /api/piles/{pileId}/acceptances` 接收 `protocolTestResult`、`protocolTestedAt`、`acceptanceResult`、`acceptedAt`、`nameplateCheckResult`、`interfaceCheckResult`，以及可选的 `configSnapshot` 现场补充信息和 `notes`。四个结果字段使用 `PASS` 或 `FAIL`。通过时协议、铭牌和接口核对须全部通过，桩须配置至少一支未退役的枪。服务端从数据库保存桩与所属枪配置，现场补充信息保存在 `observations`。已完成记录通过验收列表读取。

投运使用结果有效的验收，首次投运时间按 UTC 日期与首个成功验收比对。关键技术配置变更、迁移、改造、新增枪或退役枪会使所涉旧验收失效。改造前先停用。桩级退役同时退役下属枪，迁移或退役前检查有效占枪订单。已有订单使用既存场站和运营商快照追溯。枪序号属于桩配置，范围从 1 到 `gun_capacity`，并受桩内唯一约束；退役保留原枪位。本实现按 A V1.1 检查单枪功率上限，允许各枪最大功率之和超过桩额定功率。

## AssetFacade

| A 方法 | 事务内结果 |
| --- | --- |
| `claimGun(gunId, sourceEventId, AssetActor)` | 返回 `GunContext(gunId, pileId, stationId, operatorId, maxPowerKw)`。先校验 `BILLING` 来源和非空白、最多 64 个字符的事件编号，再查询并锁定设备。校验枪桩、归属、最新验收、有效心跳、故障和活动订单后占枪。 |
| `refreshAvailability(gunId, sourceModule, sourceEventId, AssetActor[, occurredAt])` | 读取故障、通信和订单事实，重算目标枪及桩汇总。整桩故障或通信超时影响所有枪。返回枪档案及 `available`、`unavailable_reason`。 |
| `lockDeviceContext(pileId, gunId)` | 校验桩枪关系，返回当前运营商、场站和桩下枪 ID，设备锁保留至调用方事务结束。桩级事件传 `null`。 |
| `refreshPile(pileId, sourceModule, sourceEventId, AssetActor[, occurredAt])` | 针对整桩重算所有枪和桩汇总，支持无枪桩。 |
| `recordHeartbeat(pileId, receivedAt)` | 写入单调递增的有效 UTC 心跳时间，从通信超时恢复时重算整桩。活跃离线告警仍阻止恢复可用。 |
| `coordinatePileTimeout(pileId, checkedAt, sourceEventId)` | 读取 C 的启用离线规则，在设备锁内按配置阈值重验监控起始和最近心跳，确认超时后协调桩枪状态。 |
| `unavailableReason(gunId)` | 只读展示原因，开充仍须通过占枪事务。 |

命令加入调用方既有的同库 Spring 事务。设备状态、版本、历史与事件回执一同提交。桩汇总使用 `FAULT > OFFLINE > OCCUPIED > IDLE`，停用和退役单独校验接单资格，桩枪运行状态按心跳、故障和有效占用计算。单枪实际故障可以参与桩汇总，健康兄弟枪仍保持独立接单能力。历史中的 `occurred_at` 记录 A 实际应用状态的时间。回执的 `event_occurred_at` 记录显式传入的来源时间，来源时间缺失时为 NULL，`created_at` 记录入库时间。只有显式来源时间参与同来源、同设备的迟到判断。状态变化才追加历史。事件 ID 由调用方生成，重试沿用同一拼写和参数。派生的多设备历史使用稳定关联键，回执以来源模块、原始事件 ID 和目标设备去重。

## Transaction and lock contract

The public state commands on `AssetFacade` use Spring `Propagation.MANDATORY` and join the caller's existing transaction and data source. Set `READ_COMMITTED` at the outer write entry point. Device updates, status history, and event receipts commit or roll back together with the caller's business write.

`claimGun`, `lockDeviceContext`, the refresh methods, and `coordinatePileTimeout` locate parents with ordinary reads, then acquire row locks in this order: operator, station, pile, guns in ascending ID order. The operator and station use shared locks. The pile and its guns use write locks. The gun locking read uses `idx_gun_pile_id` so MySQL takes locks in ID order even when gun numbers differ from their ID order. A verifies the locked relationships before proceeding. `recordHeartbeat` takes the pile lock and, when recovery requires reconciliation, takes the pile's gun locks. This path works with C's existing pile-first heartbeat caller.

The shared interface spec currently lists member, fleet, pile, gun, and the downstream business locks. It does not specify where to acquire operator and station locks. The following order is a proposal for team review: member → fleet → operator → station → pile → gun → order → wallet → coupon → payment → refund → settlement → original invoice. Use ascending IDs within a resource type and acquire the locks for a device before its order or alarm mutations. The team still needs to agree on the full order and validate it across modules.

## Billing integration

`AssetBillingBridge` implements `AssetPort` in this checkout and keeps the existing `claimGun` and `refreshAvailability` signatures. B can inject the concrete `AssetBillingBridge` to call the A extension `lockDeviceContext(long pileId, Long gunId)`. The extension returns A's `DeviceContext` and preserves A's device relationship errors. Pass `null` for `gunId` to lock a pile and its guns without validating a particular gun.

For order start, perform D's member and fleet checks before calling `claimGun`. Create the order and write its station and operator snapshots in that same transaction. A failed order write rolls back the claim, its history, and its receipt.

For order stop or cancellation, first read the order to locate the pile and gun. Call `AssetBillingBridge.lockDeviceContext(pileId, gunId)` before taking the order write lock. Re-read the locked order and verify that its relationship and status still match. Update the order and then call `refreshAvailability` in the same transaction. B owns the order row and its idempotency. The baseline stop and cancel methods still take the order lock first. B owns changing those calls and verifying start, stop, and cancellation rollbacks end to end.

## Monitoring integration

C owns heartbeat collection, the 30-second scan, alarms, the recovery observation period, and work orders. A owns device state, aggregation, and state history. For alarm and recovery flows, acquire A's device context before taking alarm or work-order locks, write the C facts, then call `refreshAvailability` for one gun or `refreshPile` for the pile. Use a stable event ID and source timestamp for event replay. C should filter out-of-order alarm inputs before writing its facts.

For timeout scans, use server UTC time and the later of the monitoring start time and the latest heartbeat. Call `coordinatePileTimeout` in the same transaction that records the `PILE_OFFLINE` alarm. Call `recordHeartbeat` with the valid server receipt time on heartbeat reception. A rechecks communication and active alarms before making a device available again.

A's Java logic and `v_available_charging_gun` use the enabled `PILE_OFFLINE` rule from `alarm_rule` with a positive `offline_threshold_seconds`. The seeded value is 120 seconds. A reports `OFFLINE_RULE_UNAVAILABLE` and rejects new starts when no valid rule exists. A retains status and history and can still record valid heartbeat times. Submit a new coordination event after the rule is restored. Active `MAJOR` and `CRITICAL` alarms block their scope, ordinary `WARNING` and `INFO` alarms allow charging, and `PILE_OFFLINE` is handled as an offline alarm at every severity. Pile-scoped alarms apply to all its guns and gun-scoped alarms apply to the target gun.

C already delegates the heartbeat write and some alarm and work-order refresh paths. C owns finishing the offline and recovery scanner calls, removing its independent threshold fallback, and checking that existing work-order paths take device locks before alarm and work-order locks. D continues to provide identity and authorization.

## Installation and verification

Use the fresh installation or upgrade workflow in the [README](../../README.md). Fresh initialization already sources the three A migrations. Each standalone migration and `database/objects/assets.sql` uses the selected database. The history view uses current ownership and migration approval snapshots retain the previous ownership.

Run the A test suite with JDK 17 and MySQL 8.4. The runner initializes an isolated loopback server, loads the demo fixtures and RBAC seed, runs all six A suites, writes `tests.log` and `results.txt`, and shuts down the server.

```powershell
python backend/src/test/python/run_assets_mysql.py --mysql-bin "<MySQL 8.4 bin>" --maven "<mvn.cmd>"
```
