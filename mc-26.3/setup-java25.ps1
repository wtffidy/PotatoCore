param(
    [Parameter(Mandatory = $true)]
    [string]$OutputFile
)

$ErrorActionPreference = 'Stop'
# java.exe writes its version information to stderr; do not promote that normal output to a terminating error.
$PSNativeCommandUseErrorActionPreference = $false

function Test-Java25 {
    param([string]$JavaPath)

    if (-not (Test-Path -LiteralPath $JavaPath -PathType Leaf)) {
        return $false
    }

    $previousErrorActionPreference = $ErrorActionPreference
    try {
        # Java writes version details to stderr; keep that normal output from terminating this script.
        $ErrorActionPreference = 'Continue'
        $versionOutput = (& $JavaPath -version 2>&1 | Out-String)
        $javaExitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }

    if ($javaExitCode -ne 0) {
        return $false
    }

    return $versionOutput -match 'version "25(\.|")|openjdk 25'
}

$candidates = [System.Collections.Generic.List[string]]::new()

if ($env:JAVA_HOME) {
    $candidates.Add((Join-Path $env:JAVA_HOME 'bin\java.exe'))
}

$pathJava = Get-Command java.exe -ErrorAction SilentlyContinue
if ($pathJava) {
    $candidates.Add($pathJava.Source)
}

$roots = @(
    (Join-Path $env:ProgramFiles 'Eclipse Adoptium'),
    (Join-Path $env:LOCALAPPDATA 'Programs\Eclipse Adoptium'),
    (Join-Path $env:LOCALAPPDATA 'PotatoCraft\java')
)

foreach ($root in $roots) {
    if (Test-Path -LiteralPath $root -PathType Container) {
        Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -like 'jdk-25*' -or $_.Name -like 'temurin-25*' } |
            ForEach-Object { $candidates.Add((Join-Path $_.FullName 'bin\java.exe')) }
    }
}

$selectedJava = $candidates | Select-Object -Unique | Where-Object { Test-Java25 $_ } | Select-Object -First 1

if (-not $selectedJava) {
    $installRoot = Join-Path $env:LOCALAPPDATA 'PotatoCraft\java'
    $downloadFile = Join-Path $env:TEMP 'potatocraft-temurin-25.zip'

    New-Item -ItemType Directory -Path $installRoot -Force | Out-Null
    Write-Host '[INFO] Downloading Eclipse Temurin JDK 25...'
    Invoke-WebRequest -Uri 'https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jdk/hotspot/normal/eclipse' -OutFile $downloadFile
    Expand-Archive -LiteralPath $downloadFile -DestinationPath $installRoot -Force
    Remove-Item -LiteralPath $downloadFile -Force

    $selectedJava = Get-ChildItem -LiteralPath $installRoot -Directory |
        Where-Object { $_.Name -like 'jdk-25*' -or $_.Name -like 'jdk-25.*' } |
        ForEach-Object { Join-Path $_.FullName 'bin\java.exe' } |
        Where-Object { Test-Java25 $_ } |
        Select-Object -First 1
}

if (-not $selectedJava) {
    throw 'Could not locate a working Java 25 JDK.'
}

$jdkHome = Split-Path -Parent (Split-Path -Parent $selectedJava)
Set-Content -LiteralPath $OutputFile -Value $jdkHome -Encoding ASCII
Write-Host "[INFO] Using Java 25 JDK: $jdkHome"
