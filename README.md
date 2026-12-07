# 新能源汽车充电桩运营服务平台的设计与实现

五人协作的数据库课程设计。平台通过浏览器演示从查找可用充电枪、下单计费，到故障处置、月度结算和逐单对账的全过程。组员第一次加入时，先在下面找到自己认领的模块，用对应分支提交第一项工作。

## 业务开发统一入口

五个模块按 [全组统一业务与接口规范](docs/shared/业务接口规范.md) V1.0 并行开发。文档统一接口参数与响应、权限范围、状态流转、跨模块 Service、金额口径和各人交付标准。接口清单是待实现契约，不表示已经上线。先做通本模块一条核心业务，附自测记录提交 PR，再逐项联调。

数据库初始化和共用样例参照 [统一测试数据说明](docs/shared/统一测试数据说明.md)。

## 认领模块与开发分支

`main` 用于集成和答辩演示。A–E 从最新 `main` 各开一个功能分支，在自己的分支上开发并发起 Pull Request（PR）。下表列的是首次开发时要创建的分支名。请在自己的分支里把对应行的“待认领”改为姓名。

| 模块 | 首个开发分支 | 模块目录名 | 负责范围 | 认领人 |
| --- | --- | --- | --- | --- |
| A 场站与充电设施 | `feature/a-station-assets` | `assets` | 场站、桩、枪及状态历史；整合全局 UML 和建库脚本。 | 江忆南 |
| B 充电订单与计费 | `feature/b-order-billing` | `billing` | 启停充电、分时核价、支付与退款；验证并发占枪和回滚。 | 徐涛 |
| C 设备监控与故障工单 | `feature/c-monitoring` | `monitoring` | 采集、告警、派单与修复复核；汇总全组测试结果。 | 安家成 |
| D 用户与会员运营 | `feature/d-membership` | `membership` | 用户、车辆、余额与券；实现登录权限、公共导航和页面布局。 | 刘澈 |
| E 结算与对账 | `feature/e-settlement` | `settlement` | 分账、差异追溯、开票与红冲；整合小组报告、PPT 和答辩附件。 | 陈昊然 |

每人负责本模块的表、SQL、Java 接口、Vue 页面、测试和报告。五个人可以同时开工。共享的 Maven 工程、Vue 工程及依赖文件由组长协调一人先提交，其他成员可先写模块数据字典、用例和接口样例，使用同一组示例 ID 联调。

## 从克隆到第一次提交

以下命令可在 Windows CMD 或 PowerShell 中执行。**已克隆仓库的成员**直接进入自己的项目目录，从第 2 步开始。

1. 接受协作者邀请，在准备存放项目的目录执行：

   ```shell
   git clone https://github.com/chenhr0824/ev-charging-platform.git
   cd ev-charging-platform
   ```

2. 确认 `git status` 显示工作区干净，更新主分支并创建自己的分支。下面以 **B** 为例，其他成员将分支名换成认领表中对应的一项。若分支已在本地或远程存在，先执行 `git fetch origin`，再用 `git switch feature/b-order-billing` 切换过去。

   ```shell
   git switch main
   git pull --ff-only origin main
   git switch -c feature/b-order-billing
   git branch --show-current
   ```

3. 在 README 里填写认领人。确认当前分支名正确后提交并推送。后续提交时只暂存本次完成的文件，用 `git diff --staged` 核对内容。

   ```shell
   git add README.md
   git diff --staged
   git commit -m "docs(billing): 认领订单与计费模块"
   git push -u origin feature/b-order-billing
   ```

## 日常开发、评审与合并

| 时机 | 操作 |
| --- | --- |
| 选一个改动 | 一个 PR 完成一个可验证的目标，例如“同一把枪并发启动只能成功一次”。数据库约束、业务实现和对应测试可放在同一 PR。准备评审前推送分支，后续修改继续 `git push`。 |
| 同步其他人的改动 | 在自己的功能分支提交手头改动后，执行 `git fetch origin` 和 `git merge origin/main`。若出现冲突，用 `git status` 查看文件，与相关负责人确认应保留的内容，编辑后执行 `git add 文件路径`、`git commit`，复测并推送。 |
| 发起 PR | 在 GitHub 仓库选择 **Pull requests → New pull request**。**base 选 `main`，compare 选自己的功能分支**。正文写清改了什么、如何验证、影响哪些表或接口。页面改动附截图，数据库改动附 SQL 执行结果。 |
| 谁来检查 | 作者自测并回复评审意见。普通改动由另一名组员检查；涉及共享字段、状态或金额口径时，请实际调用该功能的成员核对。比如 B 修改退款金额，由 E 核对账期汇总。组长或当次负责集成的成员合并。 |
| 合并后继续开发 | 本地执行 `git switch main`、`git pull --ff-only origin main`。下一项工作从更新后的 `main` 新建分支，如 `feature/b-refund` 或 `fix/b-duplicate-payment`。已合并的远程分支可在 PR 页面删除。 |

