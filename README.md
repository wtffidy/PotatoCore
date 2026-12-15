# PotatoCraft

PotatoCraft is a client-side Minecraft automation and quality-of-life mod.

## Active project

**PotatoCraft Fabric 26.3** is the only supported Minecraft mod project in this repository.

- Minecraft 26.3
- Fabric Loader 0.20.1+
- Fabric API 0.169.0+26.3+
- Java 25
- Fabric Loom 1.19-SNAPSHOT
- Optional JEI integration, compiled against JEI 31.25.0.136
- Baritone bundled as a nested Fabric mod

The current tested third-party mod profile is recorded in [docs/TESTED_MODLIST.md](docs/TESTED_MODLIST.md). It is a compatibility reference, not a list of mods the PotatoCraft installer will manage.

## Build

The repository root is the Gradle project. There is no separate Fabric project directory.

On Windows, run:

```bat
build.bat
```

This locates or installs Java 25 and Gradle 9.8.2, updates the local `main` checkout, builds the mod from the root, and offers automatic installation into a Minecraft mods folder.

To build manually with Gradle 9.8.2 and Java 25:

```powershell
gradle clean build --build-cache --parallel --no-daemon
```

The mod JAR is written to `build/libs/`.

## Repository layout

| Path | Purpose |
| --- | --- |
| `src/main/` | Shared resources and Fabric metadata |
| `src/client/` | Fabric client implementation |
| `build.gradle`, `settings.gradle`, `gradle.properties` | The single Gradle project |
| `build.bat` | Root build and install entrypoint |
| `installer/` | Windows installer and local installation scripts |
| `scripts/` | Java setup and CurseForge pack tooling |
| `packaging/` | Minimal CurseForge pack manifest |
| `docs/` | Architecture, installation, tested modlist and feature audits |
| `computercraft/` | Separate ComputerCraft automation programs |

There are no Forge projects or Forge build workflows in this repository.

## Features and validation

See [the feature audits](docs/audits/README.md), including survival, mining, forestry, farming, inventory dumping and safety behavior.

The mod includes autonomous mining, forestry and farming; Baritone-based navigation and building; inventory management; tool selection; survival and combat protection; auto-clutching; macros; zoom; the PotatoCraft settings interface; and Spud Ledger sales tracking with a live, configurable HUD preview.

## Installation

The supported release download is **PotatoCraft-Setup-<version>.exe** from the latest GitHub prerelease.

The installer installs PotatoCraft and a compatible Fabric API only. It leaves your other mods, such as Sodium, JEI, Mouse Tweaks and the rest of the profile, untouched.

See [the installation guide](docs/INSTALLATION.md) for launcher setup, Java 25, troubleshooting and manual installation.

## CurseForge pack import

After building the mod, create a minimal CurseForge import ZIP with:

```powershell
python scripts/build-curseforge-pack.py --manifest packaging/pack-manifest.json --jar build/libs/PotatoCraft-Fabric-26.3-<version>.jar --output build/PotatoCraft-Fabric-26.3-CurseForge.zip
```

The script bundles PotatoCraft and downloads the required Fabric API, verifying its SHA-512 hash.

## Releases

Pushes to `main` run the Fabric build, validate the bundled Baritone mixin targets and installer, compile the Windows setup wizard, and publish the installer as a GitHub prerelease. Pull requests are build-checked without publishing.
