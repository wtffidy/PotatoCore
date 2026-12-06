# PotatoCore

PotatoCore is the home repository for the PotatoCraft Minecraft client projects and related ComputerCraft automation programs.

## Active project

**[PotatoCraft Fabric 26.3](mc-26.3-fabric/README.md)** is the actively developed client mod.

- Minecraft 26.3
- Fabric Loader 0.20.1+
- Fabric API 0.167.0+26.3+
- Java 25
- Windows installer and build instructions in the project README
- Feature reviews and validation notes in [Fabric audit documentation](mc-26.3-fabric/docs/audits/README.md)

To build and install locally on Windows, run `mc-26.3-fabric/build.bat`.

## Repository layout

| Path | Purpose | Status |
| --- | --- | --- |
| `mc-26.3-fabric/` | PotatoCraft Fabric 26.3 | **Active** |
| `mc-26.3/` | PotatoCraft Forge 26.3 edition | Separate edition |
| `src/`, root Gradle files | Legacy Forge 1.20.1 / Project Infinity 0.1 | Maintained separately |
| `computercraft/` | ComputerCraft programs and deployment guides | Shared utilities |
| `.github/workflows/` | Independent build and release workflows | Shared CI |

Each Minecraft edition keeps its own source sets, dependencies, build configuration, and generated output. Do not mix Fabric and Forge dependencies or copy build output between editions.

## Documentation

- [PotatoCraft Fabric 26.3](mc-26.3-fabric/README.md)
- [Fabric installation guide](mc-26.3-fabric/docs/INSTALLATION.md)
- [Fabric feature audits and test checklists](mc-26.3-fabric/docs/audits/README.md)
- [PotatoCraft Forge 26.3](mc-26.3/README.md)
- [ComputerCraft programs](computercraft/)

## Legacy Forge 1.20.1

The repository root retains the original Project Infinity 0.1 Forge project for Minecraft 1.20.1 / Forge 47.4.28 / Java 17. Its source code and Gradle configuration remain at the repository root for compatibility with existing build and install scripts.

Build it with `build-and-install.bat`. This legacy project is independent of the Minecraft 26.3 editions.

## Releases

PotatoCraft Fabric releases are published as GitHub prereleases by [the Fabric build workflow](.github/workflows/build-26.3-fabric.yml). The workflow currently publishes the standalone Windows setup installer. Pull requests are build-checked and do not publish releases.

[View PotatoCore releases](https://github.com/wtffidy/PotatoCore/releases)
