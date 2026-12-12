# Start local dev stack (idempotent: skips ports that are already listening).
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\start-local.ps1
#   powershell -ExecutionPolicy Bypass -File .\start-local.ps1 -Db legal_e2e -BackendPort 18082
param(
    [string]$Db = "legal_test",
    [int]$BackendPort = 8080,
    [int]$FrontendPort = 5173,
    [string]$DbUser = $(if ($env:LEGAL_DB_USER) { $env:LEGAL_DB_USER } else { "root" }),
    [string]$DbPassword = $(if ($env:LEGAL_DB_PASSWORD) { $env:LEGAL_DB_PASSWORD } else { "root" })
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$logDir = Join-Path $env:TEMP "opencode"
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

function Test-Listening([int]$port) {
    return [bool](Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)
}

$jar = Join-Path $root "backend\legal-app\target\legal-app-0.1.0-SNAPSHOT.jar"
if (-not (Test-Path $jar)) {
    Write-Host "Backend jar not found: $jar" -ForegroundColor Red
    Write-Host "Run in backend/: mvn -pl legal-app -am -DskipTests package" -ForegroundColor Yellow
    exit 1
}

if (Test-Listening $BackendPort) {
    Write-Host "Backend $BackendPort already running" -ForegroundColor Green
} else {
    $env:SERVER_PORT = "$BackendPort"
    $env:LEGAL_JDBC_URL = "jdbc:mysql://127.0.0.1:3306/$Db?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
    $env:LEGAL_DB_USER = $DbUser
    $env:LEGAL_DB_PASSWORD = $DbPassword
    $backendLog = Join-Path $logDir "legal-backend-$BackendPort.log"
    $backendErr = Join-Path $logDir "legal-backend-$BackendPort.err.log"
    $proc = Start-Process -FilePath "java" `
        -ArgumentList "-jar", "`"$jar`"" `
        -WorkingDirectory (Join-Path $root "backend") `
        -RedirectStandardOutput $backendLog `
        -RedirectStandardError $backendErr `
        -WindowStyle Hidden -PassThru
    Write-Host "Starting backend PID=$($proc.Id) db=$Db log=$backendLog" -ForegroundColor Cyan
}

if (Test-Listening $FrontendPort) {
    Write-Host "Frontend $FrontendPort already running" -ForegroundColor Green
} else {
    $npm = (Get-Command npm.cmd -ErrorAction SilentlyContinue).Source
    if (-not $npm) { $npm = "D:\nodejs\npm.cmd" }
    if (-not (Test-Path $npm)) {
        Write-Host "npm.cmd not found; check Node.js installation" -ForegroundColor Red
        exit 1
    }
    $frontendLog = Join-Path $logDir "legal-frontend-$FrontendPort.log"
    $frontendErr = Join-Path $logDir "legal-frontend-$FrontendPort.err.log"
    $proc = Start-Process -FilePath $npm `
        -ArgumentList "run", "dev", "--", "--host", "--port", "$FrontendPort" `
        -WorkingDirectory (Join-Path $root "frontend") `
        -RedirectStandardOutput $frontendLog `
        -RedirectStandardError $frontendErr `
        -WindowStyle Hidden -PassThru
    Write-Host "Starting frontend PID=$($proc.Id) log=$frontendLog" -ForegroundColor Cyan
}

Start-Sleep -Seconds 10
$backendText = if (Test-Listening $BackendPort) { "OK" } else { "DOWN - check log" }
$frontendText = if (Test-Listening $FrontendPort) { "OK" } else { "DOWN - check log" }
Write-Host ""
Write-Host "Backend port $BackendPort : $backendText"
Write-Host "Frontend port $FrontendPort : $frontendText"
Write-Host ""
Write-Host "Open: http://localhost:$FrontendPort"
Write-Host "Accounts: admin / qian / liu / chen / wang / sun / zhao / zhangsan   password 123456"
