# Install PotatoCraft Fabric 26.3

The recommended installation is the standalone Windows setup wizard. You do not need to download a JAR, BAT file, PowerShell script, Fabric API, Sodium, Iris, or shader ZIP separately.

## 1. Download the installer

1. Open the [PotatoCore GitHub Releases](https://github.com/wtffidy/PotatoCore/releases) page.
2. Open the newest release named **PotatoCraft Fabric 26.3 vX.Y.Z**.
3. Download **PotatoCraft-Setup-X.Y.Z.exe**.
4. Close Minecraft and your launcher before installing, especially if PotatoCraft is already present.

Use the newest release rather than an older installer saved on your PC.

## 2. Prepare the Minecraft instance

Choose the instructions for the launcher you use:

### CurseForge

1. Open CurseForge and create or select a Minecraft **26.3** profile.
2. Make sure that profile uses **Fabric Loader 0.20.1 or newer**. If it does not, change or create the profile with the Fabric loader before running the installer.
3. Close the game and CurseForge.
4. Run the PotatoCraft setup file. Select the detected CurseForge profile, or choose **Browse for another instance** if it is not listed.

The installer does not rewrite CurseForge-managed modpack or loader metadata.

### Prism Launcher / MultiMC

1. Create or select an instance for Minecraft **26.3**.
2. Add **Fabric Loader 0.20.1 or newer** to that instance.
3. Close the game and launcher.
4. Run the setup file and select the detected instance. Use **Browse for another instance** if necessary.

The installer configures the selected Prism/MultiMC instance to use the Java 25 runtime it installs if the instance configuration file is available.

### Official Minecraft Launcher

1. Run the setup file.
2. On the instance selection page, choose **Browse for another instance**.
3. Select your `.minecraft` folder. The usual Windows location is `%APPDATA%\\.minecraft`.
4. If Fabric Loader 0.20.1 or newer is not already installed for Minecraft 26.3, the installer installs Fabric Loader 0.20.1 and creates the Fabric launch profile.

### Another/custom instance location

1. Run the setup file.
2. Choose **Browse for another instance**.
3. Select the launcher instance folder, or its game directory (the folder containing or intended to contain `mods`).
4. Confirm that the selected folder belongs to Minecraft 26.3 when prompted.

For CurseForge, select the profile folder containing `minecraftinstance.json`. For Prism/MultiMC, select the instance folder containing `mmc-pack.json`. You can also select the game directory directly.

## 3. Run the setup wizard

1. Select the correct instance in the wizard.
2. Confirm the displayed instance folder.
3. Complete the installation.
4. Wait for the installer to finish downloading dependencies and shader packs.

The installer checks for Java 25. If it cannot find a compatible runtime, it downloads a private Temurin Java 25 runtime under your local PotatoCraft application data. It does not replace your system-wide Java installation.

For CurseForge and the official launcher, make sure the launcher is configured to run Minecraft 26.3 with Java 25. Prism/MultiMC is configured automatically when its instance settings file is available. If your launcher has a Java executable override, the private runtime is under:

`%LOCALAPPDATA%\\PotatoCraft\\java\\<runtime-folder>\\bin\\javaw.exe`

## 4. Launch and enable shaders

1. Open the same Minecraft 26.3 instance you installed into.
2. Launch its Fabric profile.
3. Confirm PotatoCraft appears in the loaded mods.
4. To use a shader, open **Options → Video Settings → Shader Packs** (the exact menu can vary by Sodium/Iris version) and select one of the installed packs.

The installer adds:
- PotatoCraft and its bundled Baritone
- A compatible Fabric API version
- Sodium **0.9.2**
- Iris **1.11.7**
- Complementary Reimagined
- Complementary Unbound
- BSL Shaders
- MakeUp Ultra Fast

JEI is optional and is not installed by this setup wizard.

## What the installer changes

- Installs into only the instance you select.
- Preserves unrelated mods already in that instance.
- Replaces older PotatoCraft Fabric 26.3 JARs with the selected release.
- Replaces the installer-managed Sodium and Iris JARs with the pinned compatible versions.
- Adds or updates the listed shader packs in that instance's `shaderpacks` folder.
- Downloads dependencies from their upstream sources and verifies SHA-512 hashes when supplied. The PotatoCraft installer itself is distributed as a GitHub release asset with a SHA-256 checksum.

It does not install the CurseForge or Prism launcher, create a CurseForge/Prism profile for you, or modify CurseForge/Prism-managed Fabric loader metadata. Create those launcher profiles with Fabric first.

## Troubleshooting

### My instance is not listed

Choose **Browse for another instance** and select its folder manually. The wizard only auto-detects common default CurseForge, Prism, and MultiMC locations.

### The installer says Fabric Loader is missing

For CurseForge or Prism/MultiMC, install or update Fabric Loader **0.20.1 or newer** for Minecraft 26.3 in that launcher, then rerun setup. The installer deliberately avoids changing launcher-managed profile metadata.

For the official Minecraft Launcher, select the `.minecraft` directory. The installer can install Fabric Loader 0.20.1 there if it is missing.

### The game says Java is outdated or incompatible

Minecraft 26.3 requires Java 25 for this pack. Set the launcher's Java executable to the Java 25 runtime installed under `%LOCALAPPDATA%\\PotatoCraft\\java`. Prism/MultiMC is configured automatically when possible; other launchers may require selecting the executable in their Java settings.

### The game does not show PotatoCraft

Check that you launched the exact instance selected in the setup wizard, that it is running Minecraft 26.3 with Fabric Loader, and that the instance's `mods` folder contains the PotatoCraft JAR. Do not install the Fabric JAR into a Forge profile.

### The setup reports a download or hash error

Rerun the latest installer after checking your internet connection. Downloads are verified before installation; a failed verification stops the install rather than placing the unverified file in the mods folder.

## Manual installation

The standalone installer is the supported and recommended route because it installs the compatible graphics mods and shader packs as well as PotatoCraft. If you intentionally want a minimal manual setup, use a Minecraft 26.3 Fabric instance with Java 25, Fabric Loader 0.20.1+, and Fabric API 0.167.0+26.3+. Obtain the PotatoCraft JAR from the matching release/build output and place it in that instance's `mods` folder. Baritone is bundled. Sodium, Iris, and shaders are optional for the core mod.
