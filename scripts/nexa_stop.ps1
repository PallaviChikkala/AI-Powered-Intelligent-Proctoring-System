<#
.SYNOPSIS
Safely stops ONLY NEXA processes started and managed by START_NEXA.bat / nexa_launcher.ps1.
- Never kills unrelated Java, Python, Node.js, or MySQL processes.
- Never deletes project files, logs, database data, or uploaded evidence.
#>
param(
    [string]$ProjectRoot = ""
)

$ErrorActionPreference = "Continue"

if (-not $ProjectRoot) {
    $ProjectRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
}
$ProjectRoot = (Resolve-Path -LiteralPath $ProjectRoot).Path
$LogDir = Join-Path $ProjectRoot "logs"
$PidFile = Join-Path $LogDir ".nexa-pids.json"
$LauncherLog = Join-Path $LogDir "launcher.log"

function Write-Log {
    param([string]$Message, [ConsoleColor]$Color = [ConsoleColor]::Gray)
    $stamp = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    try { Add-Content -LiteralPath $LauncherLog -Value "[$stamp] [STOP] $Message" -Encoding UTF8 } catch {}
    Write-Host $Message -ForegroundColor $Color
}

Write-Host ""
Write-Host "================ Stopping NEXA Services ==================" -ForegroundColor Cyan

if (-not (Test-Path -LiteralPath $PidFile)) {
    Write-Log "No managed PID file found ($PidFile). No processes were stopped." ([ConsoleColor]::Yellow)
    Write-Log "Note: Processes not started by START_NEXA.bat are intentionally left untouched." ([ConsoleColor]::DarkGray)
    exit 0
}

try {
    $data = Get-Content -LiteralPath $PidFile -Raw | ConvertFrom-Json
} catch {
    Write-Log "Could not parse PID file ($PidFile): $($_.Exception.Message)" ([ConsoleColor]::Red)
    exit 1
}

$rootLow = $ProjectRoot.ToLowerInvariant()
if ($data.projectRoot -and $data.projectRoot.ToLowerInvariant() -ne $rootLow) {
    Write-Log "PID file belongs to a different project path ($($data.projectRoot)). Refusing to stop." ([ConsoleColor]::Red)
    exit 1
}

$StopOrder = @("frontend", "backend", "fastapi")
$Remaining = @{}
$StoppedCount = 0

function Test-PidMatchesManaged {
    param([int]$ProcId, [string]$ServiceKey, $Entry)
    if ($ProcId -le 0) { return $false }
    $cim = Get-CimInstance Win32_Process -Filter "ProcessId=$ProcId" -ErrorAction SilentlyContinue
    if (-not $cim) { return $false }

    $nameLow = if ($cim.Name) { $cim.Name.ToLowerInvariant() } else { "" }
    $cmdLow = if ($cim.CommandLine) { $cim.CommandLine.ToLowerInvariant() } else { "" }
    $exeLow = if ($cim.ExecutablePath) { $cim.ExecutablePath.ToLowerInvariant() } else { "" }

    # Never touch MySQL/MariaDB under any circumstance
    if ($nameLow -match "mysql|mariadb") { return $false }

    switch ($ServiceKey) {
        "fastapi" {
            return ($cmdLow -match "ai\.api:app" -or $exeLow.StartsWith($rootLow))
        }
        "backend" {
            return ($cmdLow -match "proctoring-system-.*\.jar" -or $cmdLow -match "com\.university\.proctoring")
        }
        "frontend" {
            return ($nameLow -match "node|cmd" -and ($cmdLow -match "vite" -or $cmdLow -match "npm" -or $cmdLow.Contains($rootLow)))
        }
    }
    return $false
}

$Services = @{}
if ($data.services) {
    foreach ($p in $data.services.PSObject.Properties) {
        $Services[$p.Name] = $p.Value
    }
}

foreach ($key in $StopOrder) {
    if (-not $Services.ContainsKey($key)) { continue }
    $entry = $Services[$key]
    $pidsToCheck = New-Object System.Collections.Generic.List[int]
    if ($entry.pid) { $pidsToCheck.Add([int]$entry.pid) }
    if ($entry.launcherPid -and [int]$entry.launcherPid -ne [int]$entry.pid) {
        $pidsToCheck.Add([int]$entry.launcherPid)
    }

    $stoppedThis = $false
    $stillRunningUnverified = $false
    foreach ($targetPid in $pidsToCheck) {
        $proc = Get-Process -Id $targetPid -ErrorAction SilentlyContinue
        if (-not $proc) { continue }

        if (Test-PidMatchesManaged -ProcId $targetPid -ServiceKey $key -Entry $entry) {
            Write-Log "Stopping managed $key process (PID $targetPid)..." ([ConsoleColor]::Yellow)
            & taskkill.exe /PID $targetPid /T /F 2>$null | Out-Null
            Start-Sleep -Milliseconds 300
            if (-not (Get-Process -Id $targetPid -ErrorAction SilentlyContinue)) {
                $stoppedThis = $true
            }
        } else {
            Write-Log "Skipping PID $targetPid for $key - process no longer matches NEXA (avoiding unrelated app)." ([ConsoleColor]::DarkYellow)
            $stillRunningUnverified = $true
        }
    }

    if ($stoppedThis) {
        Write-Log "  [STOPPED] $key" ([ConsoleColor]::Green)
        $StoppedCount++
    } elseif (-not $stillRunningUnverified) {
        Write-Log "  [ALREADY STOPPED] $key" ([ConsoleColor]::DarkCyan)
    } else {
        $Remaining[$key] = $entry
    }
}

if ($Remaining.Count -eq 0) {
    Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
} else {
    $payload = [ordered]@{
        projectRoot = $ProjectRoot
        updatedAt   = (Get-Date).ToString("o")
        services    = $Remaining
    }
    $payload | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $PidFile -Encoding UTF8
}

Write-Log "Shutdown complete. Stopped $StoppedCount managed service(s). MySQL, logs, DB data, and uploads were preserved." ([ConsoleColor]::Green)
Write-Host "==========================================================" -ForegroundColor Cyan
exit 0
