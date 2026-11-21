# 合并态问题清单（main @ 2d697dd · 2026-11-20）

> 提出人：D 模块 刘澈。本清单只提出问题与建议，**供组长汇总分派**，不代表分派结论。
> 来源：合并态代码审查 + 浏览器运行时实测 + 隔离库后端测试（`ev_c_probe_tmp`，已清理）。
> 前端补录依据页面源码、共享接口规范和用户提供的演示截图。
> 分级：**P0** 阻塞演示/答辩主线；**P1** 正确性、安全或团队规范；**P2** 体验与工程细节。
> 修复边界按 README：各人改自己的包；共享字段、接口、金额语义的改动先协调再动。本清单只描述问题与建议修法，**不含任何已实施修改**。
> 行号基于 2d697dd，修复时以最新代码为准。

## 0. 速览（供组长分派参考）

| 编号 | 级别 | 模块 | 问题一句话 | 建议修复方（参考） |
| --- | --- | --- | --- | --- |
| P0-1 | P0 | B→D/A | 支付/退款/券走演示适配器，不写 D 余额与券表 | B（D/A 配合联调） |
| P0-2 | P0 | B+D | B 路由无 name/meta，全局外壳启动遮罩卡死、导航不可见 | B 补 meta；D 加固外壳 |
| P1-1 | P1 | C | 运营商数据范围传 null，跨运营商可见 | C |
| P1-2 | P1 | C | `LocalDateTime.now()` 与 UTC 存储混用 | C |
| P1-3 | P1 | B/C/E | 写事务缺隔离级别；B 支付加锁顺序与约定相反 | B/C/E |
| P1-4 | P1 | D | OPS/财务缺少演示快捷入口，登录后落到 /connection 开发页 | D（自模块） |
| P1-5 | P1 | D | 角色页以演示授权初始化，保存时可能覆盖真实权限 | D（涉及读取接口时同步规范） |
| P1-6 | P1 | C | 测试无环境门禁，默认连开发库账号 | C |
| P1-7 | P1 | A | 迁移未并入 init.sql、README 缺步骤、硬编码 USE | A |
| P1-8 | P1 | B | 账单汇总前后文案冲突，混用订单、支付与退款时间 | B |
| P1-9 | P1 | C | 工单预填具体维修事实，更换部件始终传空 | C |
| P1-10 | P1 | D | 任务书要求的新用户注册、实名与新人券流程未实现 | D（需确认 V1 范围） |
| P1-11 | P1 | D | 企业车队不能创建团队或新增、移除成员和车辆 | D（涉及接口契约） |
| P1-12 | P1 | D | 活动页没有实际核销量与核销率 | D |
| P2-1 | P2 | B | 自带 CSRF 缓存 + 403 自动重试，与全局 http.js 双通道 | B |
| P2-2 | P2 | D | permissionLabels 与真实权限码漂移（缺 9 留 9） | D（自模块） |
| P2-3 | P2 | D | 授权矩阵未过滤 `test:action:*`，37 列 | D（自模块） |
| P2-4 | P2 | D | 月份/周期输入用浏览器本地时区 | D（自模块） |
| P2-5 | P2 | D | 7–8 位手机号掩码泄露中段 | D（自模块） |
| P2-6 | P2 | D | JAR 模式 SPA 深链被 denyAll | D |
| P2-7 | P2 | D | 路由无 404 catch-all | D（自模块） |
| P2-8 | P2 | E | 路由 meta 缺 icon/navOrder/module | E（加法小改） |
| P2-10 | P2 | B | 部分 forbidden 抛错不带错误码，与共享错误码约定漂移 | B |
| P2-11 | P2 | C | 只读或非受派人员可见超出权限的工单操作 | C |
| P2-12 | P2 | D | 优惠券页面提示试算，缺少场站与金额入口 | D |
| P2-13 | P2 | B | 演示开充标为扫码，表单预填固定枪号和车辆 ID | B |
| P2-14 | P2 | C/E | 监控和结算页面直接展示业务状态码，格式不统一 | C/E（D 提供公共格式工具） |
| P2-15 | P2 | D | 整体演示的登录页仍展示课程分工、技术口号和建库说明 | D |
| P2-16 | P2 | D | 优惠券角标统计未使用券，查看新券后数字仍保留 | D |
| P2-17 | P2 | D | 活动定向发券依赖手填会员 ID，缺少会员查找与目标预览 | D |

