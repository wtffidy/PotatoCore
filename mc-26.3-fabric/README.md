# PotatoCraft Fabric 26.3

Client-side macro and quality-of-life edition for:

- Minecraft 26.3
- Fabric Loader 0.20.1
- Fabric API 0.167.0+26.3 or newer
- Java 25
- Fabric Loom 1.19-SNAPSHOT
- Gradle 9.8.2

This is a separate Fabric project. It does not share Forge classes, metadata, or Gradle dependencies with ../mc-26.3.

## Build

Run build.bat on Windows. It locates or downloads Eclipse Temurin JDK 25, downloads Gradle 9.8.2 if needed, updates the local main branch from origin when the working tree is clean, builds the mod, and installs it into your selected Minecraft instance's mods folder.

On the first successful build, the installer asks for your mods folder and asks you to confirm it. The confirmed path is remembered in `%APPDATA%\\PotatoCraft\\fabric-install-location.txt`. On later builds, it shows the saved path and asks whether to install there or choose a new folder. The installed file uses the stable name `PotatoCraft-Fabric-26.3.jar`, replacing the previous PotatoCraft Fabric 26.3 install instead of leaving multiple versioned copies behind. The original versioned build artifact remains in `build/libs/`.

## Current client features

Mining lifecycle, safety behavior, known limitations, and the live-game validation checklist are documented in [MINING_AUDIT.md](MINING_AUDIT.md). Survival, combat retreat, Auto Totem, food selection, and clutch safety are documented in [SURVIVAL_AUDIT.md](SURVIVAL_AUDIT.md). Forestry/chopping behavior is documented in [FORESTRY_AUDIT.md](FORESTRY_AUDIT.md). Automatic chest unloading, item protection, and task-resume behavior are documented in [INVENTORY_DUMP_AUDIT.md](INVENTORY_DUMP_AUDIT.md). Crop support, scan behavior, replanting, bone meal, and growth waiting are documented in [FARMING_AUDIT.md](FARMING_AUDIT.md).

- Independent left- and right-click automation with separate intervals.
- Timed macros for attack, use, jump, movement, sprint, sneak, drop, offhand, and wait actions.
- Macro looping and emergency stop.
- Toggle sprint and sneak.
- Automatic tool selection when starting to mine a block. The selector compares mining speed across the hotbar and main inventory, prioritizes tools that are correct for drops, and keeps stone picks ahead of iron when stone is sufficient.
- Autonomous ore mining using Baritone's mining process, plus a dedicated tree-aware forestry controller.
- Crop farming through Baritone: harvests supported mature vanilla crops, collects drops, replants when valid items are available, can wait for immature crops to grow, and has a bone-meal use toggle.
- Schematic building through Baritone's builder process. Enter a schematic filename from `.minecraft/schematics/` or an absolute file path; Baritone validates whether the format can be loaded. The current player position is the build origin.
- Automatic exploration from the player's current X/Z position, using Baritone's explored-chunk cache.
- Named per-world waypoints: save the current location and path back to a saved waypoint.
- Follow nearby players or collect nearby dropped items through Baritone's follow process.
- Gathering and Baritone tasks release pathing controls when they finish or are stopped.
- Automatic inventory dumping uses up to 16 saved chest points per world and dimension. Each chest can be assigned a `MIXED`, `BLOCKS`, `ORES`, `FARMING`, `MOB_DROPS`, or exact-ID `CUSTOM` role. It protects equipment, food, named/lore items, tools, and farm utilities, and resumes eligible mining, forestry, crop farming, or schematic material gathering after the dump. Storage trips use a temporary non-destructive Baritone route profile.
- Crop farming can use planting items in the offhand and automatically refill from the main inventory when enabled.
- Mining selectors accept common tags such as `c:ores`, exact block IDs such as `minecraft:diamond_ore`, or display names such as `Diamond Ore`.
- Forestry accepts `*` for any block in `minecraft:logs`, or a specific log name / block ID. It identifies connected log clusters with nearby leaves, targets one tree at a time, counts newly collected log drops, and attempts to replant the matching sapling from either the hotbar or main inventory at the original base.
- Cycling block-item previews show the resolved targets beside each selector. A tag preview rotates through its matching blocks.
- Smooth hold-to-zoom using the C key. Zoom is applied to the rendered FOV without changing the saved Minecraft FOV setting.
- Coordinates, direction, click automation, macro, movement, tool-switching and zoom status HUD.
- Automatic fall clutching with water buckets, safe full blocks, boats/rafts, wind charges, and ender pearls. Water buckets and safe blocks can be sourced from the main inventory, water pickup is attempted after a successful landing, and emergency extinguishing also uses water buckets from the main inventory when safe.
- Automatic Totem of Undying protection: equips a spare totem at low health or during dangerous combat, preserves the previous offhand item, and restores it after health and threat conditions recover.
- Combat defense prioritizes nearby creepers, retreats from groups and dangerous unshieldable ranged/boss threats, uses shields where available, selects stronger melee weapons from the full inventory, and replans retreat paths that stop making progress.
- Critical-health safety stops active tasks at 25% health and routes to a saved waypoint named `Home`, then releases the safety lockout after health recovers above 50%.
- AutoTame retries mounting nearby untamed horses, donkeys, mules, llamas, and camels using normal entity interactions, and pauses during nearby threats or low health.
- Low durability warning for the held item.
- Copy coordinates to clipboard.
- PotatoCraft settings screen with General, Automation, Macros, Movement, HUD, Gather, Farming, Builder, Explore, Waypoints, Zoom, Threats, and Survival tabs.
- Settings screen opens from Minecraft Options or with O.
- User-configurable Minecraft controls.

## Default keybinds