提交信息格式为 `类型(模块): 完成了什么`。例如 `feat(billing): 保存峰谷分段费用`、`test(billing): 验证并发占枪`。用自己的 Git 身份提交，保留每位组员的工作记录。

## 工程框架与目录

**一个 Git 仓库、一个 Vue 前端、一个 Spring Boot 后端、一个 MySQL 数据库。** A–E 是同一应用内的五个业务模块，共用登录会话和数据库事务。浏览器通过 Axios 请求 `/api`，后端按 `Controller → Service → Mapper → MySQL` 处理；Controller 返回 DTO，Vue 负责展示。开发时由 Vite 代理接口，演示打包时可将前端构建产物放入 Spring Boot 的静态资源目录，由同一个 JAR 提供页面和接口。

工程骨架已包含前后端入口、健康检查和模块目录。业务表、登录和各模块页面随对应功能提交建立。模块目录名在各层统一使用 `assets`、`billing`、`monitoring`、`membership`、`settlement`。

| 位置 | 目录与内容 | 谁维护 |
| --- | --- | --- |
| `backend/` | 单个 Maven 工程。入口为 `src/main/java/com/evcharging/ChargingApplication.java`，配置在 `src/main/resources/application.yml`。 | 组长协调后端骨架和共用依赖。 |
| `backend/src/main/java/com/evcharging/` | 五个同级业务包，每个包内按需设 `controller/`、`service/`、`mapper/`、`dto/` 和 `entity/`。共享响应和异常处理放 `common/`，会话和权限配置放 `security/`。 | A–E 各管自己的包，D 维护登录和权限。 |
| `backend/src/main/resources/mapper/` | 每个模块一个子目录，XML 文件与 Java Mapper 对应。测试放在 `backend/src/test/java/com/evcharging/<模块>/`。 | 对应模块负责人。 |
| `frontend/` | 单个 Vue 工程。页面放 `src/views/<模块>/`，请求放 `src/api/<模块>.js`，共用 Axios 实例放 `src/api/http.js`。模块路由放 `src/router/modules/<模块>.js`，从 `src/router/index.js` 汇总。 | D 维护前端骨架、公共布局和路由入口；A–E 各管自己的页面、请求和路由文件。 |
| `database/` | `schema/<模块>.sql` 定义表和约束，`objects/<模块>.sql` 放视图、存储过程与触发器，`seed/<模块>.sql` 放测试数据，`queries/<模块>.sql` 放业务查询。统一入口为 `init.sql`。 | A 维护初始化顺序；各模块负责人提供自己的脚本和数据。 |
| `docs/` | `<模块>/` 放数据字典、局部 E-R 图、接口样例、查询计划和测试记录；`shared/` 放全局 UML、跨模块约定及汇总材料。 | A 汇总数据库设计，C 汇总测试结果，E 汇总报告与答辩材料。 |

**例：B 实现“开始充电”时改哪些文件？** 页面在 `frontend/src/views/billing/`，经 `src/api/billing.js` 调用 `POST /api/orders`。后端由 `billing/controller/ChargingOrderController.java` 接收请求，`billing/service/ChargingOrderService.java` 在同一事务中调用 A 的占枪方法并创建订单。订单写入由 `billing/mapper/ChargingOrderMapper.java` 和 `resources/mapper/billing/ChargingOrderMapper.xml` 完成。A 维护枪状态的更新规则，B 测试建单失败是否释放占用。

**并行开发的第一步。** 组长协调首个骨架 PR，统一 Maven 配置、后端入口、Vue 构建文件、开发代理及示例数据库配置。与此同时，A 给出场站、桩和枪的 ID，D 给出测试用户和车辆，B 给出订单与金额样例。C、E 可用这组数据先写查询和页面。骨架合并后，各分支同步 `main`，再用真实接口替换样例。

