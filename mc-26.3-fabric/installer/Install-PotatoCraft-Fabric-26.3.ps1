param([string]$InstancePath, [string]$JarPath, [string]$LogPath)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
$Repo = "wtffidy/PotatoCore"
$TagPrefix = "potatocraft-fabric-26.3-v"
$Mc = "26.3"
$LoaderMin = "0.20.1"
$ApiMin = "0.167.0+26.3"

function Say([string]$s) { Write-Host "[INFO] $s" -ForegroundColor Cyan }
function Ok([string]$s) { Write-Host "[ OK ] $s" -ForegroundColor Green }
function Die([string]$s) { throw $s }
function Ver([string]$s) { try { return [version](($s -split "\+", 2)[0]) } catch { return $null } }
function Meets([string]$a, [string]$b) { $av = Ver $a; $bv = Ver $b; return ($null -ne $av -and $null -ne $bv -and $av -ge $bv) }

function Test-Java25([string]$p) {
    if (-not (Test-Path -LiteralPath $p -PathType Leaf)) { return $false }
    $v = (& $p -version 2>&1 | Out-String)
    return $v -match 'version "25(\.|")|openjdk 25'
}
function Get-Java25 {
    $paths = @()
    if ($env:JAVA_HOME) { $paths += (Join-Path $env:JAVA_HOME "bin\java.exe") }
    $cmd = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($cmd) { $paths += $cmd.Source }
    foreach ($root in @((Join-Path $env:ProgramFiles "Eclipse Adoptium"), (Join-Path $env:LOCALAPPDATA "PotatoCraft\java"))) {
        if (Test-Path -LiteralPath $root -PathType Container) {
            foreach ($d in Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue) { $paths += (Join-Path $d.FullName "bin\java.exe") }
        }
    }
    foreach ($p in ($paths | Select-Object -Unique)) { if (Test-Java25 $p) { return $p } }
    $root = Join-Path $env:LOCALAPPDATA "PotatoCraft\java"
    $zip = Join-Path $env:TEMP "potatocraft-jre25.zip"
    New-Item -ItemType Directory -Path $root -Force | Out-Null
    Say "Java 25 not found. Downloading a private Temurin 25 runtime..."
    Invoke-WebRequest -Uri "https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jre/hotspot/normal/eclipse" -OutFile $zip
    Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
    Remove-Item -LiteralPath $zip -Force
    foreach ($d in Get-ChildItem -LiteralPath $root -Directory) {
        $p = Join-Path $d.FullName "bin\java.exe"
        if (Test-Java25 $p) { return $p }
    }
    Die "Could not install a working Java 25 runtime."
}
function Read-Instance([string]$path, [string]$kind) {
    $path = [IO.Path]::GetFullPath($path)
    $leaf = Split-Path -Leaf $path
    $parent = Split-Path -Parent $path

    # The manual picker may target the launcher's game subfolder instead of its instance root.
    if ($kind -eq "Manual" -and $leaf -eq "minecraft" -and (Test-Path -LiteralPath (Join-Path $parent "minecraftinstance.json"))) {
        $path = $parent
        $kind = "CurseForge"
    } elseif ($kind -eq "Manual" -and $leaf -eq ".minecraft" -and (Test-Path -LiteralPath (Join-Path $parent "mmc-pack.json"))) {
        $path = $parent
        $kind = "Prism"
    }

    $game = $path
    if ($kind -eq "Prism" -and (Test-Path -LiteralPath (Join-Path $path ".minecraft"))) {
        $game = Join-Path $path ".minecraft"
    } elseif ($kind -eq "CurseForge" -and (Test-Path -LiteralPath (Join-Path $path "minecraft"))) {
        $game = Join-Path $path "minecraft"
    }
    $mc = ""; $loader = ""
    $cf = Join-Path $path "minecraftinstance.json"
    if (Test-Path -LiteralPath $cf) {
        $j = Get-Content -LiteralPath $cf -Raw | ConvertFrom-Json
        if ($j.minecraft.version) { $mc = [string]$j.minecraft.version }
        if ($j.baseModLoader.name -match 'fabric-(?<l>[0-9.]+)(?:-(?<m>[0-9.]+))?') { $loader = $Matches.l; if (-not $mc -and $Matches.m) { $mc = $Matches.m } }
        $kind = "CurseForge"
    }
    $prism = Join-Path $path "mmc-pack.json"
    if (Test-Path -LiteralPath $prism) {
        $j = Get-Content -LiteralPath $prism -Raw | ConvertFrom-Json
        foreach ($c in $j.components) {
            if ($c.uid -eq "net.minecraft") { $mc = [string]$c.version }
            if ($c.uid -eq "net.fabricmc.fabric-loader") { $loader = [string]$c.version }
        }
        $kind = "Prism"
    }
    $versions = Join-Path $game "versions"
    if (Test-Path -LiteralPath $versions -PathType Container) {
        if (-not $mc -and (Test-Path -LiteralPath (Join-Path $versions $Mc))) { $mc = $Mc }
        if (-not $loader) {
            $v = Get-ChildItem -LiteralPath $versions -Directory | Where-Object { $_.Name -match '^fabric-loader-(?<l>[0-9.]+)-26\.3(?:-|$)' } | Select-Object -First 1
            if ($v) { $loader = $Matches.l }
        }
        if ($kind -eq "Manual") { $kind = "Minecraft Launcher" }
    }
    return [pscustomobject]@{ Name=(Split-Path -Leaf $path); Root=$path; Game=$game; Mods=(Join-Path $game "mods"); Minecraft=$mc; Loader=$loader; Kind=$kind }
}
function Find-Instances {
    $items = @()
    $cfRoots = @((Join-Path $env:USERPROFILE "curseforge\minecraft\Instances"), (Join-Path $env:USERPROFILE "Documents\CurseForge\Minecraft\Instances"), $env:CURSEFORGE_INSTANCES_DIR)
    foreach ($root in $cfRoots) {
        if ($root -and (Test-Path -LiteralPath $root -PathType Container)) {
            foreach ($d in Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue) {
                if (Test-Path -LiteralPath (Join-Path $d.FullName "minecraftinstance.json")) { $items += (Read-Instance $d.FullName "CurseForge") }
            }
        }
    }
    $prismRoots = @((Join-Path $env:APPDATA "PrismLauncher\instances"), (Join-Path $env:LOCALAPPDATA "PrismLauncher\instances"), (Join-Path $env:APPDATA "MultiMC\instances"))
    foreach ($root in $prismRoots) {
        if ($root -and (Test-Path -LiteralPath $root -PathType Container)) {
            foreach ($d in Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue) {
                if (Test-Path -LiteralPath (Join-Path $d.FullName "mmc-pack.json")) { $items += (Read-Instance $d.FullName "Prism") }
            }
        }
    }
    $vanilla = Join-Path $env:APPDATA ".minecraft"
    if (Test-Path -LiteralPath (Join-Path $vanilla "versions")) { $items += (Read-Instance $vanilla "Manual") }
    return @($items | Where-Object { $_.Minecraft -eq $Mc })
}
function Select-Instance {
    if (-not [string]::IsNullOrWhiteSpace($InstancePath)) {
        $path = [IO.Path]::GetFullPath($InstancePath)
        $kind = "Manual"
        if (Test-Path -LiteralPath (Join-Path $path "minecraftinstance.json")) { $kind = "CurseForge" }
        if (Test-Path -LiteralPath (Join-Path $path "mmc-pack.json")) { $kind = "Prism" }
        return (Read-Instance $path $kind)
    }
    $items = @(Find-Instances)
    if ($items.Count -gt 0) {
        Write-Host ""
        Write-Host "Minecraft 26.3 instances:"
        for ($i=0; $i -lt $items.Count; $i++) {
            $f = if ($items[$i].Loader) { "Fabric $($items[$i].Loader)" } else { "Fabric missing" }
            Write-Host ("[{0}] {1} | {2} | {3}" -f ($i+1), $items[$i].Name, $items[$i].Kind, $f)
            Write-Host ("    {0}" -f $items[$i].Game)
        }
        Write-Host "[M] Browse manually"
        $choice = Read-Host "Select instance"
        if ($choice -match '^\d+$' -and [int]$choice -ge 1 -and [int]$choice -le $items.Count) { return $items[[int]$choice-1] }
    }
    Add-Type -AssemblyName System.Windows.Forms
    $picker = New-Object System.Windows.Forms.FolderBrowserDialog
    $picker.Description = "Select the Minecraft 26.3 game directory or launcher instance folder."
    $picker.ShowNewFolderButton = $false
    if ($picker.ShowDialog() -ne [System.Windows.Forms.DialogResult]::OK) { Die "No instance selected." }
    $path = [IO.Path]::GetFullPath($picker.SelectedPath)
    if ((Split-Path -Leaf $path) -eq "mods") { $path = Split-Path -Parent $path }
    $kind = "Manual"
    if (Test-Path -LiteralPath (Join-Path $path "minecraftinstance.json")) { $kind = "CurseForge" }
    if (Test-Path -LiteralPath (Join-Path $path "mmc-pack.json")) { $kind = "Prism" }
    $item = Read-Instance $path $kind
    if (-not $item.Minecraft) {
        $answer = Read-Host "Could not verify Minecraft 26.3. Confirm this is the correct game directory? [y/N]"
        if ($answer -notmatch '^(y|yes)$') { Die "Selected folder was not confirmed." }
        $item.Minecraft = $Mc
    }
    return $item
}
function Install-Loader($item, [string]$java) {
    if ($item.Kind -ne "Minecraft Launcher") { Die "Fabric Loader $LoaderMin is missing or too old. Create/update a Fabric 26.3 instance in $($item.Kind) first. Launcher-managed metadata will not be rewritten." }
    $info = Invoke-RestMethod -Uri "https://meta.fabricmc.net/v2/versions/installer"
    $iv = [string]$info[0].version
    if (-not $iv) { Die "Could not resolve Fabric Installer version." }
    $jar = Join-Path $env:TEMP "fabric-installer-$iv.jar"
    Invoke-WebRequest -Uri "https://maven.fabricmc.net/net/fabricmc/fabric-installer/$iv/fabric-installer-$iv.jar" -OutFile $jar
    Say "Installing Fabric Loader $LoaderMin..."
    $argLine = '-jar "' + $jar + '" client -dir "' + $item.Game + '" -mcversion ' + $Mc + ' -loader ' + $LoaderMin
    $p = Start-Process -FilePath $java -ArgumentList $argLine -Wait -PassThru -NoNewWindow
    Remove-Item -LiteralPath $jar -Force -ErrorAction SilentlyContinue
    if ($p.ExitCode -ne 0) { Die "Fabric installer failed with exit code $($p.ExitCode)." }
    $item.Loader = $LoaderMin
    Ok "Fabric Loader $LoaderMin installed."
}
function Get-ApiVersion([string]$mods) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $found = @()
    foreach ($jar in Get-ChildItem -LiteralPath $mods -Filter "fabric-api-*.jar" -File -ErrorAction SilentlyContinue) {
        $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
        try {
            $entry = $zip.GetEntry("fabric.mod.json")
            if ($entry) {
                $reader = New-Object IO.StreamReader($entry.Open())
                try {
                    $m = $reader.ReadToEnd() | ConvertFrom-Json
                    if ($m.id -eq "fabric-api") { $found += [string]$m.version }
                } finally { $reader.Dispose() }
            }
        } finally { $zip.Dispose() }
    }
    $best = $found | Sort-Object { Ver $_ } -Descending | Select-Object -First 1
    return $best
}
function Install-Api([string]$mods) {
    $installed = Get-ApiVersion $mods
    if (($installed -match '\+26\.3$') -and (Meets $installed $ApiMin)) {
        Ok "Fabric API $installed already meets the requirement."
        return
    }
    $versions = Invoke-RestMethod -Uri "https://api.modrinth.com/v2/project/fabric-api/version?game_versions=%5B%2226.3%22%5D&loaders=%5B%22fabric%22%5D"
    $v = $versions | Where-Object { (Meets $_.version_number $ApiMin) -and $_.files } | Sort-Object { [datetime]$_.date_published } -Descending | Select-Object -First 1
    if (-not $v) { Die "No Fabric API version meeting $ApiMin was found for Minecraft 26.3." }
    $file = $v.files | Where-Object { $_.primary } | Select-Object -First 1
    if (-not $file) { $file = $v.files | Select-Object -First 1 }
    if (-not $file) { Die "The selected Fabric API release has no downloadable file." }
    $temp = Join-Path $env:TEMP $file.filename
    Say "Downloading Fabric API $($v.version_number)..."
    Invoke-WebRequest -Uri $file.url -OutFile $temp
    if ($file.hashes.sha512) {
        $hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($hash -ne ([string]$file.hashes.sha512).ToLowerInvariant()) {
            Remove-Item $temp -Force
            Die "Fabric API SHA-512 check failed."
        }
    }
    Get-ChildItem -LiteralPath $mods -Filter "fabric-api-*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force
    Move-Item -LiteralPath $temp -Destination (Join-Path $mods $file.filename) -Force
    Ok "Fabric API $($v.version_number) installed."
}
function Install-PinnedMod([string]$mods, [string]$projectId, [string]$versionId, [string]$name, [string]$filePattern) {
    $version = Invoke-RestMethod -Uri "https://api.modrinth.com/v2/version/$versionId"
    if ($version.project_id -ne $projectId) {
        Die "$name version ID resolved to unexpected Modrinth project '$($version.project_id)'."
    }
    if (-not ($version.game_versions -contains $Mc) -or -not ($version.loaders -contains "fabric")) {
        Die "$name release $versionId is not marked compatible with Fabric $Mc."
    }
    $file = $version.files | Where-Object { $_.primary } | Select-Object -First 1
    if (-not $file) { $file = $version.files | Select-Object -First 1 }
    if (-not $file) { Die "$name release has no downloadable file." }
    $temp = Join-Path $env:TEMP $file.filename
    Say "Downloading $name $($version.version_number)..."
    Invoke-WebRequest -Uri $file.url -OutFile $temp
    if ($file.hashes.sha512) {
        $hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($hash -ne ([string]$file.hashes.sha512).ToLowerInvariant()) {
            Remove-Item $temp -Force
            Die "$name SHA-512 check failed."
        }
    }
    Get-ChildItem -LiteralPath $mods -Filter $filePattern -File -ErrorAction SilentlyContinue | Remove-Item -Force
    Move-Item -LiteralPath $temp -Destination (Join-Path $mods $file.filename) -Force
    Ok "$name $($version.version_number) installed."
}
function Install-Shader([string]$shaderpacks, [string]$projectSlug, [string]$displayName) {
    $uri = "https://api.modrinth.com/v2/project/$projectSlug/version?game_versions=%5B%2226.3%22%5D&loaders=%5B%22iris%22%5D"
    $versions = Invoke-RestMethod -Uri $uri
    $version = $versions | Where-Object { $_.files } | Sort-Object { [datetime]$_.date_published } -Descending | Select-Object -First 1
    if (-not $version) { Die "No Iris-compatible $displayName release was found for Minecraft 26.3." }
    $file = $version.files | Where-Object { $_.primary } | Select-Object -First 1
    if (-not $file) { $file = $version.files | Select-Object -First 1 }
    if (-not $file) { Die "$displayName has no downloadable shader archive." }
    $temp = Join-Path $env:TEMP $file.filename
    Say "Downloading shader: $displayName $($version.version_number)..."
    Invoke-WebRequest -Uri $file.url -OutFile $temp
    if ($file.hashes.sha512) {
        $hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($hash -ne ([string]$file.hashes.sha512).ToLowerInvariant()) {
            Remove-Item $temp -Force
            Die "$displayName SHA-512 check failed."
        }
    }
    Move-Item -LiteralPath $temp -Destination (Join-Path $shaderpacks $file.filename) -Force
    Ok "$displayName installed."
}
function Install-Mod([string]$mods) {
    if (-not [string]::IsNullOrWhiteSpace($JarPath)) {
        if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) { Die "The bundled PotatoCraft JAR is missing." }
        $jarName = Split-Path -Leaf $JarPath
        if ($jarName -notmatch '^PotatoCraft-Fabric-26\.3-.*\.jar = @{ Accept="application/vnd.github+json"; "User-Agent"="PotatoCraft-Installer" }
    $releases = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=100" -Headers $headers
    $release = $releases | Where-Object { -not $_.draft -and $_.tag_name.StartsWith($TagPrefix, [StringComparison]::OrdinalIgnoreCase) } | Sort-Object { [datetime]$_.published_at } -Descending | Select-Object -First 1
    if (-not $release) { Die "No published PotatoCraft Fabric 26.3 release found." }
    $asset = $release.assets | Where-Object { $_.name -match '^PotatoCraft-Fabric-26\.3-.*\.jar$' -and $_.name -notmatch '(sources|javadoc|dev)\.jar$' } | Select-Object -First 1
    if (-not $asset) { Die "The latest release does not contain the mod JAR." }
    $temp = Join-Path $env:TEMP $asset.name
    Say "Downloading PotatoCraft $($release.tag_name)..."
    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $temp
    if ($asset.digest -match '^sha256:(?<hash>[a-fA-F0-9]{64})$') {
        $actual = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -ne $Matches.hash.ToLowerInvariant()) { Remove-Item $temp -Force; Die "PotatoCraft SHA-256 check failed." }
    }
    Get-ChildItem -LiteralPath $mods -Filter "PotatoCraft-Fabric-26.3-*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force
    Move-Item -LiteralPath $temp -Destination (Join-Path $mods $asset.name) -Force
    Ok "PotatoCraft $($release.tag_name) installed."
}
try {
    Write-Host ""
    Write-Host "PotatoCraft Fabric 26.3 Installer" -ForegroundColor Magenta
    Write-Host "This installs the PotatoCraft client pack: PotatoCraft, Fabric API, Sodium, Iris, and curated shaders."
    $instance = Select-Instance
    if ($instance.Minecraft -ne $Mc) { Die "Minecraft $Mc is required. Selected version: $($instance.Minecraft)." }

    $shaderpacks = Join-Path $instance.Game "shaderpacks"
    Write-Host ""
    Write-Host "Installation destination" -ForegroundColor Yellow
    Write-Host ("Launcher:      {0}" -f $instance.Kind)
    Write-Host ("Instance:      {0}" -f $instance.Name)
    Write-Host ("Instance root: {0}" -f $instance.Root)
    Write-Host ("Game folder:   {0}" -f $instance.Game) -ForegroundColor Cyan
    Write-Host ("Mods folder:   {0}" -f $instance.Mods)
    Write-Host ("Shaderpacks:   {0}" -f $shaderpacks)
    Write-Host ""
    Write-Host "The installer will update PotatoCraft and its managed dependencies in this instance." -ForegroundColor Yellow
    if ([string]::IsNullOrWhiteSpace($InstancePath)) {
        $confirmation = Read-Host "Type INSTALL to confirm this exact destination"
        if ($confirmation -cne "INSTALL") { Die "Installation cancelled. No instance files were changed." }
    }

    $java = Get-Java25
    Ok "Java 25 runtime ready."
    if (-not (Meets $instance.Loader $LoaderMin)) { Install-Loader $instance $java }
    else { Ok "Fabric Loader $($instance.Loader) is compatible." }
    New-Item -ItemType Directory -Path $instance.Mods -Force | Out-Null
    Install-Api $instance.Mods
    Install-Mod $instance.Mods
    Install-PinnedMod $instance.Mods "AANobbMI" "bAZQdGpg" "Sodium" "sodium-*.jar"
    Install-PinnedMod $instance.Mods "YL57xq9U" "vTN4NRGW" "Iris" "iris-*.jar"
    New-Item -ItemType Directory -Path $shaderpacks -Force | Out-Null
    Install-Shader $shaderpacks "complementary-reimagined" "Complementary Reimagined"
    Install-Shader $shaderpacks "complementary-unbound" "Complementary Unbound"
    Install-Shader $shaderpacks "bsl-shaders" "BSL Shaders"
    Install-Shader $shaderpacks "makeup-ultra-fast-shaders" "MakeUp Ultra Fast"
    if ($instance.Kind -eq "Prism") {
        $cfg = Join-Path $instance.Root "instance.cfg"
        if (Test-Path -LiteralPath $cfg) {
            $cfgText = Get-Content -LiteralPath $cfg -Raw
            $javaValue = $java.Replace("\", "/")
            if ($cfgText -match '(?m)^JavaPath=.*$') { $cfgText = [regex]::Replace($cfgText, '(?m)^JavaPath=.*$', "JavaPath=$javaValue") } else { $cfgText += [Environment]::NewLine + "JavaPath=$javaValue" + [Environment]::NewLine }
            if ($cfgText -match '(?m)^OverrideJavaLocation=.*$') { $cfgText = [regex]::Replace($cfgText, '(?m)^OverrideJavaLocation=.*$', "OverrideJavaLocation=true") } else { $cfgText += "OverrideJavaLocation=true" + [Environment]::NewLine }
            Set-Content -LiteralPath $cfg -Value $cfgText -Encoding UTF8
            Say "Configured Prism to use Java 25."
        }
    }
    Write-Host ""
    Ok "Installation completed."
    Write-Host "Instance: $($instance.Name)"
    Write-Host "Mods: $($instance.Mods)"
    Write-Host "Java 25: $java"
    Write-Host "Launch the Minecraft 26.3 Fabric profile. Baritone is bundled; JEI is optional."
    Write-Host "Graphics: Sodium + Iris. Shader packs are available in Video Settings > Shader Packs."
}
catch {
    Write-Host ""
    Write-Host "[ERROR] $($_.Exception.Message)" -ForegroundColor Red
    if (-not [string]::IsNullOrWhiteSpace($LogPath)) { $_ | Out-String | Set-Content -LiteralPath $LogPath -Encoding UTF8 }
    if ([string]::IsNullOrWhiteSpace($InstancePath)) { Read-Host "Press Enter to close" }
    exit 1
}
if ([string]::IsNullOrWhiteSpace($InstancePath)) { Read-Host "Press Enter to close" }
exit 0
) { Die "The bundled PotatoCraft JAR has an unexpected filename." }
        $temp = Join-Path $env:TEMP $jarName
        Copy-Item -LiteralPath $JarPath -Destination $temp -Force
        Get-ChildItem -LiteralPath $mods -Filter "PotatoCraft-Fabric-26.3-*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force
        Move-Item -LiteralPath $temp -Destination (Join-Path $mods $jarName) -Force
        Ok "Bundled PotatoCraft JAR installed."
        return
    }
    $headers = @{ Accept="application/vnd.github+json"; "User-Agent"="PotatoCraft-Installer" }
    $releases = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=100" -Headers $headers
    $release = $releases | Where-Object { -not $_.draft -and $_.tag_name.StartsWith($TagPrefix, [StringComparison]::OrdinalIgnoreCase) } | Sort-Object { [datetime]$_.published_at } -Descending | Select-Object -First 1
    if (-not $release) { Die "No published PotatoCraft Fabric 26.3 release found." }
    $asset = $release.assets | Where-Object { $_.name -match '^PotatoCraft-Fabric-26\.3-.*\.jar$' -and $_.name -notmatch '(sources|javadoc|dev)\.jar$' } | Select-Object -First 1
    if (-not $asset) { Die "The latest release does not contain the mod JAR." }
    $temp = Join-Path $env:TEMP $asset.name
    Say "Downloading PotatoCraft $($release.tag_name)..."
    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $temp
    if ($asset.digest -match '^sha256:(?<hash>[a-fA-F0-9]{64})$') {
        $actual = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -ne $Matches.hash.ToLowerInvariant()) { Remove-Item $temp -Force; Die "PotatoCraft SHA-256 check failed." }
    }
    Get-ChildItem -LiteralPath $mods -Filter "PotatoCraft-Fabric-26.3-*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force
    Move-Item -LiteralPath $temp -Destination (Join-Path $mods $asset.name) -Force
    Ok "PotatoCraft $($release.tag_name) installed."
}
try {
    Write-Host ""
    Write-Host "PotatoCraft Fabric 26.3 Installer" -ForegroundColor Magenta
    Write-Host "This installs the PotatoCraft client pack: PotatoCraft, Fabric API, Sodium, Iris, and curated shaders."
    $instance = Select-Instance
    if ($instance.Minecraft -ne $Mc) { Die "Minecraft $Mc is required. Selected version: $($instance.Minecraft)." }

    $shaderpacks = Join-Path $instance.Game "shaderpacks"
    Write-Host ""
    Write-Host "Installation destination" -ForegroundColor Yellow
    Write-Host ("Launcher:      {0}" -f $instance.Kind)
    Write-Host ("Instance:      {0}" -f $instance.Name)
    Write-Host ("Instance root: {0}" -f $instance.Root)
    Write-Host ("Game folder:   {0}" -f $instance.Game) -ForegroundColor Cyan
    Write-Host ("Mods folder:   {0}" -f $instance.Mods)
    Write-Host ("Shaderpacks:   {0}" -f $shaderpacks)
    Write-Host ""
    Write-Host "The installer will update PotatoCraft and its managed dependencies in this instance." -ForegroundColor Yellow
    $confirmation = Read-Host "Type INSTALL to confirm this exact destination"
    if ($confirmation -cne "INSTALL") { Die "Installation cancelled. No instance files were changed." }

    $java = Get-Java25
    Ok "Java 25 runtime ready."
    if (-not (Meets $instance.Loader $LoaderMin)) { Install-Loader $instance $java }
    else { Ok "Fabric Loader $($instance.Loader) is compatible." }
    New-Item -ItemType Directory -Path $instance.Mods -Force | Out-Null
    Install-Api $instance.Mods
    Install-Mod $instance.Mods
    Install-PinnedMod $instance.Mods "AANobbMI" "bAZQdGpg" "Sodium" "sodium-*.jar"
    Install-PinnedMod $instance.Mods "YL57xq9U" "vTN4NRGW" "Iris" "iris-*.jar"
    New-Item -ItemType Directory -Path $shaderpacks -Force | Out-Null
    Install-Shader $shaderpacks "complementary-reimagined" "Complementary Reimagined"
    Install-Shader $shaderpacks "complementary-unbound" "Complementary Unbound"
    Install-Shader $shaderpacks "bsl-shaders" "BSL Shaders"
    Install-Shader $shaderpacks "makeup-ultra-fast-shaders" "MakeUp Ultra Fast"
    if ($instance.Kind -eq "Prism") {
        $cfg = Join-Path $instance.Root "instance.cfg"
        if (Test-Path -LiteralPath $cfg) {
            $cfgText = Get-Content -LiteralPath $cfg -Raw
            $javaValue = $java.Replace("\", "/")
            if ($cfgText -match '(?m)^JavaPath=.*$') { $cfgText = [regex]::Replace($cfgText, '(?m)^JavaPath=.*$', "JavaPath=$javaValue") } else { $cfgText += [Environment]::NewLine + "JavaPath=$javaValue" + [Environment]::NewLine }
            if ($cfgText -match '(?m)^OverrideJavaLocation=.*$') { $cfgText = [regex]::Replace($cfgText, '(?m)^OverrideJavaLocation=.*$', "OverrideJavaLocation=true") } else { $cfgText += "OverrideJavaLocation=true" + [Environment]::NewLine }
            Set-Content -LiteralPath $cfg -Value $cfgText -Encoding UTF8
            Say "Configured Prism to use Java 25."
        }
    }
    Write-Host ""
    Ok "Installation completed."
    Write-Host "Instance: $($instance.Name)"
    Write-Host "Mods: $($instance.Mods)"
    Write-Host "Java 25: $java"
    Write-Host "Launch the Minecraft 26.3 Fabric profile. Baritone is bundled; JEI is optional."
    Write-Host "Graphics: Sodium + Iris. Shader packs are available in Video Settings > Shader Packs."
}
catch {
    Write-Host ""
    Write-Host "[ERROR] $($_.Exception.Message)" -ForegroundColor Red
    Read-Host "Press Enter to close"
    exit 1
}
Read-Host "Press Enter to close"
exit 0
