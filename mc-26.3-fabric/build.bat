@echo off
setlocal EnableExtensions
cd /d "%~dp0"

set "REPO_ROOT=%~dp0.."
for %%I in ("%REPO_ROOT%") do set "REPO_ROOT=%%~fI"

echo.
echo PotatoCraft Fabric 26.3 - Build
echo --------------------------------
echo.

where git >nul 2>nul
if errorlevel 1 (
    echo [ERROR] Git was not found. Install Git for Windows or run this build from GitHub Desktop's local checkout.
    pause
    exit /b 1
)

for /f "delims=" %%B in ('git -C "%REPO_ROOT%" branch --show-current 2^>nul') do set "CURRENT_BRANCH=%%B"
if not "%CURRENT_BRANCH%"=="main" (
    echo [ERROR] This build expects the repository's main branch.
    echo [INFO] Current branch: %CURRENT_BRANCH%
    echo [INFO] Switch to main in GitHub Desktop, then run this build again.
    pause
    exit /b 1
)

set "GIT_STATUS=%TEMP%\PotatoCraft-Fabric-GitStatus.txt"
git -C "%REPO_ROOT%" status --porcelain > "%GIT_STATUS%"
for %%A in ("%GIT_STATUS%") do if %%~zA GTR 0 (
    del "%GIT_STATUS%" >nul 2>nul
    echo [ERROR] Your working tree has local changes. Nothing was pulled.
    echo [INFO] Commit or stash your changes, then run the build again.
    pause
    exit /b 1
)
del "%GIT_STATUS%" >nul 2>nul

echo [INFO] Checking GitHub for PotatoCore updates...
git -C "%REPO_ROOT%" fetch origin main
if errorlevel 1 (
    echo [ERROR] Could not fetch updates from origin/main.
    pause
    exit /b 1
)

echo [INFO] Rebasing local main commits onto origin/main (local commits are preserved)...
git -C "%REPO_ROOT%" rebase --rebase-merges origin/main
if errorlevel 1 (
    echo.
    echo [ERROR] Could not complete the rebase automatically.
    echo [INFO] Your local commits have not been discarded.
    echo [INFO] Resolve any conflicts, then run: git -C "%REPO_ROOT%" rebase --continue
    echo [INFO] To cancel the rebase instead, run: git -C "%REPO_ROOT%" rebase --abort
    echo [INFO] After the rebase is complete, run build.bat again.
    git -C "%REPO_ROOT%" status
    pause
    exit /b 1
)

echo.
echo [INFO] Repository is up to date.
echo.

set "JAVA_RESULT=%TEMP%\PotatoCraft-Fabric-Java25.txt"
if exist "%JAVA_RESULT%" del "%JAVA_RESULT%"

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\setup-java25.ps1" -OutputFile "%JAVA_RESULT%"
if errorlevel 1 (
    echo [ERROR] Java 25 could not be located or installed.
    pause
    exit /b 1
)

if not exist "%JAVA_RESULT%" (
    echo [ERROR] Java setup did not return a JDK path.
    pause
    exit /b 1
)

set /p "JAVA_HOME="<"%JAVA_RESULT%"
del "%JAVA_RESULT%" >nul 2>nul
if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] Invalid Java 25 installation: %JAVA_HOME%
    pause
    exit /b 1
)

set "PATH=%JAVA_HOME%\bin;%PATH%"
"%JAVA_HOME%\bin\java.exe" -version
echo.

set "GRADLE_VERSION=9.8.2"
set "GRADLE_ROOT=%LOCALAPPDATA%\PotatoCraft"
set "GRADLE_HOME=%GRADLE_ROOT%\gradle-%GRADLE_VERSION%"
set "GRADLE_EXE=%GRADLE_HOME%\bin\gradle.bat"

if exist "%GRADLE_EXE%" goto build
if not exist "%GRADLE_ROOT%" mkdir "%GRADLE_ROOT%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference = 'Stop'; $version = '%GRADLE_VERSION%'; $root = '%GRADLE_ROOT%'; $zip = Join-Path $root ('gradle-' + $version + '-bin.zip'); Invoke-WebRequest -Uri ('https://services.gradle.org/distributions/gradle-' + $version + '-bin.zip') -OutFile $zip; Expand-Archive -LiteralPath $zip -DestinationPath $root -Force; Remove-Item -LiteralPath $zip -Force"
if errorlevel 1 (
    echo [ERROR] Gradle download or extraction failed.
    pause
    exit /b 1
)

:build
call "%GRADLE_EXE%" clean build --no-daemon
if errorlevel 1 (
    echo [ERROR] Fabric 26.3 build failed.
    pause
    exit /b 1
)

echo.
echo [SUCCESS] PotatoCraft Fabric 26.3 built.
echo [INFO] Output: %~dp0build\libs\
echo.
echo [INFO] Installing PotatoCraft into your Minecraft mods folder...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installer\install-mod.ps1" -BuildDirectory "%~dp0build\libs"
if errorlevel 1 (
    echo [WARNING] The build succeeded, but automatic installation did not complete.
    echo [INFO] You can run installer\install-mod.ps1 later to install the built JAR.
    pause
    exit /b 1
)
echo.
echo [SUCCESS] Build and installation complete.
pause
