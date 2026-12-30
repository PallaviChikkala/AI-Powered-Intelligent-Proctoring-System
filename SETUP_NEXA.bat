@echo off
setlocal EnableExtensions
title NEXA - First-Time Setup

set "NEXA_ROOT=%~dp0"
if "%NEXA_ROOT:~-1%"=="\" set "NEXA_ROOT=%NEXA_ROOT:~0,-1%"

set "SETUP_SCRIPT=%NEXA_ROOT%\scripts\setup_nexa.ps1"
if not exist "%SETUP_SCRIPT%" (
    echo [ERROR] Setup script not found: "%SETUP_SCRIPT%"
    if /I not "%~1"=="-NoPause" pause
    exit /b 1
)

set "NO_PAUSE=0"
set "PS_ARGS="
:parse_args
if "%~1"=="" goto run_ps
if /I "%~1"=="-NoPause" (
    set "NO_PAUSE=1"
) else (
    set "PS_ARGS=%PS_ARGS% %1"
)
shift
goto parse_args

:run_ps
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%SETUP_SCRIPT%" -ProjectRoot "%NEXA_ROOT%" %PS_ARGS%
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if "%EXIT_CODE%"=="0" (
    echo [OK] NEXA setup finished. Configure .env if not done yet, then run START_NEXA.bat.
) else (
    echo [FAILED] NEXA setup exited with code %EXIT_CODE%. Review the messages above.
)
if "%NO_PAUSE%"=="0" pause
exit /b %EXIT_CODE%
