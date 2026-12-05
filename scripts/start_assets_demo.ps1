[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$LoginPath,
    [ValidateRange(1,65535)][int]$Port = 3306,
    [string]$MysqlBin = 'C:\Program Files\MySQL\MySQL Server 8.4\bin',
    [string]$BackupRoot = (Join-Path $env:LOCALAPPDATA 'EVChargingCourse\assets-backups'),
    [switch]$InstallPending,
    [switch]$StartBackend,
    [string]$AppUser
)
$ErrorActionPreference = 'Stop'
if ($LoginPath -notmatch '^[A-Za-z0-9._-]+$') { throw 'Invalid MySQL login path.' }
if ($StartBackend -and -not $AppUser) { throw 'Specify -AppUser to start the backend.' }
$repo = Split-Path -Parent $PSScriptRoot
$mysql = Join-Path $MysqlBin 'mysql.exe'
$dump = Join-Path $MysqlBin 'mysqldump.exe'
$connection = @('--no-defaults',"--login-path=$LoginPath",'--protocol=TCP','--host=127.0.0.1',
                "--port=$Port",'--default-character-set=utf8mb4')
function Invoke-AssetSql([string]$Sql) {
    $rows = & $mysql @connection '--database=ev_charging' '--batch' '--skip-column-names' "--execute=$Sql"
    if ($LASTEXITCODE -ne 0) { throw "MySQL command failed (exit $LASTEXITCODE)." }
    $rows
}
$instance = Invoke-AssetSql 'SELECT @@server_uuid'
if ($instance -notmatch '^[0-9a-fA-F-]{36}$') { throw 'Unable to verify MySQL instance.' }
Write-Output "MySQL 127.0.0.1:$Port / ev_charging / $instance"
$baseTables = @('operator','station','charging_pile','charging_gun','pile_acceptance','asset_change_request')
$receiptTables = @('asset_event_receipt','asset_change_applied_snapshot')
$views = @('v_station_facility_status','v_available_charging_gun','v_asset_status_history','v_pile_warranty_due')
$wanted = $baseTables + $receiptTables + $views
function Read-Objects {
    Invoke-AssetSql "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()"
}
function Get-MissingObjects {
    $objects = @(Read-Objects)
    $wanted | Where-Object { $_ -notin $objects }
    $probe = Invoke-AssetSql @'
SELECT
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
            AND table_name='asset_event_receipt' AND column_name='event_occurred_at'),
    (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE()
        AND ((table_name='charging_gun' AND index_name='idx_gun_pile_id')
          OR (table_name='asset_event_receipt' AND index_name IN ('uk_asset_event_receipt_gun','uk_asset_event_receipt_pile')))),
    (SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE()
        AND trigger_name IN ('trg_gun_validate_insert','trg_gun_validate_update','trg_pile_validate_capacity_power')),
    EXISTS (SELECT 1 FROM information_schema.routines WHERE routine_schema=DATABASE()
        AND routine_name='sp_register_charging_gun' AND routine_type='PROCEDURE')
'@
    if ($probe -ne "1$([char]9)3$([char]9)3$([char]9)1") { 'A receipt column, lock indexes, triggers or registration procedure' }
}
$missing = @(Get-MissingObjects)
if ($missing.Count) {
    Write-Output ("Missing A objects: " + ($missing -join ', '))
    if (-not $InstallPending) { throw 'A database objects are incomplete. Review the target and use -InstallPending in a maintenance window.' }
    $existing = @(Read-Objects)
    if (@($baseTables | Where-Object { $_ -notin $existing }).Count) {
        throw 'Core tables are missing. Confirm the selected database and deployment version.'
    }
    $folder = Join-Path $BackupRoot ("assets-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + "-" + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Force -Path $folder | Out-Null
    $backup = Join-Path $folder 'assets.sql'
    $dumpObjects = @($wanted | Where-Object { $_ -in $existing })
    & $dump @connection '--single-transaction' '--no-tablespaces' '--set-gtid-purged=OFF' "--result-file=$backup" ev_charging @dumpObjects
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $backup) -or (Get-Item -LiteralPath $backup).Length -eq 0) {
        throw 'A backup did not complete. No migration was started.'
    }
    if ((Invoke-AssetSql 'SELECT @@server_uuid') -ne $instance) { throw 'The target instance changed after backup.' }
    $procedure = Invoke-AssetSql "SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE() AND routine_name='sp_register_charging_gun'"
    if ($procedure -eq '1') {
        $definition = Invoke-AssetSql 'SHOW CREATE PROCEDURE sp_register_charging_gun'
        if ($definition -notmatch 'CREATE.+PROCEDURE') { throw 'Unable to back up the registration procedure. No migration was started.' }
        $definition | Set-Content -Encoding UTF8 (Join-Path $folder 'sp_register_charging_gun.tsv')
    }
    Write-Output "A backup created at $folder"
    Push-Location $repo
    try {
        foreach ($file in @('database/migrations/20261119_assets_event_receipt.sql',
                            'database/migrations/20261120_assets_support.sql',
                            'database/migrations/20261120_assets_untimed_receipts.sql',
                            'database/objects/assets.sql')) {
            if ((Invoke-AssetSql 'SELECT @@server_uuid') -ne $instance) { throw 'The target instance changed during migration.' }
            Invoke-AssetSql "source $file"
        }
    } finally { Pop-Location }
    $missing = @(Get-MissingObjects)
    if ($missing.Count) { throw ("A database checks still failed: " + ($missing -join ', ')) }
}
Write-Output 'A database check passed.'
if (-not $StartBackend) { return }
$secret = Read-Host 'Application database password' -AsSecureString
$env:SPRING_DATASOURCE_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:$Port/ev_charging?connectionTimeZone=UTC"
$env:SPRING_DATASOURCE_USERNAME = $AppUser
$env:SPRING_PROFILES_ACTIVE = 'demo'
$env:SERVER_ADDRESS = '127.0.0.1'
try {
    & mvn -f (Join-Path $repo 'backend/pom.xml') spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw "Maven failed (exit $LASTEXITCODE)." }
} finally { Remove-Item Env:\SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue }
