<#
.SYNOPSIS
One-click managed Windows launcher for NEXA (FastAPI :8000, Spring Boot :8080, React/Vite :5173).
- Dynamically detects project root, Java 21+, existing .venv Python, Node.js/npm, and MySQL.
- Starts services in strict dependency order: FastAPI -> Spring Boot -> Frontend.
- Verifies process ownership before reusing existing NEXA processes; never kills unrelated apps.
- Tracks managed PIDs in logs\.nexa-pids.json for safe shutdown via STOP_NEXA.bat.
#>
param(
    [string]$ProjectRoot = "",
    [int]$FastApiPort = 8000,
    [int]$BackendPort = 0,
    [int]$FrontendPort = 5173,
    [switch]$NoBrowser,
    [switch]$SkipMySqlCheck,
    [switch]$DryRun,
    [int]$HealthTimeoutSec = 90
)

$ErrorActionPreference = "Stop"

if (-not $ProjectRoot) {
    $ProjectRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
}
$ProjectRoot = (Resolve-Path -LiteralPath $ProjectRoot).Path
$LogDir = Join-Path $ProjectRoot "logs"
if (-not (Test-Path -LiteralPath $LogDir)) {
    New-Item -ItemType Directory -Path $LogDir -Force | Out-Null
}
$LauncherLog = Join-Path $LogDir "launcher.log"
$PidFile = Join-Path $LogDir ".nexa-pids.json"

function Write-Log {
    param([string]$Message, [string]$Level = "INFO", [ConsoleColor]$Color = [ConsoleColor]::Gray)
    $stamp = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    $line = "[$stamp] [$Level] $Message"
    try { Add-Content -LiteralPath $LauncherLog -Value $line -Encoding UTF8 } catch {}
    Write-Host $Message -ForegroundColor $Color
}

function Show-LogTail {
    param([string]$LogPath, [int]$Lines = 15)
    if ($LogPath -and (Test-Path -LiteralPath $LogPath)) {
        $tail = Get-Content -LiteralPath $LogPath -Tail $Lines -ErrorAction SilentlyContinue
        if ($tail) {
            Write-Host "--- Last lines of $LogPath ---" -ForegroundColor DarkYellow
            foreach ($t in $tail) { Write-Host "  $t" -ForegroundColor DarkGray }
            Write-Host "--------------------------------" -ForegroundColor DarkYellow
        }
    }
}

function Read-DotEnv {
    param([string]$EnvPath)
    $map = @{}
    if (-not (Test-Path -LiteralPath $EnvPath)) { return $map }
    foreach ($raw in Get-Content -LiteralPath $EnvPath -ErrorAction SilentlyContinue) {
        $line = $raw.Trim()
        if (-not $line -or $line.StartsWith("#")) { continue }
        $idx = $line.IndexOf("=")
        if ($idx -lt 1) { continue }
        $k = $line.Substring(0, $idx).Trim()
        $v = $line.Substring($idx + 1).Trim()
        if (($v.StartsWith('"') -and $v.EndsWith('"')) -or ($v.StartsWith("'") -and $v.EndsWith("'"))) {
            if ($v.Length -ge 2) { $v = $v.Substring(1, $v.Length - 2) }
        }
        $map[$k] = $v
    }
    return $map
}

function Get-ListenerInfo {
    param([int]$Port)
    $conn = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $conn) { return $null }
    $procId = [int]$conn.OwningProcess
    $cim = Get-CimInstance Win32_Process -Filter "ProcessId=$procId" -ErrorAction SilentlyContinue
    return [pscustomobject]@{
        Port        = $Port
        ProcessId   = $procId
        Name        = if ($cim) { $cim.Name } else { "unknown" }
        CommandLine = if ($cim -and $cim.CommandLine) { $cim.CommandLine } else { "" }
        Executable  = if ($cim -and $cim.ExecutablePath) { $cim.ExecutablePath } else { "" }
    }
}

function Load-PidRegistry {
    if (-not (Test-Path -LiteralPath $PidFile)) {
        return @{}
    }
    try {
        $raw = Get-Content -LiteralPath $PidFile -Raw -ErrorAction Stop
        if (-not $raw.Trim()) { return @{} }
        $obj = $raw | ConvertFrom-Json
        $ht = @{}
        if ($obj -and $obj.services) {
            foreach ($prop in $obj.services.PSObject.Properties) {
                $ht[$prop.Name] = $prop.Value
            }
        }
        return $ht
    } catch {
        return @{}
    }
}