## P0-1 B 支付/退款/优惠券未接 D/A 真实门面（演示适配器全 profile 生效）

- 位置：`backend/.../billing/integration/LocalMemberAdapter.java:19,103,118,131`、`LocalAssetAdapter.java:14`、`billing/service/PaymentService.java:95,100-104,156-160`。
- 现象：两个 Local 适配器是裸 `@Component`，无 `@Profile` 限制；`redeemCoupon` 在校验后一律抛 `COUPON_UNAVAILABLE`（:103），debit/credit 只 `log.warn("演示模式：余额扣款未落 D 表…")`；支付流水号硬编码 `"SIM-" + paymentNo`（PaymentService:95）。
- 影响：车主支付后 **D 的钱包余额与流水不变**、券永远核销失败；金额链（订单→支付→余额→结算→发票）在演示与答辩中断链。违反业务接口规范 §10.3「模拟实现只允许出现在 test profile」。
- 建议：B 将适配器改为 test profile 专用，主 profile 注入调用 `MemberFacade`/`AssetFacade` 的真实实现（MANDATORY 加入 B 的 READ_COMMITTED 事务，锁序见 P1-3）；D/A 提供联调样例与幂等键约定。
- 协调：**必须**。涉及跨模块金额语义与事务边界，B 主导、D/A 评审。

## P0-2 B 前端路由无 name/meta：启动遮罩卡死 + 导航不可见 + 无前端守卫

- 位置：`frontend/src/router/modules/billing.js:3-24`（4 条路由均无 `name`，meta 仅 `{title}`；:1 还有副作用 `import 'element-plus/dist/index.css'`）；触发点 `frontend/src/App.vue:177`（`v-if="!route.name"` 显示「正在恢复会话…」遮罩）。
- 现象：进入 `/orders` 等 B 页面后 `route.name` 为 undefined，遮罩**永久覆盖**整个应用；侧栏不出现 B 入口（navGroups 依赖 `meta.group`）；`meta.permission` 缺失使前端守卫对 B 页面放行（后端仍校验，故为体验/纵深问题而非越权）。
- 影响：B 的全部页面在合并态实际不可用；任何直接访问 B 路由的演示都会卡死。
- 建议：B 参照 `router/modules/monitoring.js` 补 `name/group/module/navLabel/icon/navOrder/permission`（订单类 `orders:self`，规则/汇总 `billing:manage`），删除全局 CSS 副作用导入；D 侧把启动遮罩改为显式 boot 状态信号而非 `route.name`，并补 404（P2-7）。
- 协调：B 改自己文件；D 改外壳。两边都是小改，PR 互 @ 即可。

## P1-1 C 运营商数据范围未生效

- 位置：`monitoring/controller/AlarmController.java:103`、`WorkOrderController.java:113`、`AlarmRuleController.java:51`、`MonitorReadingController.java:66`、`PileHeartbeatController.java:33`、`MonitoringSummaryController.java:35`，均为 `identityFacade.requirePermission(actor, permission, null)`。
- 现象：第三参（运营商范围）恒 null，运营商账号可读写**其他运营商**的桩/告警/工单。
- 建议：C 传入 `actor.operatorId()`（平台角色传 null 表示全量），并在 mapper 层加 operator 过滤；补一条跨运营商 403 的自测。
- 协调：C 内部修改，不需要共享变更。

## P1-2 C 本地时区 now() 与 UTC 存储混用

- 位置：`monitoring/service/AlarmScanScheduler.java:48,74,118`、`AlarmService.java:62,83`、`WorkOrderService.java:64,144,170,178,231,336`、`MonitorReadingService.java:73`。
- 现象：心跳/采集时间按约定存 UTC，但扫描与恢复判定用 `LocalDateTime.now()`（JVM 默认时区）。部署机非 UTC 时离线判定偏移 8 小时；当前被「未来时间」的演示心跳掩盖，换真实时钟即暴露。
- 建议：统一注入 `Clock.systemUTC()`（B 已有 `BillingConfiguration.java:11-12` 的先例）或 `TimeSupport` 转换；补一条固定时钟的边界测试。
- 协调：C 内部修改。

## P1-3 写事务缺隔离级别；B 支付加锁顺序与约定相反