### Windows 本机演示和验收

在仓库根目录运行 `start-local.cmd`，或双击该文件。需要 Python 3.9+、JDK 17、Maven、Node.js 24、MySQL Server 和命令行客户端。脚本编译后端、按需安装前端依赖，并在独立目录初始化演示库。首次安装依赖需要联网或已有缓存。浏览器会打开登录页；在启动窗口按 Ctrl+C 可停止服务，后续启动复用数据。

```cmd
start-local.cmd
```

另开 CMD，在同一仓库目录执行以下验收。业务测试会在该演示库留下订单、钱包流水、券和验收样票。

```cmd
python scripts/test_local_database.py
python scripts/test_local_chain.py
python scripts/test_local_membership.py
python scripts/test_local_requests.py
python scripts/test_local_monitoring.py
python scripts/test_local_settlement.py
```

默认前端端口 5173，后端优先 8080，数据库端口 33319。前后端端口被占用时自动选择备选并打印地址。验收脚本从演示目录读取实际端口，监控工单脚本需要等待五分钟恢复观察。可以用 `EV_LOCAL_HOME`（英文路径）、`EV_LOCAL_DB_PORT`、`EV_LOCAL_API_PORT`、`EV_LOCAL_WEB_PORT` 指定目录或端口。日志与独立 MySQL 数据位于 `%LOCALAPPDATA%\EVChargingCourse`。当前本机验收使用 MySQL 8.0.44。

登录页提供五个演示账号，统一密码为 `Demo123!`。车主 `demo_owner_01`、车队 `demo_fleet_01`、场站运维 `demo_staff_03`、客服与结算专员 `demo_staff_02`、平台管理员 `demo_staff_04`。结算双签由管理员确认平台方、专员确认其授权运营商。

手动升级旧库前先备份。已有的全局峰平谷配置通过 `database/migrations/20261121_station_periods.sql` 迁移到每个场站，实名资料与新人券配置通过 `database/migrations/20261121_membership_enrollment.sql` 安装。监控历史使用 database/migrations/20261121_monitor_partitions.sql 保留原时间边界并增加桩号子分区。对旧统一演示数据可再执行 database/seed/upgrade_demo.sql 以补齐地图坐标、缺少的费率及新人券。

### Module A database upgrades

Back up the existing database before upgrading. Connect to the target database from the repository root and run `SELECT DATABASE();` to confirm the selected schema. Keep the database open in the same MySQL client session for the `SOURCE` commands below. Retain existing orders, alarms, acceptance records, device status history, and event receipts.

Check deployment records and the current schema. Apply only the pending A migrations in this order.

| Migration | Purpose and installation check |
| --- | --- |
| `database/migrations/20261119_assets_event_receipt.sql` | Creates `asset_event_receipt`. Check that the table exists with `SHOW CREATE TABLE asset_event_receipt;`. |
| `database/migrations/20261120_assets_support.sql` | Adds `asset_change_applied_snapshot`, `event_occurred_at`, device-scoped receipt indexes, and the gun lock index `idx_gun_pile_id`. Check the snapshot table, receipt column, both unique indexes `uk_asset_event_receipt_gun` and `uk_asset_event_receipt_pile`, and the lock index. |
| `database/migrations/20261120_assets_untimed_receipts.sql` | Clears legacy synthetic event times on recognized untimed receipts. Confirm execution in the deployment record. It adds no schema object and preserves genuine event times, receipt payloads, and creation times. |

Run `SOURCE` with each pending migration path in the table. Reserve `database/init.sql` for fresh databases. If an existing installation predates `idx_gun_pile_id`, run the updated support migration again before deploying the backend. Its guards add the missing index while keeping existing data. After the pending migrations, run `SOURCE database/objects/assets.sql;` in the selected database to reinstall A's views, procedure, and triggers.

Verify `v_station_facility_status`, `v_available_charging_gun`, `v_asset_status_history`, and `v_pile_warranty_due` with `SELECT … LIMIT 1`. Use `SHOW PROCEDURE STATUS` and `SHOW TRIGGERS` in the target database to check `sp_register_charging_gun`, `trg_gun_validate_insert`, `trg_gun_validate_update`, and `trg_pile_validate_capacity_power`. The A scripts operate in the selected schema. Follow each other module's installation instructions for its own objects.

