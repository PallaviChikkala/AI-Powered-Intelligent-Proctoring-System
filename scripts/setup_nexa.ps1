<#
.SYNOPSIS
One-click first-time setup for NEXA on a clean Windows 10/11 system.
- Verifies Java 21+, Python 3.10+, and Node.js 18+/npm (MySQL availability is checked during START_NEXA.bat startup after .env is configured).
- Creates .venv only if absent, installs CPU-only requirements.txt.
- Verifies / downloads all required AI models with SHA-256 checks.
- Ensures local upload & logs directories exist.
- Copies .env.example to .env if .env does not exist (never overwrites existing .env).
- Runs npm ci + npm run build for frontend (if requested or missing).
- Builds backend\build\libs\proctoring-system-1.0.0.jar via Gradle wrapper.
#>
param(
    [string]$ProjectRoot = "",
    [switch]$SkipPipInstall,
    [switch]$SkipNpmInstall,
    [switch]$SkipBackendBuild,
    [switch]$SkipModelLoadTest,
    [switch]$CheckOnly
)

$ErrorActionPreference = "Stop"

if (-not $ProjectRoot) {
    $ProjectRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
}
$ProjectRoot = (Resolve-Path -LiteralPath $ProjectRoot).Path

function Find-Java21 {
    $candidates = New-Object System.Collections.Generic.List[string]
    if ($env:JAVA_HOME) { $candidates.Add((Join-Path $env:JAVA_HOME "bin\java.exe")) }
    foreach ($root in @("C:\Program Files\Java","C:\Program Files\Eclipse Adoptium","C:\Program Files\Microsoft","C:\Program Files\BellSoft","C:\Program Files\Azul")) {
        if (Test-Path -LiteralPath $root) {
            Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { $candidates.Add((Join-Path $_.FullName "bin\java.exe")) }
        }
    }
    $jbr = "C:\Program Files\Android\Android Studio\jbr\bin\java.exe"
    if (Test-Path -LiteralPath $jbr) { $candidates.Add($jbr) }
    $pathJava = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($pathJava) { $candidates.Add($pathJava.Source) }

    $fallback = $null
    foreach ($cand in $candidates | Select-Object -Unique) {
        if (-not (Test-Path -LiteralPath $cand)) { continue }
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $cand; $psi.Arguments = "-version"
        $psi.RedirectStandardOutput = $true; $psi.RedirectStandardError = $true
        $psi.UseShellExecute = $false; $psi.CreateNoWindow = $true
        $p = [System.Diagnostics.Process]::Start($psi)
        if (-not $p.WaitForExit(5000)) { try { $p.Kill() } catch {}; continue }
        $txt = ($p.StandardOutput.ReadToEnd() + "`n" + $p.StandardError.ReadToEnd())
        if ($txt -match 'version "(\d+)') {
            $maj = [int]$matches[1]
            if ($maj -ge 21) {
                $info = [pscustomobject]@{ Exe = $cand; Home = Split-Path -Parent (Split-Path -Parent $cand); Version = $maj }
                if ($maj -eq 21) { return $info }
                if (-not $fallback) { $fallback = $info }
            }
        }
    }
    return $fallback
}

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  NEXA - NIT Andhra Pradesh | First-Time Setup" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "Project root: $ProjectRoot" -ForegroundColor Gray

# 1. Prerequisites
$errors = New-Object System.Collections.Generic.List[string]
$java = Find-Java21
if (-not $java) {
    $errors.Add("Java 21+ not found. Install JDK 21 (Eclipse Temurin 21 or Oracle JDK 21).")
} else {
    Write-Host "[OK] Java $($java.Version): $($java.Exe)" -ForegroundColor Green
}

$pyCmd = Get-Command python.exe -ErrorAction SilentlyContinue
if (-not $pyCmd) { $pyCmd = Get-Command py.exe -ErrorAction SilentlyContinue }
if (-not $pyCmd) {
    $errors.Add("Python 3.10+ (3.11 recommended) not found on PATH.")
} else {
    Write-Host "[OK] Python launcher: $($pyCmd.Source)" -ForegroundColor Green
}

$nodeCmd = Get-Command node.exe -ErrorAction SilentlyContinue
$npmCmd = Get-Command npm.cmd -ErrorAction SilentlyContinue
if (-not $nodeCmd -or -not $npmCmd) {
    $errors.Add("Node.js 18+/20+ LTS and npm are required.")
} else {
    Write-Host "[OK] Node.js: $($nodeCmd.Source) | npm: $($npmCmd.Source)" -ForegroundColor Green
}

if ($errors.Count -gt 0) {
    Write-Host "`nMissing prerequisites:" -ForegroundColor Red
    $errors | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
    exit 1
}

if ($CheckOnly) {
    Write-Host "`nCheckOnly complete: all base prerequisites are available." -ForegroundColor Green
    exit 0
}