- 位置：B `ChargingOrderService.java:80,151,225,262`、`PaymentService.java:58,113`、`ChargingRuleService.java:68` 裸 `@Transactional`（默认 RR）；C/E 同类裸注解（E 仅 `SettlementLedger.java:73,88` 显式 RR，其余写路径裸注解）。锁序：`PaymentService.java:60` 先 `selectByIdForUpdate(orderId)`，:100 再经 memberPort 锁会员/余额。
- 现象：约定锁序为 会员→车队→桩→枪→订单→余额→券；B 支付是 订单→会员/余额，与 D 的钱包/券路径并发时存在死锁窗口；RR 写事务与 D/A 的 READ_COMMITTED 门面混用还会放大间隙锁冲突。
- 建议：写事务统一 `isolation = READ_COMMITTED`（只读报表可保留 RR）；B 支付先锁会员/余额再锁订单，或改为先取订单快照校验、写阶段按约定序加锁；补并发自测记录。
- 协调：B/C/E 各自修改；锁序属共享约定，改动前在群里确认一句。

## P1-4 D 员工角色登录缺少演示入口与有效落点

- **位置** `frontend/src/views/membership/LoginView.vue:126-131`、`frontend/src/session.js:28-40`。
- **现象** 登录页快捷填充只有 OWNER、FLEET、ADMIN。OPS、FINANCE_PLATFORM、FINANCE_OPERATOR 虽可手动输入账号密码登录，`homeForActor` 却没有对应权限分支，最终进入 `/connection` 开发连通性页。
- **影响** 运营和财务角色在答辩时没有清楚的登录入口与业务起点，用户会误以为账号无法使用。
- **建议** 为需要演示的 OPS 和财务样例提供快捷入口。按角色权限配置有意义的默认落点；目标模块暂不可用时显示明确的业务入口说明，不进入开发连通性页面。
- **协调** 登录入口与 D 的会话路由由 D 修复。若默认落点涉及其他模块，再与对应负责人对齐路由名称。

## P1-5 D 角色页以演示授权初始化，保存时可能覆盖真实配置

- **位置** `frontend/src/views/membership/RolesView.vue:13-24,50-64,82-93,141,209`、`backend/src/main/java/com/evcharging/membership/web/SecurityGrantController.java:23-47`。
- **现象** 页面读取角色和权限目录，矩阵勾选与账号角色从 `demoGrants`、`demoAccounts` 初始化。刷新后再次载入演示值。切换单个权限或提交账号角色时，前端将整组权限或角色写入后端。
- **影响** 现有授权可能被展示为过时的演示配置，保存时可能静默移除其他授权。例如种子给 ADMIN 授予了 `assets:write`，前端演示集合漏掉此项。见 `frontend/src/utils/labels.js:140-144` 与 `database/seed/membership_rbac.sql:45`。
- **建议** 读取数据库中现有的角色权限和账号角色，再允许编辑。读取接口补齐前，演示矩阵仅做只读展示。保存时提示本次增减的授权，并以服务端返回值更新页面。
- **协调** D 主导。新增公共读取接口时同步 `业务接口规范.md`。

## P1-6 C 测试无环境门禁，默认连开发库账号

- 位置：`backend/src/test/java/com/evcharging/monitoring/*Test.java`（如 `MonitoringSchemaTest.java:21-29`、`MonitoringApiTest.java:28-36` 等 6 个类），`env("TEST_DB_USER","ev_charging_dev")`、`env("TEST_DB_PASSWORD","ev2026dev")`，无 `@EnabledIfEnvironmentVariable` 门禁。
- 现象：任何人裸跑 `mvn test` 都会连默认开发库账号；本机 root 空密码环境直接 80 个 Access denied 错误（合并态复跑实测）。`env()` 对空串回落默认值，还会掩盖「显式置空」的意图。
- 建议：加环境门禁（未设 TEST_DB_URL 则 skip），默认值改为无密码本地 root 或文档化必填；与 D/A 的测试门禁写法对齐。
- 协调：C 内部修改；门禁写法属共享测试约定，建议群里统一一次。

## P1-7 A 迁移未并入 init.sql、README 缺步骤、硬编码 USE

- 位置：`database/migrations/20261119_assets_event_receipt.sql:3`（`USE ev_charging;` 硬编码）、:4 `CREATE TABLE IF NOT EXISTS asset_event_receipt`；`database/init.sql` 未包含该表；README 导入流程无迁移步骤。
- 现象：按 README 全新建库后启动 A 后端报 `asset_event_receipt` 不存在（隔离库实测 4 个错误，补迁移后 MonitorReadingServiceTest 11/11 通过）；硬编码 USE 使迁移无法指向探针/演示库。
- 建议：A 把建表并入 init.sql（或 README 增加「导入后执行 migrations/」步骤），USE 改为注释说明由调用方选库。
- 协调：A 改自己文件 + README 共享段落，PR 说明即可。