On the first start of a fresh demo database, `scripts/start_local.py` loads the module scripts under `database/objects/` automatically. For a reused demo database, follow the upgrade steps above.
电站地图打开后自动展示账号可见的全部场站。可用滚轮或加减按钮缩放，按住地图拖动，点“显示全部”回到全景。20 个示例站使用固定的北京海淀模拟点位，详情显示地址和 GCJ-02 经纬度。点击地图上的站点编号可查看地址、营业时间、停车费、充电枪总数和可用数，并进入本站选枪。街道底图使用 OpenStreetMap，无需配置 Key。打开本机启动脚本会将 20 个示例站各补到至少三把枪。

手动升级旧库前先备份。已有的全局峰平谷配置通过 `database/migrations/20261121_station_periods.sql` 迁移到每个场站，实名和活动编号字段通过 `database/migrations/20261121_membership_enrollment.sql` 安装。监控历史使用 database/migrations/20261121_monitor_partitions.sql 保留原时间边界并增加桩号子分区。运行旧库升级时先确认已安装之前的 A 模块迁移，随后在所选库重新加载业务视图。对旧统一演示数据可再执行 database/seed/upgrade_demo.sql 以补齐地图坐标、缺少的费率及新人券。

旧演示库可在安装会员字段后单独执行 `database/seed/demo_welcome_coupon.sql`，仅补齐缺失的新人券活动。脚本可重复执行，已配置的活动及发券进度会保留。`start-local.cmd` 会自动检查会员字段并补齐演示活动。

旧库按顺序执行 `database/migrations/20261121_service_request.sql` 和 `database/migrations/20261122_direct_fault_reports.sql`，已有的订单报障和企业申请会保留。通过 `start-local.cmd` 启动的演示库会自动应用这两项迁移。

### 手动分步启动（Windows CMD）

A 模块演示库可先用 [Windows A 启动检查](docs/assets/windows-acceptance.md) 核对数据库对象，再以 demo profile 启动。

在仓库根目录打开两个终端。运行 `java -version`、`mvn -v`、`node -v`，确认 Maven 使用 JDK 17、Node 为 24。骨架固定 Spring Boot 3.5.16、MyBatis Starter 3.0.5；前端用 `package-lock.json` 锁定版本。

1. **初始化本地数据库。** 启动本机 MySQL 8.0.44，用有建库权限的账号登录。在仓库根目录运行 `mysql -u root -p`，进入 MySQL 提示符后执行 `SOURCE database/init.sql`。脚本已整合 A–E 的 46 张基础表、跨模块外键和快照保护触发器，首次在空库执行，不是可反复运行的增量迁移脚本。随后按 [统一测试数据说明](docs/shared/统一测试数据说明.md) 导入 `database/seed/unified.sql` 并执行 `database/seed/verify_unified.sql`。为应用准备一个能访问该库的本地账号。

   For a fresh demo database, run the following in one MySQL client session from the repository root. `init.sql` creates and selects `ev_charging` and loads all three A migrations.

   ```sql
   SOURCE database/init.sql;
   SOURCE database/seed/unified.sql;
   SOURCE database/seed/verify_unified.sql;
   SOURCE database/seed/membership_rbac.sql;
   SOURCE database/objects/assets.sql;
   ```

   The fixture verification should report zero violations for all 14 checks. The RBAC seed enables demo sign-in. Follow each module owner's installation instructions for its remaining SQL objects when starting manually.

2. **启动后端。** 在第一个 CMD 设置本机连接信息，替换示例中的用户名和密码后再执行。环境变量仅在当前窗口生效。

   ```cmd
   set "SPRING_DATASOURCE_URL=jdbc:mysql://localhost:3306/ev_charging"
   set "SPRING_DATASOURCE_USERNAME=你的本机数据库用户名"
   set "SPRING_DATASOURCE_PASSWORD=你的本机数据库密码"
   mvn -f backend/pom.xml spring-boot:run
   ```

3. **启动前端。** 在第二个 CMD 从仓库根目录执行：

   ```cmd
   cd frontend
   npm ci
   npm run dev
   ```

