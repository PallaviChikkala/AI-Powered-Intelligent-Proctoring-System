<#
.SYNOPSIS
Starts the UniProctor FastAPI AI microservice (port 8000) and Spring Boot backend (port 8080, MySQL).
Idempotent: will not launch duplicate processes if ports 8000 or 8080 are already listening and healthy.
#>
param(
    [string]$Profile = "",
    [string]$JavaHome = "C:\Program Files\Java\jdk-21"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

$LogDir = Join-Path $Root "logs"
if (-not (Test-Path $LogDir)) {
    New-Item -ItemType Directory -Path $LogDir -Force | Out-Null
}

$VenvPython = Join-Path $Root ".venv\Scripts\python.exe"
$BackendJar = Join-Path $Root "backend\build\libs\proctoring-system-1.0.0.jar"

if (-not (Test-Path $VenvPython)) {
    Write-Error "Python venv missing at $VenvPython"
}
if (-not (Test-Path $BackendJar)) {
    Write-Error "Backend JAR missing at $BackendJar. Build with: .\backend\gradlew.bat -p backend bootJar"
}

$env:KERAS_HOME = Join-Path $env:TEMP "keras_home"
$env:JAVA_HOME = $JavaHome

# 1. Start FastAPI AI microservice (skip if already listening on port 8000)
$ExistingAi = Get-NetTCPConnection -State Listen -LocalPort 8000 -ErrorAction SilentlyContinue | Select-Object -First 1
if ($ExistingAi) {
    Write-Host "FastAPI AI already listening on port 8000 (PID $($ExistingAi.OwningProcess)). Skipping duplicate launch." -ForegroundColor DarkCyan
} else {
    Write-Host "Starting FastAPI AI microservice on http://127.0.0.1:8000 ..." -ForegroundColor Cyan
    Start-Process -FilePath $VenvPython `
        -ArgumentList "-m", "uvicorn", "AI.api:app", "--host", "127.0.0.1", "--port", "8000" `
        -WorkingDirectory $Root `
        -RedirectStandardOutput (Join-Path $LogDir "fastapi.log") `
        -RedirectStandardError (Join-Path $LogDir "fastapi.err.log") `
        -WindowStyle Minimized | Out-Null
}

# 2. Start Spring Boot backend (skip if already listening on port 8080)
$ExistingBe = Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -First 1
if ($ExistingBe) {
    Write-Host "Spring Boot already listening on port 8080 (PID $($ExistingBe.OwningProcess)). Skipping duplicate launch." -ForegroundColor DarkCyan
} else {
    $BackendArgs = @("-jar", "`"$BackendJar`"")
    if ($Profile) {
        $BackendArgs += "--spring.profiles.active=$Profile"
    }
    Write-Host "Starting Spring Boot backend on http://127.0.0.1:8080 ..." -ForegroundColor Cyan
    Start-Process -FilePath (Join-Path $JavaHome "bin\java.exe") `
        -ArgumentList $BackendArgs `
        -WorkingDirectory $Root `
        -RedirectStandardOutput (Join-Path $LogDir "backend.log") `
        -RedirectStandardError (Join-Path $LogDir "backend.err.log") `
        -WindowStyle Minimized | Out-Null
}

# 3. Poll both health endpoints (up to 45s)
Write-Host "Waiting for FastAPI (8000) and Spring Boot (8080) health checks..." -ForegroundColor Yellow
$AiUp = $false
$BeUp = $false
for ($i = 1; $i -le 45; $i++) {
    if (-not $AiUp) {
        try {
            $ai = Invoke-RestMethod -Uri "http://127.0.0.1:8000/health" -TimeoutSec 2
            if ($ai.status -eq "UP") {
                $AiUp = $true
                Write-Host "FastAPI AI UP (${i}s): $($ai | ConvertTo-Json -Compress)" -ForegroundColor Green
            }
        } catch {}
    }
    if (-not $BeUp) {
        try {
            $be = Invoke-RestMethod -Uri "http://127.0.0.1:8080/api/health" -TimeoutSec 2
            if ($be.success) {
                $BeUp = $true
                Write-Host "Spring Boot UP (${i}s): $($be.data | ConvertTo-Json -Compress)" -ForegroundColor Green
            }
        } catch {}
    }
    if ($AiUp -and $BeUp) { break }
    Start-Sleep -Seconds 1
}

if (-not $AiUp) {
    Write-Warning "FastAPI AI did not become healthy on http://127.0.0.1:8000. Check logs\fastapi.err.log"
}
if (-not $BeUp) {
    Write-Warning "Spring Boot did not become healthy on http://127.0.0.1:8080. Check logs\backend.err.log"
}
Write-Host "Frontend dev server command: npm --prefix frontend run dev" -ForegroundColor Gray