## P1-8 B 账单汇总的时间口径冲突

- **位置** `frontend/src/views/billing/SummaryView.vue:9,63-69`、`docs/shared/业务接口规范.md:189`。
- **现象** 副标题写「按开始时间统计订单电量、应收、实收与退款」，页尾写「订单按结束时间统计」。规范规定订单数、电量和订单费用按 `endTime`，成功收款按 `paidAt`，成功退款按 `completedAt` 各自落入统计区间。
- **影响** 订单跨日结束、隔日付款或退款时，用户可能按错误时间查账并误读净收。
- **建议** 将日期筛选标为「统计区间」，在指标附近注明各自取值时间，并保留净收等于成功收款减成功退款的说明。用跨日订单核对文案与接口返回。

## P1-9 C 工单预填具体维修结果，更换部件始终传空

- **位置** `frontend/src/views/monitoring/WorkOrderListView.vue:26,88-94,127-128`、`docs/shared/业务接口规范.md:212,224`。
- **现象** 修复结果默认是「已更换故障模块并复位」。操作人可直接提交这段预填内容，`replacedParts` 始终传 `null`，页面也没有录入部件的字段。
- **影响** 维修历史可能记入未经确认的换件操作。实际换件时，部件信息无法随工单留痕。
- **建议** 修复结果初始留空，提交前由维修人员填写。现场有更换部件时，可填写独立的部件记录。

## P1-10 D 新用户注册、实名与新人券业务闭环未实现

- **依据** 任务书 §2.1.4 要求新用户注册后完成实名与车辆绑定并领取新人券包。README 的 D 范围为用户与会员运营，接口规范 §6 又明确 V1 仅使用现有测试账号，注册、实名、开户和转队需后续补充契约。
- **位置** `backend/src/main/java/com/evcharging/security/AuthController.java:60-110`、`backend/src/main/java/com/evcharging/membership/web/ProfileVehicleController.java:28-74`、`frontend/src/views/membership/LoginView.vue:126-131`、`frontend/src/views/membership/ProfileView.vue:20-104`、`docs/shared/业务接口规范.md:288`。
- **现象** 当前可登录的用户来自预置账号。后端没有注册或实名申请/审核接口；资料页只读实名状态并允许修改手机号。没有注册、实名完成后自动发放新人券的流程。
- **影响** 无法按任务书从新用户走完“注册→实名→绑定车辆→领取新人券”，演示只能从种子账号开始。该功能是当前 V1 明确延期项，因此属于任务书与团队 V1 范围之间的缺口。
- **建议** 若答辩按任务书展示完整用户旅程，先补齐接口契约，再实现账号/会员创建、实名提交与审核、绑定车辆及新人券幂等发放。若继续采用种子账号 V1，应在演示范围中明确标注未实现步骤，避免宣称该流程已完成。
- **协调** D 主导。注册、实名状态和新人券触发条件涉及共享接口与状态，需先更新 `docs/shared/业务接口规范.md`。

## P1-11 D 企业车队成员生命周期不完整

- **依据** 任务书 §2.2.5 要求企业客户批量开卡、绑定车辆、设置用车人与额度。README 将车队列入 D 用户与会员运营范围。
- **位置** `backend/src/main/java/com/evcharging/membership/web/FleetController.java:25-78`、`frontend/src/api/membership.js:26-32`、`frontend/src/views/membership/FleetView.vue`、`docs/shared/业务接口规范.md:258-262`。
- **现象** 车队接口只有按已知 `fleetId` 查询车队/成员、调整车队和成员额度、查看用量。没有车队列表与创建接口，也没有新增、移除或转移成员/车辆的接口。当前车队成员关系只能来自预置数据，前端不能完成企业车队开户和人员维护。
- **影响** 企业客户无法自行建立车队或维护用车人。现有车队额度页只能调整既有成员，无法从空车队开始完成任务书中的企业客户业务。
- **建议** 补充车队创建/查询目录、企业批量开卡、批量绑定车辆及司机/用车人维护，并支持成员加入、移除和转队。明确车辆归属、活动订单禁止移除、额度预占与跨车队授权校验，关联更新保持事务一致。
- **协调** D 主导；转队涉及会员归属与授权范围，实施前更新共享接口规范。