function Save-PidRegistry {
    param([hashtable]$Services)
    $payload = [ordered]@{
        projectRoot = $ProjectRoot
        updatedAt   = (Get-Date).ToString("o")
        services    = $Services
    }
    $payload | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $PidFile -Encoding UTF8
}

function Test-TcpPort {
    param([string]$TargetHost, [int]$Port, [int]$TimeoutMs = 2000)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $ar = $client.BeginConnect($TargetHost, $Port, $null, $null)
        if ($ar.AsyncWaitHandle.WaitOne($TimeoutMs, $false)) {
            $client.EndConnect($ar) | Out-Null
            return $true
        }
        return $false
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Get-NativeVersionText {
    param([string]$ExePath, [string[]]$ArgsList)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $ExePath
        $psi.Arguments = ($ArgsList -join " ")
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $psi.UseShellExecute = $false
        $psi.CreateNoWindow = $true
        $p = [System.Diagnostics.Process]::Start($psi)
        if (-not $p.WaitForExit(5000)) {
            try { $p.Kill() } catch {}
            return ""
        }
        $out = $p.StandardOutput.ReadToEnd()
        $err = $p.StandardError.ReadToEnd()
        return ("$out`n$err").Trim()
    } catch {
        return ""
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

function Find-JavaExe {
    $candidates = New-Object System.Collections.Generic.List[string]
    if ($env:JAVA_HOME) {
        $candidates.Add((Join-Path $env:JAVA_HOME "bin\java.exe"))
    }
    $searchRoots = @(
        "C:\Program Files\Java",
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Microsoft",
        "C:\Program Files\BellSoft",
        "C:\Program Files\Azul"
    )
    foreach ($root in $searchRoots) {
        if (Test-Path -LiteralPath $root) {
            Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { $candidates.Add((Join-Path $_.FullName "bin\java.exe")) }
        }
    }
    $androidJbr = "C:\Program Files\Android\Android Studio\jbr\bin\java.exe"
    if (Test-Path -LiteralPath $androidJbr) { $candidates.Add($androidJbr) }
    $fromPath = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($fromPath) { $candidates.Add($fromPath.Source) }

    $fallback = $null
    foreach ($cand in $candidates | Select-Object -Unique) {
        if (-not (Test-Path -LiteralPath $cand)) { continue }
        $verOut = Get-NativeVersionText -ExePath $cand -ArgsList @("-version")
        if ($verOut -match 'version "(\d+)') {
            $major = [int]$matches[1]
            if ($major -ge 21) {
                $info = [pscustomobject]@{
                    Exe     = $cand
                    Home    = Split-Path -Parent (Split-Path -Parent $cand)
                    Version = $major
                }
                # Prefer JDK 21 LTS over newer non-LTS JDKs for Spring Boot compatibility
                if ($major -eq 21) { return $info }
                if (-not $fallback) { $fallback = $info }
            }
        }
    }
    return $fallback
}

function Test-FastApiHealth {
    param([int]$Port)
    try {
        $resp = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/health" -TimeoutSec 3 -ErrorAction Stop
        return ($resp -and $resp.status -eq "UP")
    } catch {
        return $false
    }
}

function Test-BackendHealth {
    param([int]$Port)
    try {
        $resp = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/api/health" -TimeoutSec 3 -ErrorAction Stop
        return ($resp -and $resp.success -eq $true)
    } catch {
        return $false
    }
}

function Test-FrontendHealth {
    param([int]$Port)
    foreach ($hostName in @("localhost", "127.0.0.1")) {
        try {
            $resp = Invoke-WebRequest -Uri "http://${hostName}:$Port/" -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
            if ($resp.StatusCode -eq 200) { return $true }
        } catch {}
    }
    return $false
}

function Test-IsNexaService {
    param([string]$ServiceName, $Listener, [hashtable]$Registry)
    if (-not $Listener) { return $false }
    $cmd = $Listener.CommandLine.ToLowerInvariant()
    $exe = $Listener.Executable.ToLowerInvariant()
    $rootLow = $ProjectRoot.ToLowerInvariant()

    if ($Registry.ContainsKey($ServiceName)) {
        $entry = $Registry[$ServiceName]
        if ($entry -and [int]$entry.pid -eq $Listener.ProcessId -and $entry.projectRoot -and $entry.projectRoot.ToLowerInvariant() -eq $rootLow) {
            return $true
        }
    }

    switch ($ServiceName) {
        "fastapi" {
            $hasEntry = ($cmd -match "ai\.api:app")
            $hasProject = ($exe.StartsWith($rootLow) -or $cmd.Contains($rootLow))
            return ($hasEntry -and ($hasProject -or (Test-FastApiHealth -Port $Listener.Port)))
        }
        "backend" {
            $hasJar = ($cmd -match "proctoring-system-.*\.jar" -or $cmd -match "com\.university\.proctoring")
            $hasProject = ($cmd.Contains($rootLow))
            return ($hasJar -and ($hasProject -or (Test-BackendHealth -Port $Listener.Port)))
        }
        "frontend" {
            $hasVite = ($cmd -match "vite")
            $hasProject = ($cmd.Contains($rootLow))
            if ($hasVite -and $hasProject) { return $true }
            foreach ($hostName in @("localhost", "127.0.0.1")) {
                try {
                    $resp = Invoke-WebRequest -Uri "http://${hostName}:$($Listener.Port)/" -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
                    if ($hasVite -and $resp.StatusCode -eq 200 -and $resp.Content -match "NEXA") {
                        return $true
                    }
                } catch {}
            }
            return $false
        }
    }
    return $false
}

function Stop-FailedProcess {
    param([int]$ProcessId)
    if ($ProcessId -gt 0) {
        try {
            & taskkill.exe /PID $ProcessId /T /F 2>$null | Out-Null
        } catch {}
    }
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  NEXA - NIT Andhra Pradesh" -ForegroundColor Cyan
Write-Host "  Examination and AI Monitoring Platform" -ForegroundColor DarkCyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Log "Project root: $ProjectRoot" "INFO" ([ConsoleColor]::Gray)

# Load .env cleanly without printing any secrets
$DotEnv = Read-DotEnv -EnvPath (Join-Path $ProjectRoot ".env")
if (-not (Test-Path -LiteralPath (Join-Path $ProjectRoot ".env"))) {
    Write-Log "WARNING: .env file not found at $ProjectRoot\.env. Copy .env.example to .env and configure DB/SMTP/JWT settings." "WARN" ([ConsoleColor]::Yellow)
}

if ($BackendPort -le 0) {
    if ($DotEnv.ContainsKey("SERVER_PORT") -and $DotEnv["SERVER_PORT"] -match "^\d+$") {
        $BackendPort = [int]$DotEnv["SERVER_PORT"]
    } else {
        $BackendPort = 8080
    }
}

$DbHost = if ($DotEnv.ContainsKey("DB_HOST") -and $DotEnv["DB_HOST"]) { $DotEnv["DB_HOST"] } else { "localhost" }
$DbPort = if ($DotEnv.ContainsKey("DB_PORT") -and $DotEnv["DB_PORT"] -match "^\d+$") { [int]$DotEnv["DB_PORT"] } else { 3306 }

# --- 1. Prerequisite Checks ---
Write-Log "Checking required runtime dependencies..." "INFO" ([ConsoleColor]::White)
$PrereqErrors = New-Object System.Collections.Generic.List[string]

$JavaInfo = Find-JavaExe
if (-not $JavaInfo) {
    $PrereqErrors.Add("Java 21 or newer was not found. Install JDK 21 (e.g. Eclipse Temurin 21 or Oracle JDK 21) and set JAVA_HOME.")
} else {
    Write-Log "  [OK] Java $($JavaInfo.Version) found: $($JavaInfo.Exe)" "INFO" ([ConsoleColor]::Green)
}

$VenvPython = Join-Path $ProjectRoot ".venv\Scripts\python.exe"
if (-not (Test-Path -LiteralPath $VenvPython)) {
    $PrereqErrors.Add("Existing Python virtual environment missing at '$VenvPython'. Create it and install AI dependencies before running START_NEXA.bat (this launcher will never overwrite .venv).")
} else {
    $pyVer = Get-NativeVersionText -ExePath $VenvPython -ArgsList @("--version")
    if (-not $pyVer) {
        $PrereqErrors.Add("Python virtual environment at '$VenvPython' failed to execute.")
    } else {
        $pyLine = ($pyVer -split "`r?`n")[0].Trim()
        Write-Log "  [OK] Python venv found ($pyLine): $VenvPython" "INFO" ([ConsoleColor]::Green)
    }
}

$NodeCmd = Get-Command node.exe -ErrorAction SilentlyContinue
$NpmCmd = Get-Command npm.cmd -ErrorAction SilentlyContinue
if (-not $NodeCmd -or -not $NpmCmd) {
    $PrereqErrors.Add("Node.js / npm was not found on PATH. Install Node.js 20 LTS or newer from https://nodejs.org/.")
} else {
    $nodeVer = Get-NativeVersionText -ExePath $NodeCmd.Source -ArgsList @("--version")
    $nodeLine = ($nodeVer -split "`r?`n")[0].Trim()
    Write-Log "  [OK] Node.js found ($nodeLine), npm: $($NpmCmd.Source)" "INFO" ([ConsoleColor]::Green)
}

$FrontendDir = Join-Path $ProjectRoot "frontend"
$NodeModulesDir = Join-Path $FrontendDir "node_modules"
if (-not (Test-Path -LiteralPath $NodeModulesDir)) {
    $PrereqErrors.Add("Frontend dependencies missing at '$NodeModulesDir'. Run 'npm install' inside the frontend folder once.")
}

$BackendJar = Join-Path $ProjectRoot "backend\build\libs\proctoring-system-1.0.0.jar"
if (-not (Test-Path -LiteralPath $BackendJar)) {
    $PrereqErrors.Add("Backend JAR missing at '$BackendJar'. Build it once with: .\backend\gradlew.bat -p backend bootJar")
} else {
    Write-Log "  [OK] Backend JAR found: $BackendJar" "INFO" ([ConsoleColor]::Green)
}

function Get-ConfigValue {
    param([string]$Key)
    $envVal = [Environment]::GetEnvironmentVariable($Key)
    if ($envVal -and $envVal.Trim()) { return $envVal.Trim() }
    if ($DotEnv.ContainsKey($Key) -and $DotEnv[$Key] -and $DotEnv[$Key].Trim()) {
        return $DotEnv[$Key].Trim()
    }
    return ""
}

function Test-IsPlaceholder {
    param([string]$Value)
    if (-not $Value) { return $true }
    $v = $Value.Trim().ToLowerInvariant()
    return ($v -match '^replace-with-' -or $v -eq 'your-email@gmail.com' -or $v -eq 'your-gmail-app-password' -or $v -eq 'your-db-password' -or $v -eq 'your-db-username')
}

$RequiredEnvChecks = @(
    @{ Key="DB_PASSWORD";     Hint="Set your MySQL password in .env (DB_PASSWORD)." },
    @{ Key="JWT_SECRET";      Hint="Set a unique Base64 secret (>= 32 bytes) in .env (JWT_SECRET)." },
    @{ Key="SMTP_USERNAME";   Hint="Set the sending email address (e.g. official Gmail/institutional SMTP login) in .env (SMTP_USERNAME)." },
    @{ Key="SMTP_PASSWORD";   Hint="Set your SMTP App Password (for Gmail, generate a 16-char App Password under Google Account -> Security -> 2-Step Verification -> App passwords) in .env (SMTP_PASSWORD)." },
    @{ Key="SMTP_FROM_EMAIL"; Hint="Set the From email address (usually the same as SMTP_USERNAME) in .env (SMTP_FROM_EMAIL)." }
)
foreach ($chk in $RequiredEnvChecks) {
    $val = Get-ConfigValue -Key $chk.Key
    if (Test-IsPlaceholder -Value $val) {
        $PrereqErrors.Add("Required setting '$($chk.Key)' is missing or still a placeholder in .env. $($chk.Hint)")
    }
}

$JwtVal = Get-ConfigValue -Key "JWT_SECRET"
if ($JwtVal -and -not (Test-IsPlaceholder -Value $JwtVal) -and ([System.Text.Encoding]::UTF8.GetByteCount($JwtVal) -lt 32)) {
    $PrereqErrors.Add("Required setting 'JWT_SECRET' must be at least 32 bytes long for HMAC-SHA256 signing.")
}

if (-not $SkipMySqlCheck) {
    $MySqlReachable = Test-TcpPort -TargetHost $DbHost -Port $DbPort -TimeoutMs 2500
    if ($MySqlReachable) {
        Write-Log "  [OK] MySQL reachable at ${DbHost}:${DbPort}" "INFO" ([ConsoleColor]::Green)
    } else {
        $mysqlServices = Get-Service -ErrorAction SilentlyContinue | Where-Object { $_.Name -match "mysql|mariadb" -or $_.DisplayName -match "mysql|mariadb" }
        if ($mysqlServices) {
            $svcList = ($mysqlServices | ForEach-Object { "$($_.Name) ($($_.Status))" }) -join ", "
            $PrereqErrors.Add("MySQL is not reachable at ${DbHost}:${DbPort}. Detected database service(s): $svcList. Start the MySQL service and retry.")
        } else {
            $PrereqErrors.Add("MySQL is not reachable at ${DbHost}:${DbPort}, and no MySQL/MariaDB Windows service was detected. Ensure MySQL Server is installed and running on ${DbHost}:${DbPort}.")
        }
    }
} else {
    Write-Log "  [SKIP] MySQL reachability check skipped (-SkipMySqlCheck)." "WARN" ([ConsoleColor]::Yellow)
}

if ($PrereqErrors.Count -gt 0) {
    Write-Log "Startup aborted due to missing prerequisite(s):" "ERROR" ([ConsoleColor]::Red)
    foreach ($err in $PrereqErrors) {
        Write-Log "  - $err" "ERROR" ([ConsoleColor]::Red)
    }
    exit 1
}

if ($DryRun) {
    Write-Log "DryRun succeeded: all prerequisite checks passed. No processes were started." "INFO" ([ConsoleColor]::Green)
    exit 0
}

# Preserve existing env vars while ensuring required runtime defaults
$env:JAVA_HOME = $JavaInfo.Home
if (-not $env:KERAS_HOME) {
    $env:KERAS_HOME = Join-Path $env:TEMP "keras_home"
}
if (-not $env:AI_ENGINE_BASE_URL) {
    $env:AI_ENGINE_BASE_URL = "http://127.0.0.1:$FastApiPort"
}

$Registry = Load-PidRegistry
$StatusRows = New-Object System.Collections.Generic.List[object]

function Ensure-Service {
    param(
        [string]$Key,
        [string]$DisplayName,
        [int]$Port,
        [string]$Url,
        [string]$StdoutLog,
        [string]$StderrLog,
        [scriptblock]$HealthCheck,
        [scriptblock]$StartAction,
        [int]$TimeoutSec,
        [int]$MaxAttempts = 2
    )

    $existing = Get-ListenerInfo -Port $Port
    if ($existing) {
        if (Test-IsNexaService -ServiceName $Key -Listener $existing -Registry $Registry) {
            if (& $HealthCheck) {
                Write-Log "  [REUSE] $DisplayName already running and healthy on port $Port (PID $($existing.ProcessId))." "INFO" ([ConsoleColor]::DarkCyan)
                $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID=$existing.ProcessId; Mode="REUSED"; Status="HEALTHY"; Url=$Url })
                return $true
            }
            Write-Log "  [WAIT] $DisplayName (PID $($existing.ProcessId)) is listening on port $Port; waiting for health..." "WARN" ([ConsoleColor]::Yellow)
            for ($w = 1; $w -le 20; $w++) {
                Start-Sleep -Seconds 1
                if (& $HealthCheck) {
                    Write-Log "  [REUSE] $DisplayName became healthy on port $Port (PID $($existing.ProcessId))." "INFO" ([ConsoleColor]::Green)
                    $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID=$existing.ProcessId; Mode="REUSED"; Status="HEALTHY"; Url=$Url })
                    return $true
                }
            }
            Write-Log "  [ERROR] Existing $DisplayName (PID $($existing.ProcessId)) on port $Port is unhealthy. Stop it with STOP_NEXA.bat or inspect logs." "ERROR" ([ConsoleColor]::Red)
            Show-LogTail -LogPath $StderrLog
            $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID=$existing.ProcessId; Mode="REUSED"; Status="UNHEALTHY"; Url=$Url })
            return $false
        } else {
            Write-Log "  [ERROR] Port $Port is occupied by an UNRELATED process: $($existing.Name) (PID $($existing.ProcessId))." "ERROR" ([ConsoleColor]::Red)
            Write-Log "          NEXA will NOT terminate unrelated applications. Free port $Port and run START_NEXA.bat again." "ERROR" ([ConsoleColor]::Red)
            if ($existing.CommandLine) {
                Write-Log "          Command: $($existing.CommandLine)" "ERROR" ([ConsoleColor]::DarkGray)
            }
            $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID=$existing.ProcessId; Mode="CONFLICT"; Status="PORT_IN_USE"; Url=$Url })
            return $false
        }
    }

    for ($attempt = 1; $attempt -le $MaxAttempts; $attempt++) {
        if ($attempt -gt 1) {
            Write-Log "  [RETRY] Retrying $DisplayName startup (attempt $attempt of $MaxAttempts)..." "WARN" ([ConsoleColor]::Yellow)
        } else {
            Write-Log "  [START] Starting $DisplayName on $Url ..." "INFO" ([ConsoleColor]::Cyan)
        }

        $proc = $null
        try {
            $proc = & $StartAction
        } catch {
            Write-Log "  [ERROR] Failed to spawn $DisplayName process: $($_.Exception.Message)" "ERROR" ([ConsoleColor]::Red)
            if ($attempt -eq $MaxAttempts) {
                $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID="-"; Mode="FAILED"; Status="SPAWN_ERROR"; Url=$Url })
                return $false
            }
            Start-Sleep -Seconds 2
            continue
        }

        $trackedPid = $proc.Id
        $healthy = $false
        $crashed = $false
        for ($sec = 1; $sec -le $TimeoutSec; $sec++) {
            if (& $HealthCheck) {
                $healthy = $true
                break
            }
            $alive = Get-Process -Id $trackedPid -ErrorAction SilentlyContinue
            if (-not $alive) {
                # npm.cmd wraps node.exe, so also check if our target port started listening under a child
                $childListener = Get-ListenerInfo -Port $Port
                if (-not $childListener) {
                    $crashed = $true
                    break
                }
            }
            Start-Sleep -Seconds 1
        }

        if ($healthy) {
            $finalListener = Get-ListenerInfo -Port $Port
            $ownerPid = if ($finalListener) { $finalListener.ProcessId } else { $trackedPid }
            $cim = Get-CimInstance Win32_Process -Filter "ProcessId=$ownerPid" -ErrorAction SilentlyContinue
            $Registry[$Key] = [ordered]@{
                pid         = $ownerPid
                launcherPid = $trackedPid
                port        = $Port
                processName = if ($cim) { $cim.Name } else { "" }
                createdAt   = (Get-Date).ToString("o")
                projectRoot = $ProjectRoot
            }
            Save-PidRegistry -Services $Registry
            Write-Log "  [OK] $DisplayName is HEALTHY on $Url (PID $ownerPid, ${sec}s)." "INFO" ([ConsoleColor]::Green)
            $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID=$ownerPid; Mode="STARTED"; Status="HEALTHY"; Url=$Url })
            return $true
        }

        $reason = if ($crashed) { "process exited prematurely" } else { "health check timed out after ${TimeoutSec}s" }
        Write-Log "  [WARN] $DisplayName attempt $attempt failed ($reason)." "WARN" ([ConsoleColor]::Yellow)
        Stop-FailedProcess -ProcessId $trackedPid
        Show-LogTail -LogPath $StderrLog
        if ($attempt -eq $MaxAttempts) {
            Write-Log "  [ERROR] $DisplayName failed to start. Check logs: $StderrLog and $StdoutLog" "ERROR" ([ConsoleColor]::Red)
            $StatusRows.Add([pscustomobject]@{ Service=$DisplayName; Port=$Port; PID="-"; Mode="FAILED"; Status="FAILED"; Url=$Url })
            return $false
        }
        Start-Sleep -Seconds 2
    }
    return $false
}

