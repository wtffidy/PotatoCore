@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title Potato Macro Studio

echo.
echo  ==============================================
echo             POTATO MACRO STUDIO
echo  ==============================================
echo.

where py >nul 2>&1
if not errorlevel 1 (
    set "PYTHON=py -3"
) else (
    where python >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Python 3.10 or newer was not found.
        echo Install it from https://www.python.org/downloads/
        echo Enable the Python launcher or Add Python to PATH.
        pause
        exit /b 1
    )
    set "PYTHON=python"
)

%PYTHON% -c "import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)"
if errorlevel 1 (
    echo [ERROR] Python 3.10 or newer is required.
    pause
    exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
    echo [SETUP] Creating a private Python environment...
    %PYTHON% -m venv .venv
    if errorlevel 1 goto :error
)

echo [SETUP] Installing/checking the required package...
".venv\Scripts\python.exe" -m pip install --disable-pip-version-check -r requirements.txt
if errorlevel 1 goto :error

if /i "%~1"=="--setup-only" exit /b 0

echo [RUN] Starting Potato Macro Studio...
".venv\Scripts\pythonw.exe" PotatoMacroRecorder.py
if errorlevel 1 (
    echo.
    echo [ERROR] The GUI exited with a problem. Showing the error output:
    ".venv\Scripts\python.exe" PotatoMacroRecorder.py
    pause
)
exit /b 0

:error
echo.
echo [ERROR] Setup did not complete. Review the message above.
pause
exit /b 1
