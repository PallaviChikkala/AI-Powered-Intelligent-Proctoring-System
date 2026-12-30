@echo off
setlocal EnableExtensions
title NEXA - Shutdown Launcher

set "NEXA_ROOT=%~dp0"
if "%NEXA_ROOT:~-1%"=="\" set "NEXA_ROOT=%NEXA_ROOT:~0,-1%"

set "NEXA_STOPPER=%NEXA_ROOT%\scripts\nexa_stop.ps1"
if not exist "%NEXA_STOPPER%" (
    echo [ERROR] Shutdown script not found: "%NEXA_STOPPER%"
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
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%NEXA_STOPPER%" -ProjectRoot "%NEXA_ROOT%" %PS_ARGS%
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if "%NO_PAUSE%"=="0" pause
exit /b %EXIT_CODE%