## P1-12 D 优惠活动没有核销量与核销率展示

- **依据** 任务书 §2.1.4 要求运营人员跟踪优惠券核销率。D 已有 `database/objects/membership.sql:86-100` 的 `v_coupon_activity_redemption_rate` 视图，可提供发放量、核销量和核销率。
- **位置** `frontend/src/views/membership/ActivitiesView.vue:270-290`、`backend/src/main/java/com/evcharging/membership/dto/CouponActivity.java:10-29`、`backend/src/main/java/com/evcharging/membership/service/CouponService.java:81-88,354-363`、`database/objects/membership.sql:86-100`。
- **现象** 活动列表只展示“已发 / 总量”。`CouponActivity` DTO 和活动查询 Service 只有 `issuedCount`，没有实际核销量或核销率字段。数据库视图尚未由 D 的业务接口和页面使用。
- **影响** 运营人员只能确认发出了多少券，不能判断活动转化效果，也无法按任务书要求跟踪核销率。
- **建议** 在活动查询 DTO/API 中提供真实发放数、已核销数和核销率，活动列表或详情页展示这些指标，并使用现有视图核对活动计数器与明细。

## P2-1 B 自带 CSRF 缓存 + 403 自动重试

- 位置：`frontend/src/api/billing.js:3-18,39-58`。
- 现象：模块内自维护 csrfToken/csrfPromise，403 时清缓存重取并重试一次；与全局 `http.js` 的会话过期事件（`ev:session-expired`）双通道并存，权限型 403 也会被无意义重试。
- 建议：改用全局 http 实例与统一 403 语义（CSRF 失效才重试，权限不足直接报错）。

## P2-2 D permissionLabels 与真实权限码漂移

- 位置：`frontend/src/utils/labels.js:91-109`。
- 现象：缺 9 个真实权限的中文标签（assets:write、assets:review、monitoring:read、monitoring:manage、settlement:read、settlement:prepare、settlement:confirm-platform、settlement:confirm-operator、invoice:manage），同时保留 9 个已不存在的旧码；顶栏权限摘要与角色页显示裸码。
- 建议：以 `sys_permission` 种子为准对齐字典，删除旧码。

## P2-3 D 授权矩阵未过滤 test:action:*

- 位置：`backend/src/main/resources/mapper/membership/SecurityGrantMapper.xml:38-47`（permissions/permissionCount 无过滤；:78 effectiveGrants 有过滤）。
- 现象：统一库含 20 个 `test:action:*` 占位权限，角色页矩阵出现 37 列测试列。
- 建议：两个 select 加 `AND permission_code NOT LIKE 'test:action:%'`，与 effectiveGrants 一致。

## P2-4 D 月份/周期输入用浏览器本地时区

- 位置：`frontend/src/utils/format.js:112-127,144-163`（isoDateOnly/monthStartInput/recentMonths/recentDays 用本地 `new Date()`）。
- 现象：业务周期按 Asia/Shanghai 解释，但浏览器在其他时区时「本月/近 N 月」边界偏移一天/一月。
- 建议：统一按 +08:00 构造（文件内 :102-108 已有正确先例）。

## P2-5 D 手机号掩码 7–8 位泄露中段

- 位置：`backend/.../membership/service/ProfileVehicleService.java:60-61`。
- 现象：`substring(0, min(3, len-4)) + "****" + 后4位` 对 7–8 位号码会露出中段字符。
- 建议：长度 <11 时整体掩码或仅留后 2 位。

## P2-6 JAR 模式 SPA 深链被 denyAll

- 位置：`backend/.../security/SecurityConfiguration.java:76-89`（permitAll 仅 `/`、`/index.html`、`/assets/**`，其余 `anyRequest().denyAll()`）。
- 现象：dev 由 Vite 兜底不受影响；打成 JAR 直接访问 `/orders` 等深链或刷新会 403。
- 建议：补 SPA forward 控制器或放行非 `/api` 的 GET 静态路径。

## P2-7 路由无 404 catch-all

- **位置** `frontend/src/router/index.js:7-12`、`frontend/src/App.vue:177-180`。
- **现象** 未匹配路径没有路由名称。外壳按 `!route.name` 显示「正在恢复会话…」，用户访问未知路径时可能一直停留在加载页。
- **建议** 增加有名称的 404 兜底路由，外壳用显式会话恢复状态控制启动遮罩。

