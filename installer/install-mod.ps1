param(
    [Parameter(Mandatory = $true)]
    [string]$BuildDirectory
)

$ErrorActionPreference = "Stop"

try {
    $BuildDirectory = [System.IO.Path]::GetFullPath($BuildDirectory)
    $sourceJar = Get-ChildItem -LiteralPath $BuildDirectory -Filter "PotatoCraft-Fabric-26.3-*.jar" -File |
        Where-Object { $_.Name -notmatch "-(sources|javadoc|dev)\.jar$" } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1

    if ($null -eq $sourceJar) {
        throw "Could not find the built PotatoCraft Fabric JAR in: $BuildDirectory"
    }

    $settingsDirectory = Join-Path $env:APPDATA "PotatoCraft"
    $settingsFile = Join-Path $settingsDirectory "fabric-install-location.txt"
    $destinationDirectory = $null

    if (Test-Path -LiteralPath $settingsFile -PathType Leaf) {
        $savedPath = (Get-Content -LiteralPath $settingsFile -Raw).Trim()
        if (-not [string]::IsNullOrWhiteSpace($savedPath) -and (Test-Path -LiteralPath $savedPath -PathType Container)) {
            Write-Host ""
            Write-Host "Previously confirmed Minecraft mods folder:"
            Write-Host "  $savedPath" -ForegroundColor Cyan
            $confirmation = Read-Host "Install/replace PotatoCraft here? [Y]es / [N]ew location"
            if ($confirmation -match "^(y|yes)$") {
                $destinationDirectory = (Resolve-Path -LiteralPath $savedPath).Path
            }
        }
    }

    while ($null -eq $destinationDirectory) {
        Write-Host ""
        Write-Host "Enter the full path to the Minecraft instance's mods folder."
        Write-Host "Example: C:\Users\You\curseforge\minecraft\Instances\Your Modpack\mods"
        $enteredPath = (Read-Host "Mods folder").Trim().Trim('"')

        if ([string]::IsNullOrWhiteSpace($enteredPath)) {
            Write-Host "[ERROR] A destination folder is required." -ForegroundColor Red
            continue
        }

        if (-not (Test-Path -LiteralPath $enteredPath -PathType Container)) {
            Write-Host "[ERROR] That folder does not exist. Open your modpack's mods folder and copy its path." -ForegroundColor Red
            continue
        }

        $candidate = (Resolve-Path -LiteralPath $enteredPath).Path
        Write-Host ""
        Write-Host "Please confirm this install location:"
        Write-Host "  $candidate" -ForegroundColor Cyan
        $confirmation = Read-Host "Remember this folder and install/replace PotatoCraft here? [Y]es / [N]o"
        if ($confirmation -match "^(y|yes)$") {
            $destinationDirectory = $candidate
            New-Item -ItemType Directory -Path $settingsDirectory -Force | Out-Null
            Set-Content -LiteralPath $settingsFile -Value $destinationDirectory -Encoding UTF8
        }
    }

    $destinationJar = Join-Path $destinationDirectory "PotatoCraft-Fabric-26.3.jar"
    $temporaryJar = "$destinationJar.installing"

    Write-Host ""
    Write-Host "Installing:"
    Write-Host "  From: $($sourceJar.FullName)"
    Write-Host "  To:   $destinationJar"

    Copy-Item -LiteralPath $sourceJar.FullName -Destination $temporaryJar -Force
    Move-Item -LiteralPath $temporaryJar -Destination $destinationJar -Force

    Get-ChildItem -LiteralPath $destinationDirectory -File |
        Where-Object {
            $_.FullName -ne $destinationJar -and
            $_.Name -match '^Potato ?Craft-Fabric-26\.3(?:-.*)?\.jar$'
        } |
        Remove-Item -Force

    Write-Host ""
    Write-Host "[SUCCESS] Installed PotatoCraft. Existing PotatoCraft Fabric 26.3 JAR was replaced." -ForegroundColor Green
    Write-Host "[INFO] Saved install location: $settingsFile"
    exit 0
}
catch {
    Write-Host ""
    Write-Host "[ERROR] $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