4. **检查基础连通性。** 打开 http://localhost:5173/ 并点击“检查连接”。页面经 Axios 和 Vite 代理访问 `GET /api/health`，MyBatis 通过连接池在配置的数据库执行 `SELECT 1`。显示“后端已响应，数据库查询成功”即完成联调；若收到 HTTP 503，检查 MySQL 服务、库名、账号与密码。从浏览器直接打开 http://localhost:8080/api/health 可单独验证后端。

   如果本机 8080 已被占用，在后端 CMD 执行 `set "SERVER_PORT=18083"`，在前端 CMD 执行 `set "API_PROXY_TARGET=http://127.0.0.1:18083"`，再分别启动两个服务。

5. **提交前自测。** 根目录执行 `mvn -f backend/pom.xml test`。骨架集成测试通过测试专用 H2 验证 Spring Security、接口和 MyBatis XML 映射；真实 MySQL 的版本、事务及 SQL 兼容性仍以第 4 步和各模块的 MySQL 测试为准。在 `frontend/` 执行 `npm run build` 验证生产构建。

**手动 Maven 启动前的旧演示库检查。** 使用 [Windows 演示授权修复说明](docs/membership/windows-demo-rbac.md) 先审核实际库的账号授权。旧库出现 PLATFORM_3、PLATFORM_4 时，按说明备份并执行一次性修复，然后再启动后端。

**验收登录（仅演示库）。** 导入统一数据后，按 [D 模块自测记录](docs/membership/业务自测记录.md) 导入 `database/seed/membership_rbac.sql`，并在后端启动前执行 `set "SPRING_PROFILES_ACTIVE=demo"`。打开前端 `/login`，用演示账号检查登录、刷新恢复和退出。

首页、静态资源、联调检查及登录所需的接口允许匿名访问，登录请求仍需 CSRF。业务接口由 Spring Security 保护，各模块通过 `IdentityFacade` 校验业务权限和数据范围。各模块将自己的路由写为 `frontend/src/router/modules/<模块>.js`，默认导出 Vue Router 路由数组，公共路由入口会自动加载。

### D 会员后端与联调

会员资料、车辆绑定、钱包流水、车队额度、优惠活动及授权管理的 HTTP 接口见[业务接口规范第 6 节](docs/shared/业务接口规范.md)。`frontend/src/api/membership.js` 封装请求，注册、实名、钱包、车队、券与角色页面通过同一会话访问接口。

- 资料和车牌写入使用 AES-GCM 加密及 HMAC-SHA-256 检索。运行进程需从环境变量 `EV_PII_ENCRYPTION_KEY`、`EV_PII_HMAC_KEY` 读取各自的 Base64 编码 32 字节密钥；未配置时相关敏感字段写入不可用。不要把密钥写入配置文件或日志。使用统一样例时必须与该样例的密钥和规范化方式一致，否则既有密文无法解密、车牌去重也无法正确匹配；换钥需先设计迁移。
- 充值为模拟入账，默认关闭；`demo` profile 显式启用，仅用于隔离演示库，不涉及真实收款。`MemberFacade` 的开充额度、用券和余额扣退必须加入调用方的 `READ_COMMITTED` 事务；B 需按共享规范持有前序资源锁、校验交易事实并负责金额上限，任何一步失败整笔回滚。
- 车队账号只能管理自身车队；当前 ADMIN 的跨车队访问要求明确配置 `allOperators=true`。现有模型没有运营商到车队的授权映射，限制在部分运营商的 ADMIN 不能据此推导可管理的车队范围，需后续协调数据模型。
- 零元订单直接完成结算并保留未用券，正金额订单按实际抵扣金额核销一次。

真实 MySQL 集成测试仅在设置 `EV_TEST_MYSQL_URL` 时启用，并要求同时提供 `EV_TEST_MYSQL_USER`、`EV_TEST_MYSQL_PASSWORD`、`EV_TEST_MYSQL_DATADIR` 和 `EV_TEST_MYSQL_UUID`。测试会校验实例路径及 UUID 并修改测试数据，只能对按[统一测试数据说明](docs/shared/统一测试数据说明.md)初始化并导入 D 授权的独立临时 MySQL 8.0.x 或 8.4.x 实例运行；还需为测试进程设置与演示样例匹配的两个敏感字段密钥环境变量。未设置测试 URL 时这些 MySQL 测试会跳过。

## 统一技术栈