## P2-8 E 路由 meta 不全

- 位置：`frontend/src/router/modules/settlement.js:3-6`。
- 现象：有 group/permission 但缺 icon/navOrder/module，侧栏图标回落默认、排序靠后、面包屑缺模块名。
- 建议：参照 monitoring.js 补齐（加法小改）。

## P2-10 B 部分抛错不带错误码

- 位置：`billing/service/ChargingOrderService.java:84`、`PaymentService.java:77`（`BusinessException.forbidden("…")` 仅消息）。
- 现象：与共享错误码约定（code+message）漂移，前端无法按码分支。
- 建议：补 code（如 `MEMBER_REQUIRED`、`CHANNEL_FORBIDDEN`）并登记到共享错误码表。

## P2-11 C 告警和工单未按角色隐藏写操作

- **位置** `frontend/src/router/modules/monitoring.js:29,43`、`frontend/src/views/monitoring/AlarmListView.vue:159-163`、`frontend/src/views/monitoring/WorkOrderListView.vue:122-128,147-151`、`docs/shared/业务接口规范.md:193,290`。
- **现象** `monitoring:read` 可进入告警和工单页面。确认、派单和工单流转按钮仅校验记录状态或始终显示，未按写权限与受派人限制显示。
- **影响** 只读用户和无权流转某条工单的人员可见相关按钮，提交后才收到权限错误。
- **建议** 保留只读页面入口，按 `monitoring:manage` 控制写操作。接单、到场、维修、复核和关闭再按当前受派人或显式 ADMIN 的约定判断。

## P2-12 D 优惠券页面缺少试算条件入口

- **位置** `frontend/src/views/membership/CouponsView.vue:19-22,41-44`、`frontend/src/components/TicketCard.vue:24-32`、`docs/shared/业务接口规范.md:253`。
- **现象** 页面提示「可用性仅为试算」，请求却只包含分页和状态。没有场站和订单金额，未使用券的卡片显示「未试算（未提供场站与金额）」。
- **建议** 需要在本页试算时提供场站与金额两个条件，并说明停止充电结算时仍需复核。不安排试算入口时，将状态标为「未使用」，说明实际可用性由结算判定。

## P2-13 B 演示开充标为扫码，预填固定编号

- **位置** `frontend/src/views/billing/OrderListView.vue:11,79-88,135`、`docs/shared/业务接口规范.md:150`。
- **现象** 按钮写「扫码开充（演示）」，实际弹出枪和车辆 ID 输入框，默认 `gunId=1`、`vehicleId=1`。
- **影响** 演示者可能误将手输编号说成扫码流程。默认编号对应的枪或车辆也可能不适用于当前会话。
- **建议** 手输流程使用「演示开充」作为入口名称。优先提供可用充电枪和当前账号已绑定车辆的选择项，手输字段默认留空。

## P2-14 C/E 状态与金额日期的显示规则不统一

- **位置** `frontend/src/views/monitoring/AlarmListView.vue:123-128,143,150`、`frontend/src/views/monitoring/WorkOrderListView.vue:141`、`frontend/src/views/settlement/SettlementView.vue:100`，可复用 `frontend/src/utils/labels.js` 和 `frontend/src/utils/format.js`。
- **现象** 告警等级和工单状态直接显示英文枚举。结算列表通用单元格直接显示接口原值，状态、金额和时间缺少统一的展示规则。
- **建议** 用共享字典映射状态中文和颜色，同一状态在筛选项与表格中使用同一名称。监控继续用 Element Plus 的 `ElTag` 展示状态，金额与时间复用已有格式化工具，并按业务约定显示单位和时区。

## P2-15 D 整体演示的登录页仍展示课程与开发说明

- **位置** `frontend/src/views/membership/LoginView.vue:96-103,109,125-132`，以登录页截图和源码为依据。
- **现象** 登录页主文案仅介绍会员档案、车辆绑定、钱包和优惠券，展示「会话服务端管理」「敏感字段加密脱敏」「角色权限分级」，页脚写「数据库课程设计 · D 用户与会员运营 · 演示库」。登录区还列出 SQL 脚本名与启动 profile，整体入口看起来像 D 模块的开发演示页。
- **建议** 登录页使用平台名称和覆盖充电服务、运营管理的简洁介绍，表单侧提示用户使用平台账号登录。移除产品页中的课程分工、技术口号和建库配置，将账号和启动说明放在演示手册。模拟充值、支付等操作仍明确标注为模拟。