# --- 2. Start Services in Strict Dependency Order ---
Write-Log "" "INFO"
Write-Log "Starting NEXA services in dependency order..." "INFO" ([ConsoleColor]::White)

$FastApiOk = Ensure-Service `
    -Key "fastapi" `
    -DisplayName "FastAPI AI Service" `
    -Port $FastApiPort `
    -Url "http://127.0.0.1:$FastApiPort" `
    -StdoutLog (Join-Path $LogDir "fastapi.log") `
    -StderrLog (Join-Path $LogDir "fastapi.err.log") `
    -TimeoutSec $HealthTimeoutSec `
    -HealthCheck { Test-FastApiHealth -Port $FastApiPort } `
    -StartAction {
        Start-Process -FilePath $VenvPython `
            -ArgumentList "-m", "uvicorn", "AI.api:app", "--host", "127.0.0.1", "--port", "$FastApiPort" `
            -WorkingDirectory $ProjectRoot `
            -RedirectStandardOutput (Join-Path $LogDir "fastapi.log") `
            -RedirectStandardError (Join-Path $LogDir "fastapi.err.log") `
            -WindowStyle Hidden `
            -PassThru
    }

$BackendOk = $false
if ($FastApiOk) {
    $BackendOk = Ensure-Service `
        -Key "backend" `
        -DisplayName "Spring Boot Backend" `
        -Port $BackendPort `
        -Url "http://127.0.0.1:$BackendPort" `
        -StdoutLog (Join-Path $LogDir "backend.log") `
        -StderrLog (Join-Path $LogDir "backend.err.log") `
        -TimeoutSec $HealthTimeoutSec `
        -HealthCheck { Test-BackendHealth -Port $BackendPort } `
        -StartAction {
            $jarArg = '"' + $BackendJar + '"'
            Start-Process -FilePath $JavaInfo.Exe `
                -ArgumentList "-jar", $jarArg, "--server.port=$BackendPort" `
                -WorkingDirectory $ProjectRoot `
                -RedirectStandardOutput (Join-Path $LogDir "backend.log") `
                -RedirectStandardError (Join-Path $LogDir "backend.err.log") `
                -WindowStyle Hidden `
                -PassThru
        }
} else {
    Write-Log "  [SKIP] Spring Boot Backend skipped because FastAPI AI Service is not healthy." "WARN" ([ConsoleColor]::Yellow)
    $StatusRows.Add([pscustomobject]@{ Service="Spring Boot Backend"; Port=$BackendPort; PID="-"; Mode="SKIPPED"; Status="DEPENDENCY_DOWN"; Url="http://127.0.0.1:$BackendPort" })
}

