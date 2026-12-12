param(
    [string]$Db = "legal_e2e",
    [string]$SourceDb = "legal_test",
    [string]$Mysql = "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe",
    [string]$DbUser = $(if ($env:LEGAL_DB_USER) { $env:LEGAL_DB_USER } else { "root" }),
    [string]$DbPassword = $(if ($env:LEGAL_DB_PASSWORD) { $env:LEGAL_DB_PASSWORD } else { "root" })
)

$ErrorActionPreference = "Stop"
$env:MYSQL_PWD = $DbPassword
$backend = Split-Path -Parent $PSScriptRoot
$migrationDir = Join-Path $backend "backend\legal-data-mysql\src\main\resources\db\mysql"

if (-not (Test-Path $Mysql)) { throw "mysql.exe not found: $Mysql" }

& $Mysql "--user=$DbUser" -e "DROP DATABASE IF EXISTS ``$Db``; CREATE DATABASE ``$Db`` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;"
if ($LASTEXITCODE -ne 0) { throw "create database failed" }

Get-ChildItem $migrationDir -Filter "V*.sql" | Sort-Object Name | ForEach-Object {
    $path = $_.FullName.Replace('\', '/')
    & $Mysql "--user=$DbUser" $Db -e "source $path"
    if ($LASTEXITCODE -ne 0) { throw "migration failed: $($_.Name)" }
    Write-Host "applied $($_.Name)"
}

# 仅复制管理员引导账号（不复制任何任务/文书/指南等业务演示数据）。
$bootstrap = "INSERT INTO ``$Db``.user_account SELECT * FROM ``$SourceDb``.user_account WHERE login_name='admin';"
& $Mysql "--user=$DbUser" -e $bootstrap
if ($LASTEXITCODE -ne 0) { throw "bootstrap admin failed" }

Write-Host "clean database $Db ready (admin bootstrap only, no business demo data)"