## P2-16 D 我的优惠券角标在查看新券后仍保留

- **位置** `frontend/src/App.vue:63,107-117,161,202`、`frontend/src/views/membership/CouponsView.vue:19-36,69-72`。
- **现象** 用户查看新券后，侧栏「我的优惠券」旁仍显示 `1`。角标取 `status=UNUSED` 的总数，列表没有记录券已被查看，角标因而持续显示到券状态变化。
- **建议** 角标统计当前账号尚未查看的新券。在优惠券页成功加载并展示新券后，按券记录保存已查看状态并更新角标。
- **验收** 发放一张新券后显示 `1`。打开「我的优惠券」并看到新券后，角标消失，券仍可使用。刷新或再次打开页面时，已查看的券不会重新产生提示。再次发券并刷新券数据后，角标重新显示。

## P2-17 D 活动定向发券依赖手填会员 ID

- **依据** 任务书 §2.1.4 要求按人群、场站与时段定向发券。活动表单已有等级、车队、单会员、场站和有效期条件，服务端会校验这些约束；此项针对实际选择收券人的流程。
- **位置** `frontend/src/views/membership/ActivitiesView.vue:128-136,421-432`、`backend/src/main/java/com/evcharging/membership/web/CouponController.java:76-80`、`docs/shared/业务接口规范.md:255-257`。
- **现象** 活动创建表单中的车队、会员和场站都要求手工输入 ID。发券时还要手工粘贴最多 100 个 `userId`。D 没有供活动管理员查找会员或预览本次目标人数的列表接口和页面。
- **影响** 运营人员难以发现符合目标条件的会员，无法在发放前核对收券范围。ID 输入错误或漏选只能在发券失败后处理。
- **建议** 增加受 `membership:manage` 保护的会员检索与条件预览，支持按等级、车队、场站条件核对目标人数/名单，再选择或批量发券。保留服务端的条件复核和整批事务。

## 已验证无问题（绿项，无需动作）

- D 安全链：会话/CSRF/权限校验、403 语义、幂等键、金额 BigDecimal 与 UTC 存储、RBAC 种子与门面一致性。
- 共享配置无回归：application.yml 的 UTC connection-init-sql、cookie secure 环境变量仍在。
- 数据库：统一导入 + verify_unified 14 项 violation_count=0（隔离库复跑）。
- 前端：合并态 build 通过；车主/ADMIN/403/C/E 页面运行时抽查正常（B 页面除外，见 P0-2）。
- 前端技术栈复核符合 README。使用 Node.js 24、Vue 3、Vite、Element Plus、ECharts、Vue Router 与 Axios。组件调整优先复用现有表格、状态标签和格式化工具。
- C 监控图表当前源码已从 `echarts/core` 按需导入图表、组件与渲染器；旧清单中的「整包引入」不符合当前源码，不再列为待修问题。
- D `database/objects/membership.sql` 已提供 5 个视图、2 个存储过程和 1 个触发器，覆盖任务书对 D 数据库对象数量的最低要求。活动核销率视图已存在，待补的是业务接口与页面接入。
- 后端：隔离库补迁移后 C 的 MonitorReadingServiceTest 11/11 通过；D 全量测试通过。

## 修复顺序建议（供组长参考）

1. **P0-2**（B 补 meta + D 外壳加固/404）：否则 B 页面打不开，其余演示无从谈起。
2. **P0-1**（B 接真实门面，D/A 联调）：打通金额链，答辩主线。
3. **P1-4 / P1-5 / P1-10 / P1-11**（D 自模块，涉及注册、实名和转队时先更新接口契约）＋ P1-7（A 建库步骤）。
4. **P1-1 / P1-2 / P1-3 / P1-6**（C/B/E；锁序与测试门禁建议群里确认一次）。账务与运维演示前处理 **P1-8 / P1-9**，核对统计口径和维修记录。
5. **P1-12** 补活动核销统计。**P2-15 / P2-16** 在整体演示前复核登录文案和新券提示，其余 **P2** 随各自下一轮 PR 处理。

> 修复方、顺序、是否授权代修均由组长汇总后决定。D 只负责自模块条目，以及对本清单所提问题的复核与答疑。
