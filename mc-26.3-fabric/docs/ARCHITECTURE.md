# PotatoCraft Fabric 26.3 architecture

This document describes the source layout for the active Fabric edition. It is a map of ownership and dependencies, not a promise that every feature is fully isolated.

## Source sets

- `src/main`: shared mod metadata and resources.
- `src/client`: client initializer, client runtime, UI, client integrations, and mixins.

The Fabric edition is intentionally independent from the Forge projects in `mc-26.3/` and the legacy Forge project at the repository root.

## Client packages

| Package | Responsibility |
| --- | --- |
| `com.tato.potatocraft.fabric` | Fabric client entry point and initialization |
| `client` | Shared runtime orchestration, configuration, key mappings, cross-system controllers, and Baritone coordination |
| `client/automation` | Macro playback, click automation, and automatic animal taming |
| `client/gathering` | Automatic tool selection, crop pickup filtering, resource selectors, tree harvesting, and automation block tracking |
| `client/inventory` | Inventory dump workflow and dropped-item pickup filtering |
| `client/survival` | Threat handling, survival safeguards, totem/clutch automation, and death recovery |
| `client/baritone` | Baritone command orchestration, screen-pause integration, and settings safeguards |
| `client/ui` | Status HUD and zoom presentation |
| `client/gui` | Main PotatoCraft settings screen |
| `client/integration/jei` | JEI plugin lifecycle, schematic material planning, and plan-driven auto-crafting |
| `mixin/client` | Client-side Minecraft and Baritone hooks |

## Dependency boundaries

- Feature packages expose public controller methods to the runtime, GUI, and mixins. Keep cross-package calls explicit with imports.
- `AutonomousGatheringController` remains in the shared `client` package for now because it coordinates Baritone, survival safeguards, death recovery, inventory dumping, and forestry/farming state.
- Combat and survival feature controllers live under `client/survival`. They explicitly import shared runtime/configuration controllers from `client`; broader coordination remains in the shared package until those dependencies can be separated safely.
- Baritone integration helpers belong under `client/baritone`; broad cross-feature coordination in `BaritoneFeatureController` remains in the shared client package until its dependencies are separated.
- JEI-dependent code belongs under `client/integration/jei`; optional JEI availability must continue to degrade safely.
- Mixins should remain thin adapters. Feature logic belongs in controllers, not in mixin injection methods unless the hook itself requires it.

## Refactoring rules

1. Move related classes as a group when they share package-private state or lifecycle ownership.
2. Update every caller and mixin import in the same commit as a package move.
3. Preserve behavior during structural commits. Do not combine folder moves with automation changes.
4. Run the Fabric build, Baritone mixin verification, PowerShell validation, and installer compilation before treating a refactor as complete.
5. Keep the Forge 26.3 and legacy Forge projects independent from Fabric source packages.
