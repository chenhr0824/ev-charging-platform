# Windows A 模块启动检查

本机演示使用现有 demo profile，令 #44 获得全运营商范围，#43 仅获得运营商 #1。业务权限来自 RBAC。请使用本机演示身份和正确数据库，保持其他环境的范围配置。

先停止连接目标库的应用，并用 MySQL Config Editor 配置具有检查、备份及 DDL 权限的独立登录路径。密码在交互提示中输入。在项目根目录执行：

~~~powershell
$mysqlBin = 'C:\Program Files\MySQL\MySQL Server 8.4\bin'
& (Join-Path $mysqlBin 'mysql_config_editor.exe') set --login-path=ev_assets_dba --host=127.0.0.1 --user=root --password
.\scripts\start_assets_demo.ps1 -LoginPath ev_assets_dba -Port 3306
~~~

显示缺失对象时，核对输出的 schema、端口和实例 UUID。确认是维护窗口中的目标库，再执行：

~~~powershell
.\scripts\start_assets_demo.ps1 -LoginPath ev_assets_dba -Port 3306 -InstallPending
~~~

脚本备份现有 A 表和视图，并单独记录现有注册存储过程，再按 README 的顺序加载已发布的 A 迁移与对象脚本。备份默认写入 LOCALAPPDATA 下 EVChargingCourse\assets-backups。DDL 分步执行，若中断，先查看错误和已完成对象，再决定重试。现有订单、会员、权限和结算记录无需重新导入，也不要在现有库执行 init.sql 或 unified.sql。

使用实际应用账号启动 Spring Boot，密码只在终端提示时输入。请保留当前库使用的 ASSETS_PHONE_KEY 和其他现有敏感字段密钥环境变量。

~~~powershell
.\scripts\start_assets_demo.ps1 -LoginPath ev_assets_dba -Port 3306 -StartBackend -AppUser ev_charging_dev
~~~

另开终端进入 frontend 用 npm ci 和 npm run dev 启动，Node 版本按 package.json。登录后检查 /api/me 的管理员 allOperators 为 true，运维 operatorIds 包含 1。比较 /api/stations 和 /api/assets/summary 与同一实例的业务数据。OpenStreetMap 瓦片需网络连接。即使瓦片不可用，场站标记及详情仍可使用，可在地图重试当前底图。
