# 本轮修复开发日志（相对 main）

- 日期：2026-11-22
- 分支：`fix/d-membership-workflows`
- 修复提交：`19f8c08 Complete membership workflows and cross-module integration fixes`（43 个文件，+1708/−88）
- 对比基线：main 在本轮开始时的 `8f90937`
- 说明：代码修复提交 `19f8c08` 已进入 main；本文档仅保留在功能分支，不提交到 main

## 一、修复背景

本轮针对评审报告中的遗留问题进行处理，范围包括：

1. 资产运维缺少管理员前端闭环。
2. 结束/取消订单存在锁顺序风险。
3. 告警与工单派单默认写死账号 41，且后端未校验受派人角色。
4. 实名审核缺少自审限制与独立审计记录。
5. A/B/C/D 跨模块链路缺少真实联调验证。
6. 前端手机号校验与后端规则不一致。
7. PR #23 中仍有部分内容未进入当前分支。

## 二、相对 main 的修复对照

下表以本轮开始前的 main（`8f90937`）为基线，列出问题、main 上的原始行为与本分支的修复结果。

| # | 问题 | main 基线行为 | 本分支修复 | 主要落点 |
| --- | --- | --- | --- | --- |
| 1 | 资产管理员前端闭环 | 仅有电站地图和资产接口，管理员无法在页面建档、验收或审核变更 | 新增资产台账、设备验收、变更审核页面与路由，分别要求 `assets:write` / `assets:review` | `AssetAdminView.vue`、`AssetChangeReviewView.vue`、`assets.js`、`router/modules/assets.js` |
| 2 | 结束/取消订单锁序 | `finish()` / `cancel()` 先锁订单再调用 A，存在与开充、支付并发时的锁倒置 | 新增 `lockForStop`，按「会员→车队→桩枪→订单」加锁后再执行状态变更 | `ChargingOrderService`、`MemberFacade`、`FleetService`、`AssetFacade` |
| 3 | 派单受派人 | 前端默认写死账号 41，后端仅校验账号 ACTIVE，任意在职账号都可被派单 | 受派人限定 `OPS` / `OPS_ENGINEER` / `OPS_SUPERVISOR`，新增受派人查询接口与前端下拉 | `WorkOrderService`、`MaintenanceWorkOrderMapper`、`AlarmListView.vue`、`WorkOrderListView.vue` |
| 4 | 实名审核约束 | 无自审拦截，审核只更新 `member_user`，没有独立审计记录 | 禁止审核本人申请（403）；新增 `member_identity_review` 表、历史接口和页面历史区 | `EnrollmentService`、`EnrollmentController`、`20261122_identity_review_audit.sql`、`IdentityReview.vue` |
| 5 | 手机号校验 | 前端正则允许全零号码，与后端 `normalizePhone` 规则不一致 | 抽出共用 `phone.js`，与后端对齐全零、`+86`、大陆 `1[3-9]` 规则 | `frontend/src/utils/phone.js` 及注册、资料、车队页面 |
| 6 | 跨模块联调 | 开停充、设备状态、告警工单、月结缺少联合验证 | 完成 A/B/C/D 关键链路真实联调；E 月结仍未联合验收 | 本文「五、验证记录」 |
| 7 | PR #23 剩余内容 | 员工在订单详情只能余额支付；登录路由已随 main 合入 | 补员工现金/余额收款 UI，后端 `CASH` 渠道与 `billing:manage` 限制原本已存在 | `OrderDetailView.vue`、`docs/billing/业务自测记录.md` |

## 三、修复内容

### A. 场站运维管理员前端闭环

新增：

- `frontend/src/api/assets.js`：场站、充电桩、充电枪、验收、状态历史、变更申请的完整 API。
- `frontend/src/views/assets/AssetAdminView.vue`：资产概览、场站档案、桩/枪台账、验收记录、状态历史、变更申请入口。
- `frontend/src/views/assets/AssetChangeReviewView.vue`：变更申请列表、前后快照对比、通过/驳回、自审限制提示。
- `frontend/src/router/modules/assets.js`：新增「设施台账」与「资产变更审核」，分别要求 `assets:write`、`assets:review`。

管理员可在页面完成场站/桩/枪建档、设备验收、状态查询与正式变更审核，不再只依赖接口或地图页。

### B. 结束/取消订单锁顺序

- `ChargingOrderService` 新增 `lockForStop`：先定位订单，再按「会员→车队→桩枪→订单」顺序加锁，`finish()` 与 `cancel()` 共用。
- `MemberFacade`/`MemberService`/`FleetService` 新增 `lockForStop`，事务传播级别为 `MANDATORY`，锁由调用方事务持有。
- `AssetPort`/`AssetBillingBridge`/`AssetFacade` 新增 `lockGunForStop`，复用 `lockGun` 的归属校验与锁顺序。

共享锁序与 `业务接口规范.md` 一致，避免停止/取消与开充、支付并发时的锁倒置。

### C. 派单受派人角色校验