$FrontendOk = $false
if ($BackendOk) {
    $FrontendOk = Ensure-Service `
        -Key "frontend" `
        -DisplayName "React/Vite Frontend" `
        -Port $FrontendPort `
        -Url "http://localhost:$FrontendPort" `
        -StdoutLog (Join-Path $LogDir "frontend.log") `
        -StderrLog (Join-Path $LogDir "frontend.err.log") `
        -TimeoutSec 60 `
        -HealthCheck { Test-FrontendHealth -Port $FrontendPort } `
        -StartAction {
            Start-Process -FilePath "cmd.exe" `
                -ArgumentList "/d", "/c", "npm.cmd run dev -- --host 127.0.0.1 --port $FrontendPort --strictPort" `
                -WorkingDirectory $FrontendDir `
                -RedirectStandardOutput (Join-Path $LogDir "frontend.log") `
                -RedirectStandardError (Join-Path $LogDir "frontend.err.log") `
                -WindowStyle Hidden `
                -PassThru
        }
} else {
    Write-Log "  [SKIP] React/Vite Frontend skipped because Spring Boot Backend is not healthy." "WARN" ([ConsoleColor]::Yellow)
    $StatusRows.Add([pscustomobject]@{ Service="React/Vite Frontend"; Port=$FrontendPort; PID="-"; Mode="SKIPPED"; Status="DEPENDENCY_DOWN"; Url="http://localhost:$FrontendPort" })
}

# --- 3. Final Status Summary ---
Write-Host ""
Write-Host "================ NEXA Service Status =====================" -ForegroundColor Cyan
$StatusRows | Format-Table -AutoSize Service, Port, PID, Mode, Status, Url | Out-String | Write-Host
Write-Host "Logs folder: $LogDir" -ForegroundColor Gray
Write-Host "To stop managed NEXA services cleanly: run STOP_NEXA.bat" -ForegroundColor Gray
Write-Host "==========================================================" -ForegroundColor Cyan

if ($FastApiOk -and $BackendOk -and $FrontendOk) {
    Write-Log "All three NEXA services are HEALTHY and ready." "INFO" ([ConsoleColor]::Green)
    if (-not $NoBrowser) {
        Write-Log "Opening NEXA in default browser: http://localhost:$FrontendPort" "INFO" ([ConsoleColor]::Cyan)
        Start-Process "http://localhost:$FrontendPort" | Out-Null
    }
    exit 0
} else {
    Write-Log "One or more NEXA services failed to start. Browser was NOT opened." "ERROR" ([ConsoleColor]::Red)
    exit 1
}
