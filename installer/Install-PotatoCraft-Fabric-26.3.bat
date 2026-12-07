@echo off
setlocal
title PotatoCraft Fabric 26.3 Installer
cd /d "%~dp0"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Install-PotatoCraft-Fabric-26.3.ps1"
if errorlevel 1 (
    echo.
    echo PotatoCraft installation did not complete.
    pause
    exit /b 1
)
