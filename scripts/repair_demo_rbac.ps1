[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$LoginPath,
    [ValidateRange(1,65535)][int]$Port = 3306,
    [string]$MysqlBin = 'C:\Program Files\MySQL\MySQL Server 8.4\bin',
    [string]$BackupRoot = (Join-Path $env:LOCALAPPDATA 'EVChargingCourse\rbac-backups'),
    [switch]$Apply,
    [switch]$CheckReady
)

$ErrorActionPreference = 'Stop'
if ($Apply -and $CheckReady) { throw 'Run -Apply and -CheckReady separately.' }
if ($LoginPath -notmatch '^[A-Za-z0-9._-]+$') { throw 'Invalid MySQL login path.' }
$mysql = Join-Path $MysqlBin 'mysql.exe'
$dump = Join-Path $MysqlBin 'mysqldump.exe'
$connection = @('--no-defaults', "--login-path=$LoginPath", '--protocol=TCP', '--host=127.0.0.1',
                "--port=$Port", '--default-character-set=utf8mb4')
$repairDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'database\repairs'
$audit = Get-Content -Raw -Encoding UTF8 (Join-Path $repairDir 'demo_rbac_audit.sql')

function Invoke-RbacQuery([string]$Sql) {
    $rows = & $mysql @connection '--connect-timeout=5' '--batch' '--database=ev_charging' "--execute=$Sql"
    if ($LASTEXITCODE -ne 0) { throw "MySQL command failed (exit $LASTEXITCODE)." }
    $rows
}

$before = @(Invoke-RbacQuery $audit)
$before | Write-Output
if ($CheckReady) {
    $tab = [char]9
    $expected = @(
        @{ Start = "1" + $tab + "demo_owner_01" + $tab + "OWNER"; Role = 'OWNER'; Permissions = @('assets:read','membership:self') },
        @{ Start = "43" + $tab + "demo_staff_03" + $tab + "STAFF"; Role = 'OPS'; Permissions = @('assets:read','assets:write','monitoring:read') },
        @{ Start = "44" + $tab + "demo_staff_04" + $tab + "STAFF"; Role = 'ADMIN'; Permissions = @('assets:read','assets:write','assets:review','security:manage','billing:manage','settlement:read') }
    )
    foreach ($account in $expected) {
        $matchedRows = @($before | Where-Object { $_.StartsWith($account.Start + $tab) })
        if ($matchedRows.Count -ne 1) { throw ('Demo account identity mismatch for ' + $account.Role + '.') }
        $cells = $matchedRows[0] -split $tab
        $grants = $cells[6] -split ','
        if ($cells[3] -ne 'ACTIVE' -or ($cells[4] -split ',') -cnotcontains $account.Role -or
            @($account.Permissions | Where-Object { $_ -cnotin $grants }).Count -ne 0) {
            throw ('Demo grants are incomplete for ' + $account.Role + '. Review the audit before starting Maven.')
        }
    }
    Write-Output 'Demo accounts and required permissions are ready for manual startup.'
    return
}
if (-not $Apply) { return }

$instance = $before[1] -split "\t"
if ($instance.Count -ne 4 -or $instance[0] -ne 'ev_charging' -or
    $instance[3] -notmatch '^[0-9a-fA-F-]{36}$') { throw 'Unable to verify the target MySQL instance.' }
$folder = Join-Path $BackupRoot ("demo-rbac-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + "-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $folder | Out-Null
$before | Set-Content -Encoding UTF8 (Join-Path $folder 'before.tsv')
$backup = Join-Path $folder 'rbac-data.sql'
$dumpOptions = @('--single-transaction', '--no-tablespaces', '--set-gtid-purged=OFF',
                 '--skip-lock-tables', '--skip-add-drop-table', '--no-create-info', '--skip-triggers',
                 "--result-file=$backup", 'ev_charging', 'sys_role', 'sys_permission',
                 'sys_user_role', 'sys_role_permission')
& $dump @connection @dumpOptions
if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $backup) -or (Get-Item -LiteralPath $backup).Length -eq 0) {
    throw 'RBAC backup did not complete. Repair was not attempted.'
}
Write-Output "RBAC backup created at $folder"
$repair = Get-Content -Raw -Encoding UTF8 (Join-Path $repairDir 'demo_rbac_repair.sql')
Invoke-RbacQuery ("SET @demo_rbac_backup_confirmed=1, @demo_rbac_backup_server='" + $instance[3] + "';" + $repair)
$after = @(Invoke-RbacQuery $audit)
$after | Set-Content -Encoding UTF8 (Join-Path $folder 'after.tsv')
$after | Write-Output
