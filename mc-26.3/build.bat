@echo off
setlocal
cd /d "%~dp0"

echo.
echo PotatoCraft 26.3 - Build
echo -----------------------
echo.

set "JAVA_RESULT=%TEMP%\PotatoCraft-Java25.txt"
if exist "%JAVA_RESULT%" del "%JAVA_RESULT%"

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-java25.ps1" -OutputFile "%JAVA_RESULT%"
if errorlevel 1 (
    echo.
    echo [ERROR] A Java 25 JDK could not be located or installed.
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
echo [INFO] Using Java 25: %JAVA_HOME%
"%JAVA_HOME%\bin\java.exe" -version
echo.

set "GRADLE_VERSION=9.9.2"
set "GRADLE_ROOT=%LOCALAPPDATA%\PotatoCraft"
set "GRADLE_HOME=%GRADLE_ROOT%\gradle-%GRADLE_VERSION%"
set "GRADLE_EXE=%GRADLE_HOME%\bin\gradle.bat"

if exist "%GRADLE_EXE%" goto build

echo [INFO] Gradle %GRADLE_VERSION% is not installed.
echo [INFO] Downloading the Gradle distribution...

if not exist "%GRADLE_ROOT%" mkdir "%GRADLE_ROOT%"
if errorlevel 1 (
    echo [ERROR] Could not create %GRADLE_ROOT%.
    pause
    exit /b 1
)

powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference = 'Stop'; $version = '%GRADLE_VERSION%'; $root = '%GRADLE_ROOT%'; $zip = Join-Path $root ('gradle-' + $version + '-bin.zip'); Invoke-WebRequest -Uri ('https://services.gradle.org/distributions/gradle-' + $version + '-bin.zip') -OutFile $zip; Expand-Archive -LiteralPath $zip -DestinationPath $root -Force; Remove-Item -LiteralPath $zip -Force"
if errorlevel 1 (
    echo [ERROR] Gradle download or extraction failed.
    pause
    exit /b 1
)

if not exist "%GRADLE_EXE%" (
    echo [ERROR] Gradle was not found after extraction.
    pause
    exit /b 1
)

:build
echo [INFO] Building PotatoCraft 26.3 with Forge 66.1.9...
echo.

call "%GRADLE_EXE%" clean build --no-daemon
if errorlevel 1 (
    echo.
    echo [ERROR] PotatoCraft 26.3 build failed.
    pause
    exit /b 1
)

echo.
echo [SUCCESS] Build completed.
echo [INFO] Output: %~dp0build\libs\PotatoCraft-26.3-0.1.0.jar
pause