| 层次 | 开源选型 | 许可证／说明 |
| --- | --- | --- |
| 后端 IDE | IntelliJ IDEA Community Edition | Apache-2.0；不要使用 Ultimate |
| 前端 IDE | VSCodium | MIT；严格开源的 VS Code 发行版 |
| 数据库工具 | DBeaver Community | Apache-2.0；替代 IDEA Ultimate 数据库工具或 Navicat |
| JDK | Eclipse Temurin 17 | OpenJDK，GPLv2 + Classpath Exception |
| 后端框架 | Spring Boot 3.5.x | Apache-2.0，保持不变 |
| 构建工具 | Apache Maven | Apache-2.0，保持不变 |
| 数据访问 | MyBatis + XML Mapper | Apache-2.0，保持不变 |
| 数据库 | MySQL Community Server 8.0.44 | GPLv2；不要使用 MySQL Enterprise |
| 前端 | Node.js 24 LTS + Vue 3 + Vite | 开源，保持不变 |
| UI 与图表 | Element Plus + ECharts | MIT / Apache-2.0，保持不变 |
| 路由与请求 | Vue Router + Axios | MIT，保持不变 |
| 登录权限 | Spring Security + Session + RBAC | Apache-2.0，保持不变 |
| 参数校验 | Hibernate Validator | 开源，保持不变 |
| 测试 | JUnit 5 + Spring Boot Test | 开源，保持不变 |
| 版本管理 | Git | GPLv2；本地 Git 足够完成版本记录 |

## 五个模块怎样联调

以一次充电为例，A 提供可用枪，D 提供用户和车辆，B 创建订单并占用枪。结束充电后，B 按峰平谷时段核价，记录实付与退款，E 按账期对账。充电期间发现设备故障时，C 登记告警、派发工单，并与 A 同步设备状态。

| 模块 | 核心规则 | 与其他模块交接什么 |
| --- | --- | --- |
| A 场站与设施 | 场站下有桩，桩下有枪。单枪最大功率不能超过所属桩额定功率，每次状态变化都要留痕。 | 给 B、C 提供稳定的桩 ID、枪 ID 和状态更新方法。B 负责占用与释放，C 上报故障与恢复，A 统一维护设备状态历史。 |
| B 订单与计费 | 同一枪同一时刻最多有一笔进行中订单。结束时保存分段电量、适用单价和费用明细，以便复核历史账单。 | 启动时与 A 原子地完成占枪和建单。支付时与 D 对接余额、券和支付流水。向 E 提供订单、费用、实付和退款明细。 |
| C 监控与工单 | 根据心跳和模拟采集数据识别异常。一个告警可多次派单，工单闭环并复核设备正常后才解除告警。 | 使用 A 的设备 ID。定时检查心跳与工单时限，向 A 同步离线、故障和恢复结果。 |
| D 用户与会员 | 一个用户可绑定多辆车。核销优惠券时校验有效期、适用场站和使用门槛，防止重复扣款或用券。 | 给 B 提供用户、车辆、余额和券的校验与变更方法。为各模块提供登录、会话、角色校验和公共导航。 |
| E 结算与对账 | 同一运营商、场站、账期只生成一张结算单。差异定位到订单，双方确认后调整。开票有金额上限，红冲保留原票。 | 使用 A 的场站归属和 B 的历史费用、支付、退款记录。对账结果能从汇总金额追溯到原始订单。 |

## 接口与编码规范

完整开发契约见 [全组统一业务与接口规范](docs/shared/业务接口规范.md)，以下保留公共规则与简例。接口为待实现约定；更改共享字段、枚举或金额含义时，提交方同步更新规范、样例和调用方。

### 命名、SQL 与数据类型

| 位置 | 写法 | 示例 |
| --- | --- | --- |
| Java | 类用大驼峰，方法和字段用小驼峰，枚举常量用大写下划线。Controller 接收并校验请求，Service 处理业务与事务，Mapper 访问数据库。 | `ChargingOrderService.startCharging()`、`gunId`、`CHARGING` |
| Vue | 组件文件用大驼峰，变量和函数用小驼峰。请求集中在模块 API 文件，页面负责展示与交互。 | `ChargingOrderList.vue`、`listOrders()` |
| MySQL | 表、列和索引用小写下划线，SQL 关键字大写。主键用 `id`，外键用被引用实体名加 `_id`。 | `charging_order.gun_id` 引用 `charging_gun.id` |
| MyBatis | Mapper 方法名与 XML 语句的 `id` 对应，参数用 `#{...}` 绑定。动态排序字段从后端固定列表选择。 | `WHERE gun_id = #{gunId}` |
| JSON | 字段名用小驼峰，数据库列通过显式别名或结果映射转换。ID 在接口中统一用字符串，避免浏览器处理大整数时丢失精度。 | SQL 的 `gun_id` 对应 JSON 的 `"gunId": "301"` |

