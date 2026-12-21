# Starts the Spring Boot backend using Java 21 LTS and environment-configured MySQL
param(
    [string]$Profile = "default"
)

$ErrorActionPreference = "Stop"

if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $jbr = "C:\Program Files\Android\Android Studio\jbr"
    if (Test-Path "$jbr\bin\java.exe") {
        $env:JAVA_HOME = $jbr
    }
}

$gradle = "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.4.1-bin\arn2x92ynaizyzdaamcbpbhtj\gradle-9.4.1\bin\gradle.bat"
if (-not (Test-Path $gradle)) {
    $gradle = "gradle"
}

if (-not $env:DB_HOST) { $env:DB_HOST = "localhost" }
if (-not $env:DB_PORT) { $env:DB_PORT = "3306" }
if (-not $env:DB_NAME) { $env:DB_NAME = "university_proctoring" }
if (-not $env:DB_USERNAME) { $env:DB_USERNAME = "root" }

Write-Host "Starting University Proctoring Backend (Profile: $Profile, DB: $($env:DB_HOST):$($env:DB_PORT)/$($env:DB_NAME))..."
Set-Location "$PSScriptRoot\..\backend"
if ($Profile -eq "h2") {
    & $gradle bootRun "--args=--spring.profiles.active=h2"
} else {
    & $gradle bootRun
}
