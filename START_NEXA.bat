@echo off
setlocal EnableExtensions
title NEXA - Startup Launcher

set "NEXA_ROOT=%~dp0"
if "%NEXA_ROOT:~-1%"=="\" set "NEXA_ROOT=%NEXA_ROOT:~0,-1%"

set "NEXA_LAUNCHER=%NEXA_ROOT%\scripts\nexa_launcher.ps1"
if not exist "%NEXA_LAUNCHER%" (
    echo [ERROR] Launcher script not found: "%NEXA_LAUNCHER%"
    echo Please ensure the full NEXA project folder was copied intact.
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
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%NEXA_LAUNCHER%" -ProjectRoot "%NEXA_ROOT%" %PS_ARGS%
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if not "%EXIT_CODE%"=="0" (
    echo [FAILED] NEXA startup exited with code %EXIT_CODE%. Check the logs folder for details.
)
if "%NO_PAUSE%"=="0" pause
exit /b %EXIT_CODE%