- 金额单位为元，用 MySQL `DECIMAL` 和 Java `BigDecimal`。实付金额保留两位，接口传 `"12.50"`。计费单价单独保留更高精度，按统一核价规则舍入。电量使用 kWh，功率使用 kW，字段名标明单位，如 `energyKwh`、`powerKw`。
- 接口时间传带时区的 ISO 8601 字符串，如 `2026-11-15T09:30:00+08:00`。场站分时计价和账期按北京时间解释，时间区间统一为左闭右开，避免零点或峰谷交界重复计费。
- 枪状态统一为 `IDLE`（空闲）、`OCCUPIED`（占用）、`FAULT`（故障）、`OFFLINE`（离线）。结束订单时检查当前设备状态，避免覆盖故障或离线标记。

### HTTP 接口

接口前缀统一为 `/api`，资源路径使用小写复数，多词用短横线。查询用 `GET`，创建或执行业务动作用 `POST`，部分更新用 `PATCH`。有请求体时使用 `application/json`。分页参数统一为 `page`（从 1 开始）和 `pageSize`（默认 20，最大 100）。

| 请求示例 | 提供方 | 用途 |
| --- | --- | --- |
| `GET /api/stations/12/guns?status=IDLE&page=1&pageSize=20` | A | 返回该场站可启动的空闲枪，分页数据含 `items`、`total`、`page`、`pageSize`。 |
| `POST /api/orders` | B | 登录车主选择枪和车辆，创建订单。用户身份取自 Session，后端同时校验车辆归属、余额和枪状态。 |
| `GET /api/alarms?pileId=21&page=1` | C | 运维人员按桩查看告警及处理状态。 |
| `GET /api/me/coupons?page=1` | D | 查询当前登录用户的优惠券。 |
| `GET /api/settlements/501/differences?page=1` | E | 在授权范围内查询结算差异及对应订单。 |

**联调示例：创建充电订单。** B 负责接口，前端传枪和车辆，后端生成订单 ID。A 的占枪与 B 的建单放在同一事务中，用带状态条件的更新确保只有一个请求能占到枪。任一步失败，整笔事务回滚。

```http
POST /api/orders
Content-Type: application/json

{"gunId":"301","vehicleId":"82"}
```

创建成功返回 HTTP `201`（仅摘录关键字段，完整 Order 见统一业务接口规范）：

```json
{"code":"OK","message":"充电已开始","data":{"id":"10086","gunId":"301","status":"CHARGING"}}
```

如果另一笔订单已占用该枪，返回 HTTP `409`。前端展示提示并刷新可用枪列表：

```json
{"code":"GUN_UNAVAILABLE","message":"该充电枪当前不可用，请重新选择","data":null}
```

其他常用状态为 `200` 成功、`400` 参数错误、`401` 会话缺失或失效、`403` 权限不足、`404` 资源不存在、`500` 服务异常。前端根据 HTTP 状态与稳定的 `code` 处理结果。列表无匹配项仍返回 `200` 和空的 `items` 数组。

### 会话与事务

- **会话与权限**　前端通过同源 `/api` 发送请求，开发时由 Vite 代理给后端。修改数据的请求按 Spring Security 配置携带 CSRF 令牌。后端校验角色及数据归属，车主仅能查询自己的订单，车队仅能查看本车队数据。手机号、车牌加密存储、脱敏展示，导出另外检查权限。
- **事务与测试**　多表操作由 Service 统一管理事务。两笔请求同时启动同一把枪时，验收结果是仅有一笔成功。余额支付失败时，扣款、用券与支付流水一起回滚。E 按订单逐笔核对部分支付和退款后再汇总，避免多条支付记录重复计算订单电量。

## 合并前怎样验收

按本次改动选择相关检查，在 PR 中记录命令和实际结果。共用一套虚构测试数据，先约定场站、枪、车辆、用户和订单 ID，避免每人独立演示成功后仍无法联调。