| Key | Action |
| --- | --- |
| F6 | Toggle left-click automation |
| F7 | Toggle right-click automation |
| F8 | Start/stop macro |
| Pause | Emergency stop |
| V | Toggle sprint |
| B | Toggle sneak |
| Home | Toggle HUD |
| K | Copy coordinates |
| R | Toggle automatic tool selection |
| C (hold) | Zoom |
| O | Open PotatoCraft settings |
| Unbound by default | Start autonomous mining (configurable in Controls) |
| Unbound by default | Start autonomous forestry (configurable in Controls) |
| Unbound by default | Start crop farming (configurable in Controls) |
| Unbound by default | Stop autonomous gathering (configurable in Controls) |
| Unbound by default | Add the looked-at chest as an inventory dump point (configurable in Controls) |

## Client-only

The Fabric mod metadata uses the client environment and a client initializer only. There are no blocks, items, entities, recipes, world generation, or server entrypoints. Baritone is bundled as a nested Fabric mod and remains client-side. It uses normal client input APIs; it does not bypass server plugin restrictions or server-side validation. No AutoSwitch or Ok Zoomer dependency is required.

Autonomous ore mining uses Baritone's pathfinding and mining process. It can travel to discovered targets, dig through blocks when required by its pathing settings, and explore when no matching ore target is currently known. Forestry uses a dedicated Baritone pathing process with exact log-position goals, so it does not run MineProcess's global log search or wander away when no nearby trees remain. It uses a conservative connected-log plus nearby-leaves heuristic, not a server-authoritative tree classifier. Both quota controls count additional matching drops gathered during the task, not items already in inventory. Crop farming uses Baritone's dedicated farm process for supported vanilla crops and farmable plants. Replanting and inventory refills are configurable. Server plugins can still restrict or reject normal player actions. Mining quantities count the drops Baritone targets, not a guaranteed number of world blocks. Builder formats are limited to those supported by the bundled Baritone loader. Exploration, waypoint travel, following, and item pickup all use ordinary client-side pathing. Inventory dumping is a separate custom controller rather than a native Baritone process. It uses normal container quick-move actions and server-confirmed slot changes; it does not bypass chest permissions or server restrictions. Category-specific chest roles, exact-ID custom filters, and rule-based restocking from an open chest are supported. Automatic tool repair is not implemented. Mouse Tweaks is optional for manual inventory handling and is not required by the automation.

Automatic tool selection compares eligible tools in the hotbar and main inventory, then swaps a better main-inventory tool into the selected hotbar slot. It prioritizes correct-for-drops tools and the configured pickaxe tier order. It does not reproduce AutoSwitch's full rule-expression system for custom entity, interaction, enchantment, or potion selectors. The chosen tool remains selected after the block-breaking action.

## Configuration

After first launch, the in-game settings screen saves to config/potatocraft-fabric-client.properties. The file can still be edited manually if desired.

Macro entries are comma-separated ACTION:MILLISECONDS values. For example:

    macroSequence=FORWARD:1200,ATTACK:100,WAIT:500,USE:150

Movement, jump, sprint, and sneak actions are held for their duration. Attack, use, drop, and offhand are taps followed by the specified delay. Delays and macro lengths are clamped to safe bounds.

## CurseForge app import

Every GitHub prerelease also includes `PotatoCraft-Fabric-26.3-CurseForge-VERSION.zip`. In the CurseForge app, open Minecraft, choose **Import** / **Import Profile .zip**, and select this ZIP without extracting it. CurseForge creates a separate PotatoCraft profile.

The ZIP uses CurseForge's standard `manifest.json` + `overrides/` layout. It includes the exact PotatoCraft JAR, compatible Fabric API, pinned Sodium and Iris versions, and the four shader archives under `overrides/`. The profile is self-contained, so CurseForge does not need to resolve those mods from its project catalogue. It does not include a Java runtime; the Minecraft 26.3 profile requires Java 25. Check the profile's Java settings if the launcher does not select a compatible runtime automatically.

This is a private/custom profile import package, not a published CurseForge project listing. The standalone Windows installer remains available for Prism, MultiMC, and vanilla launcher installs.

## GitHub Release installer

For Windows users, download both `Install-PotatoCraft-Fabric-26.3.bat` and `Install-PotatoCraft-Fabric-26.3.ps1` from the same GitHub prerelease and run the BAT file. It checks for Java 25, finds Minecraft 26.3 instances in common CurseForge, Prism, MultiMC, and vanilla locations, verifies Fabric Loader, installs a compatible Fabric API build, PotatoCraft, the pinned Sodium + Iris pair, and four curated shader packs from Modrinth. Downloads are hash-verified and unrelated mods are preserved.

For the official Minecraft Launcher, it can install Fabric Loader 0.20.1 if missing. For CurseForge and Prism, create a Fabric 26.3 instance in the launcher first if Fabric is missing. The installer intentionally does not rewrite launcher-managed modpack metadata. It configures Prism's Java override to use the private Java 25 runtime it installs.

The mod JAR is also available directly in every prerelease for manual installation. Required versions: Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.167.0+26.3+, and Java 25+. Baritone is bundled. JEI is optional. The installer also installs Sodium 0.9.2 + Iris 1.11.7 for Fabric 26.3, plus Complementary Reimagined, Complementary Unbound, BSL, and MakeUp Ultra Fast shader packs. Shader archives are downloaded from Modrinth and placed in the instance's shaderpacks folder. The installer is currently Windows-only.

## Release process

Successful pushes to `main` build and publish a GitHub prerelease containing the versioned JAR, Windows installer, CurseForge import ZIP, client-pack manifest, and SHA-256 checksums. Pull requests are build-checked without publishing. No GitHub Actions build artifacts are uploaded.
