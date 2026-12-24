<#
.SYNOPSIS
Starts the UniProctor FastAPI AI microservice (port 8000) and Spring Boot backend (port 8080, MySQL).
#>
param(
    [string]$Profile = "",
    [string]$JavaHome = "C:\Program Files\Java\jdk-21"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

if (-not (Test-Path ".venv\Scripts\python.exe")) {
    Write-Error "Python venv missing at .venv\Scripts\python.exe"
}
if (-not (Test-Path "backend\build\libs\proctoring-system-1.0.0.jar")) {
    Write-Error "Backend JAR missing. Build with: gradle -p backend bootJar"
}

$env:KERAS_HOME = Join-Path $env:TEMP "keras_home"
$env:JAVA_HOME = $JavaHome

Write-Host "Starting FastAPI AI microservice on http://127.0.0.1:8000 ..." -ForegroundColor Cyan
Start-Process -FilePath (Join-Path $Root ".venv\Scripts\python.exe") `
    -ArgumentList "-m", "uvicorn", "AI.api:app", "--host", "127.0.0.1", "--port", "8000" `
    -WorkingDirectory $Root -WindowStyle Minimized

$BackendArgs = @("-jar", (Join-Path $Root "backend\build\libs\proctoring-system-1.0.0.jar"))
if ($Profile) {
    $BackendArgs += "--spring.profiles.active=$Profile"
}
Write-Host "Starting Spring Boot backend on http://127.0.0.1:8080 ..." -ForegroundColor Cyan
Start-Process -FilePath (Join-Path $JavaHome "bin\java.exe") `
    -ArgumentList $BackendArgs `
    -WorkingDirectory $Root -WindowStyle Minimized

Write-Host "Waiting for health checks..." -ForegroundColor Yellow
Start-Sleep -Seconds 10
try {
    $ai = Invoke-RestMethod -Uri "http://127.0.0.1:8000/health" -TimeoutSec 5
    Write-Host "FastAPI AI UP: $($ai | ConvertTo-Json -Compress)" -ForegroundColor Green
} catch {
    Write-Warning "FastAPI AI did not respond yet on port 8000: $_"
}
try {
    $be = Invoke-RestMethod -Uri "http://127.0.0.1:8080/api/health" -TimeoutSec 5
    Write-Host "Spring Boot UP: $($be.data | ConvertTo-Json -Compress)" -ForegroundColor Green
} catch {
    Write-Warning "Spring Boot did not respond yet on port 8080: $_"
}
Write-Host "Frontend dev server command: npm --prefix frontend run dev" -ForegroundColor Gray
