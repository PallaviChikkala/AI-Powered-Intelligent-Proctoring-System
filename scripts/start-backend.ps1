# Starts the Spring Boot backend using Java 21 LTS and environment-configured MySQL.
# Also ensures the FastAPI AI microservice is running on 127.0.0.1:8000 (without starting duplicates).
param(
    [string]$Profile = "default",
    [switch]$SkipFastApi
)

$ErrorActionPreference = "Stop"
$Root = Resolve-Path "$PSScriptRoot\.."

if (-not $SkipFastApi) {
    $ExistingAi = Get-NetTCPConnection -State Listen -LocalPort 8000 -ErrorAction SilentlyContinue | Select-Object -First 1
    $VenvPython = Join-Path $Root ".venv\Scripts\python.exe"
    if (-not $ExistingAi -and (Test-Path $VenvPython)) {
        $LogDir = Join-Path $Root "logs"
        if (-not (Test-Path $LogDir)) {
            New-Item -ItemType Directory -Path $LogDir -Force | Out-Null
        }
        $env:KERAS_HOME = Join-Path $env:TEMP "keras_home"
        Write-Host "FastAPI AI is not running on port 8000. Starting it now..." -ForegroundColor Cyan
        Start-Process -FilePath $VenvPython `
            -ArgumentList "-m", "uvicorn", "AI.api:app", "--host", "127.0.0.1", "--port", "8000" `
            -WorkingDirectory $Root `
            -RedirectStandardOutput (Join-Path $LogDir "fastapi.log") `
            -RedirectStandardError (Join-Path $LogDir "fastapi.err.log") `
            -WindowStyle Minimized | Out-Null
        for ($i = 1; $i -le 20; $i++) {
            try {
                $ai = Invoke-RestMethod -Uri "http://127.0.0.1:8000/health" -TimeoutSec 2
                if ($ai.status -eq "UP") {
                    Write-Host "FastAPI AI UP on http://127.0.0.1:8000 (${i}s)" -ForegroundColor Green
                    break
                }
            } catch {}
            Start-Sleep -Seconds 1
        }
    } elseif ($ExistingAi) {
        Write-Host "FastAPI AI already running on port 8000 (PID $($ExistingAi.OwningProcess))." -ForegroundColor DarkCyan
    }
}

if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    foreach ($cand in @("C:\Program Files\Java\jdk-21", "C:\Program Files\Android\Android Studio\jbr")) {
        if (Test-Path "$cand\bin\java.exe") {
            $env:JAVA_HOME = $cand
            break
        }
    }
}

$gradle = "$PSScriptRoot\..\backend\gradlew.bat"
if (-not (Test-Path $gradle)) {
    $gradle = "gradle"
}

Write-Host "Starting University Proctoring Backend (Profile: $Profile; configuration loaded from .env / environment)..."
Set-Location "$PSScriptRoot\..\backend"
if ($Profile -eq "h2") {
    & $gradle bootRun "--args=--spring.profiles.active=h2"
} else {
    & $gradle bootRun
}
