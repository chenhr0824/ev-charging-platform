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

## B 模块接入

A 提供 `AssetBillingBridge`，方法参数与 B 的 `AssetPort` 一致，使用服务端 `CurrentActor` 并返回 `AssetPort.GunContext`。B 可在现有适配器内委派到桥接服务。B 当前的 `LocalAssetAdapter` 仍是已有适配器，切换需由 B 完成。开充在做完 D 的开充资格检查后调用占枪，再写订单及场站、运营商快照。占枪或建单任一步失败应回滚整笔事务。停止和取消先从只读订单定位桩枪，按运营商、场站、桩、枪顺序取得 A 设备上下文锁，再锁定并重新核验订单。订单退出 `CHARGING` 后在原事务调用 `refreshAvailability`。当前 B 停止/取消先锁订单，改为正式适配前需要调整锁顺序。订单级业务幂等仍由 B 管理。

## C 模块接入

C 维护 30 秒扫描及 `PILE_OFFLINE` 告警。A 的 Java 状态协调与 `v_available_charging_gun` 均读取 C `alarm_rule` 中 `alarm_code='PILE_OFFLINE'`、`enabled=1` 且 `offline_threshold_seconds>0` 的规则，样例值为 120 秒。规则缺失、停用或阈值无效时，可用性原因返回 `OFFLINE_RULE_UNAVAILABLE`，占枪返回 `GUN_UNAVAILABLE`。状态协调保留当前状态和历史，有效心跳时间仍可保存。恢复规则后用新的协调事件进行重算。离线候选以监控起始时间与最近心跳较晚值作为基准。C 保持先取 A 设备锁、再变更告警、最后调用协调方法的顺序。扫描使用服务端 UTC 时间，并在创建离线告警的同一事务调用 `coordinatePileTimeout`。故障发生或恢复时按范围调用 `refreshAvailability` 或 `refreshPile`，传稳定的事件 ID 和事件时间。C 应先过滤已经迟到的告警输入，再写其业务事实。A 重算读取 C 的活动告警和 B 的当前订单。Java 和可用枪视图都按告警生成时保存的 `device_alarm.alarm_level` 判定，`MAJOR` 和 `CRITICAL` 阻断，普通 `WARNING` 和 `INFO` 不阻断。`PILE_OFFLINE` 在各级均按离线处理。桩级告警作用于所有枪，枪级告警只阻断对应枪。C 的告警观察期恢复扫描和离线扫描仍需由 C 补上协调调用。现有心跳、采集及部分工单路径已能继续调用 A 的原签名。

## 安装与验证

在仓库根目录用 MySQL 8.4 客户端完成以下步骤。已有库从尚未安装的 A 迁移开始。

```sql
SOURCE database/init.sql;
SOURCE database/migrations/20261119_assets_event_receipt.sql;
SOURCE database/migrations/20261120_assets_support.sql;
SOURCE database/migrations/20261120_assets_untimed_receipts.sql;
SOURCE database/objects/assets.sql;
```

新迁移保留既有八张业务表的主键、外键类型及状态编码，升级 A 事件回执，新增审核后快照支持表和目录索引。已安装上一轮补丁的数据库须执行 `20261120_assets_untimed_receipts.sql` 并重装 `database/objects/assets.sql`。回执迁移可重复执行，按指纹清除上一轮为无业务时间事件写入的替代时间，保留真实来源时间和入库时间。SQL 对象包含 `v_station_facility_status`、`v_available_charging_gun`、`v_asset_status_history`、`v_pile_warranty_due`、`sp_register_charging_gun` 及桩枪输入约束触发器。历史视图显示当前归属，迁移审核快照保留当时归属。存储过程由调用方控制提交与回滚；设备注册使用应用服务或存储过程之一。触发器只检查约束。

在 JDK 17 下运行 A 专用验收脚本。脚本初始化新的 loopback MySQL，装入统一样例和原有 D 演示授权，运行 A 的所有测试类，保存结果并关闭实例。

```powershell
python backend/src/test/python/run_assets_mysql.py --mysql-bin "<MySQL 8.4 bin>" --maven "<mvn.cmd>"
```