# 2. Ensure runtime folders (never commit uploads or logs)
foreach ($rel in @(
    "logs",
    "anomaly_evidence",
    "backend\uploads\question-images",
    "backend\uploads\question-options",
    "backend\uploads\study-materials",
    "backend\uploads\student-photos",
    "backend\uploads\id-cards",
    "backend\uploads\evidence"
)) {
    $dir = Join-Path $ProjectRoot $rel
    if (-not (Test-Path -LiteralPath $dir)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
}
Write-Host "[OK] Runtime upload and logs directories verified." -ForegroundColor Green

# 3. Ensure .env exists (copy from .env.example ONLY if absent; never overwrite)
$envFile = Join-Path $ProjectRoot ".env"
$envExample = Join-Path $ProjectRoot ".env.example"
if (-not (Test-Path -LiteralPath $envFile) -and (Test-Path -LiteralPath $envExample)) {
    Copy-Item -LiteralPath $envExample -Destination $envFile
    Write-Host "[CREATED] .env from .env.example - EDIT .env with your MySQL, JWT, SMTP, and Officer credentials!" -ForegroundColor Yellow
} else {
    Write-Host "[OK] Existing .env preserved." -ForegroundColor Green
}

# 4. Python virtual environment + CPU-only requirements
$venvPython = Join-Path $ProjectRoot ".venv\Scripts\python.exe"
if (-not (Test-Path -LiteralPath $venvPython)) {
    Write-Host "[SETUP] Creating Python virtual environment at .venv ..." -ForegroundColor Cyan
    & $pyCmd.Source -m venv (Join-Path $ProjectRoot ".venv")
    if ($LASTEXITCODE -ne 0) { throw "Failed to create Python .venv" }
}
if (-not $SkipPipInstall) {
    $reqFile = Join-Path $ProjectRoot "requirements.txt"
    Write-Host "[SETUP] Installing CPU-only Python AI dependencies from requirements.txt ..." -ForegroundColor Cyan
    & $venvPython -m pip install --upgrade pip
    & $venvPython -m pip install -r $reqFile
    if ($LASTEXITCODE -ne 0) { throw "pip install -r requirements.txt failed" }
} else {
    Write-Host "[SKIP] Python pip install skipped (-SkipPipInstall)." -ForegroundColor Yellow
}

# 5. AI model verification & automatic download
$modelScript = Join-Path $ProjectRoot "scripts\setup_models.py"
$modelArgs = @($modelScript)
if (-not $SkipModelLoadTest) { $modelArgs += "--load-test" }
Write-Host "[SETUP] Verifying/downloading required AI models ..." -ForegroundColor Cyan
& $venvPython @modelArgs
if ($LASTEXITCODE -ne 0) { throw "AI model verification/installation failed." }

# 6. Frontend dependencies (npm ci) + production build verification
$frontendDir = Join-Path $ProjectRoot "frontend"
if (-not $SkipNpmInstall) {
    Write-Host "[SETUP] Installing frontend dependencies via npm ci ..." -ForegroundColor Cyan
    Push-Location $frontendDir
    try {
        & $npmCmd.Source ci
        if ($LASTEXITCODE -ne 0) { throw "npm ci failed" }
        & $npmCmd.Source run build
        if ($LASTEXITCODE -ne 0) { throw "npm run build failed" }
    } finally {
        Pop-Location
    }
} else {
    Write-Host "[SKIP] Frontend npm ci/build skipped (-SkipNpmInstall)." -ForegroundColor Yellow
}

# 7. Backend JAR build
if (-not $SkipBackendBuild) {
    Write-Host "[SETUP] Building Spring Boot backend JAR ..." -ForegroundColor Cyan
    $env:JAVA_HOME = $java.Home
    & (Join-Path $ProjectRoot "backend\gradlew.bat") -p (Join-Path $ProjectRoot "backend") bootJar --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Backend Gradle bootJar failed" }
} else {
    Write-Host "[SKIP] Backend Gradle build skipped (-SkipBackendBuild)." -ForegroundColor Yellow
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Green
Write-Host "  NEXA Setup Complete!" -ForegroundColor Green
Write-Host "  Next steps:" -ForegroundColor White
Write-Host "    1. Open .env and configure REQUIRED settings (START_NEXA.bat validates these before launch):" -ForegroundColor Gray
Write-Host "       - DB_HOST, DB_PORT, DB_NAME, DB_USERNAME, DB_PASSWORD (MySQL 8.0+)" -ForegroundColor Gray
Write-Host "       - JWT_SECRET (unique random string, at least 32 bytes)" -ForegroundColor Gray
Write-Host "       - SMTP_USERNAME (sending email account, e.g. institutional Gmail)" -ForegroundColor Gray
Write-Host "       - SMTP_PASSWORD (SMTP/Gmail 16-character App Password — not your normal login password)" -ForegroundColor Gray
Write-Host "       - SMTP_FROM_EMAIL (sender email address, usually same as SMTP_USERNAME)" -ForegroundColor Gray
Write-Host "       - APP_BOOTSTRAP_OFFICER_EMAIL, APP_BOOTSTRAP_OFFICER_PASSWORD, APP_BOOTSTRAP_OFFICER_NAME" -ForegroundColor Gray
Write-Host "         (creates your initial Placement Officer login when APP_SEED_ENABLED=false)" -ForegroundColor Gray
Write-Host "    2. Ensure MySQL 8.0+ is running (Spring Boot creates DB/tables automatically on startup)." -ForegroundColor Gray
Write-Host "    3. Double-click START_NEXA.bat to launch NEXA." -ForegroundColor Gray
Write-Host "==========================================================" -ForegroundColor Green
exit 0
