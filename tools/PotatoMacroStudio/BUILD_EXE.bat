@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title Build Potato Macro Studio

echo.
echo  ==============================================
echo          BUILD POTATO MACRO STUDIO EXE
echo  ==============================================
echo.

call START.bat --setup-only
if errorlevel 1 (
    echo [ERROR] Dependency setup failed.
    pause
    exit /b 1
)

".venv\Scripts\python.exe" -m pip install --disable-pip-version-check "pyinstaller>=6.10,<7"
if errorlevel 1 goto :error

if exist build rmdir /s /q build
if exist dist rmdir /s /q dist

".venv\Scripts\pyinstaller.exe" --noconfirm --clean --onefile --windowed ^
    --name PotatoMacroStudio ^
    --collect-submodules pynput ^
    --hidden-import pynput.keyboard._win32 ^
    --hidden-import pynput.mouse._win32 ^
    PotatoMacroRecorder.py

if errorlevel 1 goto :error

echo.
echo [SUCCESS] EXE created:
echo %~dp0dist\PotatoMacroStudio.exe
pause
exit /b 0

:error
echo.
echo [ERROR] EXE build failed.
pause
exit /b 1