- `WorkOrderService` 限定受派人为 `OPS`、`OPS_ENGINEER`、`OPS_SUPERVISOR`（管理员走统一授权），不再接受任意在职账号。
- 新增 `GET /api/work-orders/assignees`，仅管理权限可访问。
- `MaintenanceWorkOrderMapper` 增加角色过滤与在职账号回退查询。
- 告警页和工单页改为受派人下拉，移除写死的 `41`；无可用受派人时给出提示。

### D. 实名审核自审限制与审计

- `EnrollmentService.review` 禁止审核本人的实名申请，返回 403。
- 新增 `member_identity_review` 审计表，记录会员、审核人、结论、加密核验编号和审核时间；每次审核独立留痕。
- 新增 `GET /membership/identity-reviews/history`，前端实名审核页增加「最近审核记录」。
- 新增幂等迁移 `database/migrations/20261122_identity_review_audit.sql`，并纳入 `database/init.sql` 与 `scripts/start_local.py` 的缺失检查。

### 手机号校验一致性

- 新增 `frontend/src/utils/phone.js`，与后端 `ProfileVehicleService.normalizePhone` 对齐：
  - 允许 7–15 位数字，可带 `+` 前缀；
  - 拒绝全零号码；
  - 剥离 `+86` 前缀；
  - 中国大陆 11 位号码按 `1[3-9]` 校验。
- 注册、会员资料、车队联系人、车队成员批量导入统一使用该规则。

### PR #23 并入

PR #23 相对 main 的净差异实际只剩两处：

- `frontend/src/views/billing/OrderDetailView.vue`：员工「订单收款」支持现金/余额渠道，车主仍仅余额支付。
- `docs/billing/业务自测记录.md`：更新 D 登录/RBAC 启动方式与现金收款说明。

登录路由与权限部分早已随 main 合入，与 PR 版本一致，未重复并入。后端 `CASH` 渠道及 `billing:manage` 限制原本已存在，本次只补前端入口。

## 四、数据库变更

联调所需迁移（均已应用本地演示库）：

| 迁移 | 作用 |
| --- | --- |
| `database/migrations/20261120_assets_support.sql` | 补 `asset_change_applied_snapshot` 等资产变更字段 |
| `database/migrations/20261121_station_periods.sql` | 为 `charging_time_period` 增加 `station_id` |
| `database/migrations/20261122_identity_review_audit.sql` | 新增 `member_identity_review` 审核审计表 |

注意：`20261120`、`20261121` 为此前已有迁移，本轮在本地库补应用；`20261122` 为本轮新增。

## 五、验证记录

### 自动化

- 后端测试：162 通过，0 失败，144 跳过（MySQL 集成测试需显式配置测试实例）。
- 前端构建：`npm run build` 成功，Vite 7.3.8，构建约 11 秒；仅保留监控大屏 chunk 超过 500 kB 的提示。

### 真实链路

| 场景 | 结果 |
| --- | --- |
| 车主开充→停止→余额支付 | 订单 #21：0.298 kWh，应付 ¥0.75，支付后 `PAID`，枪/桩恢复 `IDLE` |
| 员工现金收款 | 订单 #22：0.112 kWh，应付 ¥0.28，`CASH` 收款成功，订单 `PAID`，车主钱包余额未扣减 |
| 资产变更审核 | 变更单 #20 页面审核通过，场站 20 车位 10→12，状态 `APPLIED` |
| 资产验收页面 | 验收抽屉正常渲染协议、铭牌、接口核对与结论字段 |
| 工单派单 | 下拉仅显示 OPS 账号；财务账号派单返回 403；OPS 账号派单成功 |
| 实名审核 | 管理员审核 demo_owner_21 通过，历史记录与审计表同步落库；自审返回 403 |
| 手机号校验 | `0000000`、`12345678901` 均在前端被拦截；后端规则一致 |

## 六、影响与注意事项

1. **跨模块文件**：本轮改动了 B 的 `ChargingOrderService`、C 的 `WorkOrderService`、A 的资产前端与 `AssetFacade`，相关接口与职责边界需对应负责人确认。
2. **短信闭环未实现**：短信验证码、短信登录、找回密码、通知属于任务书后续扩展，本轮只统一了手机号输入与后端规范化规则。
3. **结算与支付仍为演示闭环**：月结与票据按课程设计演示口径保留；E 模块月结链路未在本轮做真实联合验收。
4. **本地演示数据**：联调过程中本地库新增了订单 #22、审核记录，并调整了订单 #21、场站 20、工单 20 等演示数据；这些数据不在仓库内。
5. **启动要求**：真实 MySQL 运行需先执行 `database/init.sql` 与相关迁移，并按 README 配置 PII 密钥环境变量；演示环境使用 `demo` profile。
6. **文档位置**：`devlog.md` 仅存在于 `fix/d-membership-workflows`，未提交到 main；main 只包含代码修复提交 `19f8c08`。

## 七、复现命令

```bash
# 后端测试
mvn test -f backend/pom.xml

# 前端构建
cd frontend && npm run build

# 应用本轮新增迁移（示例）
mysql -u root ev_charging < database/migrations/20261122_identity_review_audit.sql

# 查看功能分支相对本轮 main 基线的代码差异（排除本文档）
git diff 8f90937...fix/d-membership-workflows -- . ':(exclude)devlog.md'
```
