# Starts the Spring Boot backend using Java 21 LTS and environment-configured MySQL
param(
    [string]$Profile = "default"
)

$ErrorActionPreference = "Stop"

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
