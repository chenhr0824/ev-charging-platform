> 本文记录A独立开发阶段。当前身份接入和联调结果请查看同目录《A-D联调结果.md》。

# A 模块后端验收清单

日期为 2026-11-19。代码已保存到当前桌面项目。

## 交付范围

完成统一规范第3节列出的全部20个HTTP接口和第8节A模块跨模块Facade。前端页面属于下一阶段。

|接口|用途|
|---|---|
|GET /api/operators|keyword?、enabled?|
|POST /api/operators|operatorCode、operatorName、contactName?、contactPhone?、address?、remark?|
|PATCH /api/operators/{operatorId}|operatorName?、contactName?、contactPhone?、address?、enabled?、remark?|
|GET /api/stations|operatorId?、status?、keyword?|
|GET /api/stations/{stationId}|路径 ID|
|POST /api/stations|stationCode、operatorId、stationName、address、longitude、latitude、parkingSpaces、businessHours、parkingFeeStandard、contactPhone?、remark?|
|GET /api/stations/{stationId}/piles|status?、enabled?|
|POST /api/piles|pileCode、stationId、model、ratedPowerKw、gunCapacity、communicationProtocol、warrantyExpiresOn、commissionedOn?、remark?|
|GET /api/piles/{pileId}|路径 ID|
|GET /api/stations/{stationId}/guns|status?、available?|
|POST /api/guns|gunCode、pileId、gunNo、gunType、interfaceStandard、maxPowerKw、remark?|
|GET /api/guns/{gunId}|路径 ID|
|GET /api/piles/{pileId}/status-history|from?、to?|
|GET /api/guns/{gunId}/status-history|from?、to?|
|POST /api/piles/{pileId}/acceptances|protocolTestResult、protocolTestedAt、acceptanceResult、configSnapshot、acceptedAt、notes?|
|GET /api/piles/{pileId}/acceptances|分页|
|POST /api/asset-change-requests|targetType、targetId、changeType、requestedData、reason|
|GET /api/asset-change-requests|status?、targetType?、targetId?|
|POST /api/asset-change-requests/{requestId}/review|decision=APPROVE/REJECT、comment?；驳回必填|
|GET /api/assets/summary|operatorId?、stationId?|

## 实际测试

使用独立 MySQL Community 8.4.13 实例，完整执行初始化、事件回执迁移、1093条统一样例及verify_unified.sql。14项violation_count均为0。测试使用隔离数据目录和临时端口，实例已停止。

|测试类|测试数|失败|错误|跳过|
|---|---:|---:|---:|---:|
|AssetCatalogMysqlTest|8|0|0|0|
|AssetFacadeMysqlTest|7|0|0|0|
|AssetPhoneProtectorTest|2|0|0|0|
|AssetWorkflowMysqlTest|11|0|0|0|
|StationIntegrationTest|6|0|0|0|
|BootstrapIntegrationTest|2|0|0|0|

**合计36项测试通过。** 其中32项A业务/HTTP测试使用真实MySQL，2项电话加密单元测试，2项已有骨架测试使用H2。

覆盖资产建档、查询与分页、类型和字段白名单、电话密文、授权范围、公众访问限制、功率及容量、退役枪替换、验收、审核、自审拒绝、陈旧数据拒绝、心跳不干扰备注审核、事件重放、并发占枪唯一成功、外层事务失败时设备/版本/历史/回执回滚，以及故障优先级和单枪故障隔离。

HTTP测试经过Spring Security过滤链，使用测试身份和实际CSRF校验。测试调用真实Service和MySQL。D的真实登录会话与B/C实际Service的全链路调用，仍需组员接入联调。

## 本机开发库

通过DBeaver在localhost:3306的ev_charging中执行了新增回执表迁移。查询确认共43张基础表，asset_event_receipt当前0条。原42张业务表加1张支持表，统一样例总量仍为1093。

## 你如何验收

1. VS Code打开 backend/src/main/java/com/evcharging/assets/controller/AssetController.java，可查看20个路由。
2. 运行独立MySQL验收脚本，查看终端成功及backend/target/assets-mysql-*/results.txt。脚本会自行建独立实例、装载完整数据库与数据并停止实例。
3. 运行命令如下，路径替换为本机安装位置即可。

```powershell
python backend/src/test/python/run_assets_mysql.py --mysql-bin "C:\Program Files\MySQL\MySQL Server 8.4\bin" --maven "C:\Users\15990\Documents\Codex\2026-10-28\co\work\tools\apache-maven-3.9.11\bin\mvn.cmd"
```

4. 重启原来运行的后端，加载新增代码。公共登录由D提供，浏览器未登录访问业务接口应返回401。单独访问api/health只能验证数据库连通。
5. 需要真实登录演示时，由D将CurrentActor适配到AssetIdentityProvider。后台账号的运营商范围来自服务端，不能通过前端参数授予。

## 实现选择与配置

- 事件回执表持久化无变化刷新结果，保证稍后重复请求不会再次应用新业务事实。数据库迁移已加入init.sql；已有库只运行该迁移。
- D IdentityFacade在当前仓库尚未实现。提供AssetIdentityProvider适配接口，默认接受可信已认证AssetActor principal，或与已认证账号ID一致的Session属性assets.currentActor。此对接约定需D确认。
- 电话AES-GCM密钥通过ASSETS_PHONE_KEY传入（Base64编码32字节）。无配置时拒绝电话号码写入，其余功能可用。测试使用的固定密钥只存在于测试代码。
- 验收notes省略时写入默认非空说明，以兼容现有表约束。
- 验收配置和设备审计历史作为后台档案，公众OWNER/FLEET不可读取。已同步到接口规范实现补充。
- 所有MySQL连接按UTC解释和保存时间。状态更新与历史、来源回执加入调用方事务；B/C调用命令Facade前必须已开启事务。
- 新功能写入当前本地项目；远程PR需要在组内审阅后提交。

## 后续联调入口

- B注入AssetFacade.claimGun，建单失败必须让整个事务回滚；订单结束后调用refreshAvailability。
- C在同一事务中锁设备、写告警事实、调用refreshAvailability，不能直接修改A的状态表。
- E通过受权的场站归属字段查询；A不改写E的结算事实。
- D负责登录、权限及运营商范围映射，A通过适配接口使用可信身份。