| 改动 | 验证方法 | 应观察到的结果 |
| --- | --- | --- |
| 表、约束、视图或存储程序 | 在独立测试库执行初始化脚本和本模块查询，检查行数、关联结果与约束；涉及优化时保存 `EXPLAIN`。 | 脚本能从空库执行，跨表查询没有漏项或重复计数，非法记录按设计被拒绝。 |
| 后端业务 | 从根目录运行 `mvn -f backend/pom.xml test`，测试使用独立测试库。涉及余额、枪状态等多表写入时增加失败路径。 | 例如两个请求争用一把空闲枪，恰有一个返回 201，另一个返回 409，库里只有一笔进行中订单。 |
| 页面或接口 | 在 `frontend/` 运行 `npm run build`，再用浏览器按对应角色操作页面，在开发者工具核对请求、响应和会话。 | 正常、空数据、错误提示均可辨认。刷新后数据与数据库一致，越权访问被后端拒绝。 |
| 跨模块流程 | A、D 准备可用枪、车主、车辆和余额，B 创建并结清订单，E 查该订单结算明细。C 另用一把枪模拟故障及修复。 | 同一订单的电量、实付和退款可追溯；故障枪无法启动，工单复核通过后状态正确恢复。 |

## 数据库课设要交付什么

以下数量综合充电桩任务书第 3、4 节及小组报告模板。同一项成果可以同时满足两份材料的要求。

| 范围 | 交付内容 |
| --- | --- |
| 每个模块 | 完成用例、局部 E-R 图、数据字典、关系模式和物理设计。标明主外键、函数依赖、第三范式、类型精度及约束。提交可执行 DDL，每张表至少 20 条测试数据。 |
| 每条业务线 | 至少 3 条业务 SQL，每条给出至少 2 种实现，对比结果与执行效率。至少设计 3 个实用视图、1 个存储过程和 1 个触发器，说明用途。 |
| 全组汇总 | 五条业务线中至少有 5 条查询各关联 3 张或更多表。给出至少 4 个索引设计，说明适用查询并用 `EXPLAIN` 核对执行计划。合并全局 UML 类图和建库脚本。 |
| 测试与保护 | 持久层覆盖增删改查、分页和批量写入。用并发占枪、重复支付、失败回滚和越权访问验证完整性。说明敏感数据保护、全量与增量备份周期、恢复目标及演练过程。 |
| 报告与答辩 | 小组整理设计、代码、测试和安全说明，提交 PPT 与包含全员发言的 5 分钟答辩录像。每位成员按个人模板撰写并提交 PDF。 |

## 工程参考

- 项目说明、环境准备及本地启动的组织方式参考 [Spring PetClinic](https://github.com/spring-projects/spring-petclinic#readme)。
- 功能分支、Pull Request、评审和合并的流程参考 [GitHub Flow](https://docs.github.com/en/get-started/using-github/github-flow)。分支名、目录和接口示例由本组按课设需要约定。


## 本地 A＋D 联调版

A后端已接入D真实身份服务，执行结果和启动步骤见 docs/assets/A-D联调结果.md。演示RBAC补齐ADMIN的assets:write权限，与统一接口规范保持一致。

### 车主与企业服务

登录后打开“报障、评价与企业申请”。车主选择本人订单报障，运维按运营商范围回复。已支付订单支持一次 1–5 星评价。企业可以申请对公结算或专属价格，平台管理员审批，企业可查看回复。企业协议的价格和结算周期由双方另行约定，审批本身不改变已有账单。

地图页保留全部场站坐标。选中站点后点“查看本站街道地图（OpenStreetMap）”即可查看免 Key 的在线底图，需要网络。转换显示坐标时保留数据库原值。未启用在线地图时仍可选站开充。

差异调账脚本在新演示库的十月账期核对 90 元基础应结、调减 2 元、双签后 88 元，并测试开票上限。已完成旧版十月账期的演示库可保留，使用新的空 EV_LOCAL_HOME 运行该场景。

### C 模块讲解与复测入口

- [完整流程与代码讲解](docs/monitoring/流程与代码讲解.md)：按页面、接口、Service、Mapper 和数据库讲一遍故障维修流程。
- [本轮完成记录](docs/monitoring/本轮完成记录.md)：本轮修复、验证范围与提交状态。
- 已有演示库使用 start-local.cmd 会自动安装 C 的状态保护迁移；手动维护的库执行 database/migrations/20261207_monitoring_guard.sql。
