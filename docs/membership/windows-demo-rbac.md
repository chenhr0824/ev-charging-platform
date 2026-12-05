# Windows 旧演示库授权修复

用于从统一旧样例初始化的本机演示库。团队或生产库中的角色授权由数据库负责人审核。停止连接目标库的 Spring Boot，保持 MySQL 服务运行。操作前确认选中的端口与稍后 Maven 的 JDBC URL 指向同一实例。

## 1. 配置只用于本次操作的 MySQL 登录路径

在仓库根目录打开 PowerShell 7。使用具备授权表读写及备份权限的 MySQL 管理账号，账号名可替换。密码在 mysql_config_editor 的提示中输入。

~~~powershell
$mysqlBin = 'C:\Program Files\MySQL\MySQL Server 8.4\bin'
$port = 3306
& (Join-Path $mysqlBin 'mysql_config_editor.exe') set --login-path=ev_demo_rbac --host=127.0.0.1 --user=root --password
~~~

## 2. 只读检查现有记录

~~~powershell
.\scripts\repair_demo_rbac.ps1 -LoginPath ev_demo_rbac -Port $port -MysqlBin $mysqlBin
~~~

核对 schema 为 ev_charging，端口和实例符合预期。检查三行账号 ID、账号类型、状态和角色。演示运维为 #43 demo_staff_03，平台管理员为 #44 demo_staff_04，普通车主为 #1 demo_owner_01。旧记录可能有 PLATFORM_3、PLATFORM_4 或空的业务权限列表。

## 3. 保存备份并执行一次修复

确认是本机演示库且身份一致后执行。

~~~powershell
.\scripts\repair_demo_rbac.ps1 -LoginPath ev_demo_rbac -Port $port -MysqlBin $mysqlBin -Apply
~~~

默认在 LOCALAPPDATA 下 EVChargingCourse\rbac-backups 新建时间戳目录，保存 before.tsv、rbac-data.sql 和 after.tsv。备份含 sys_role、sys_permission、sys_user_role、sys_role_permission 四张表的行，不读取或导出 sys_account 的密码字段。诊断和执行使用同一选定端口及已核对的实例标识。修复不清空数据库，事务只补齐三名预置用户的正式角色和权限，删除对应的旧占位绑定。可重复执行。

如遇账号校验失败、正式角色被停用，或补齐角色会扩大其他账号权限，修复事务拒绝执行。保留生成的备份和查询结果，交给库负责人审核。备份用于核对和制作定向回滚，已有库中不要整份覆盖导入。手工执行 SQL 文件时先以相同条件完成授权表备份，在同一 MySQL 会话设置 demo_rbac_backup_confirmed=1 和 demo_rbac_backup_server 为已备份的实例 UUID，再执行脚本。客户端须在遇到 SQL 错误时停止，勿使用 --force。

## 4. 通过启动前检查后再运行 Maven

每次更换实例或恢复演示备份后先运行检查。检查只读，发现旧权限会返回失败。在同一后端终端使用与检查相同的端口及库名。后端的连接账号使用实际已配置的应用用户。

~~~powershell
$ErrorActionPreference = 'Stop'
.\scripts\repair_demo_rbac.ps1 -LoginPath ev_demo_rbac -Port $port -MysqlBin $mysqlBin -CheckReady
$env:SPRING_PROFILES_ACTIVE = 'demo'
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:$port/ev_charging"
$env:SPRING_DATASOURCE_USERNAME = 'ev_charging_dev'
$credential = Read-Host '应用数据库密码' -AsSecureString
$env:SPRING_DATASOURCE_PASSWORD = [Net.NetworkCredential]::new('', $credential).Password
try {
    mvn -f backend/pom.xml spring-boot:run
} finally {
    Remove-Item Env:\SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue
}
~~~

另开终端进入 frontend，运行 npm ci 和 npm run dev。此归档声明 Node 24，安装和构建验收使用 Node 24。健康检查使用 http://localhost:8080/api/health。/actuator/health 的 401 或 403 不能作为数据库不可用的依据。

浏览器退出旧会话后分别用运维、管理员、普通车主登录。查看 /api/me 是否返回 OPS、ADMIN、OWNER 和对应权限。运维应可访问设施台账，管理员可访问资产变更审核及角色管理，普通车主访问后台仍会被拒绝。后端重启时保留同一个数据库，无需重复导入种子。手动 Maven 启动不会自动修改授权数据。项目 start_local.py 自己管理私有演示数据库，其启动时修复不会自动作用到另一个手动实例。

验收后可按需删除此次新增的登录路径。

~~~powershell
& (Join-Path $mysqlBin 'mysql_config_editor.exe') remove --login-path=ev_demo_rbac
~~~
