# Forestry / Chopping Audit

## Scope

This audit follows the Fabric 26.3 forestry path from the settings screen and keybind through target resolution, Baritone startup, pathing, block breaking, inventory quota handling, and stop/cleanup.

The current implementation is a **log-targeted Baritone mining task**, not a dedicated tree-aware harvesting process.

## Current flow

1. The settings screen or forestry keybind calls `AutonomousGatheringController.startForestry`.
2. Empty, `*`, and `any` selectors resolve to `#minecraft:logs`.
3. The selector resolves registry blocks and the forestry path filters them through `BlockTags.LOGS`.
4. The controller creates a `BlockOptionalMetaLookup` and starts Baritone's `MineProcess`.
5. Baritone searches for matching log blocks, paths to them, switches to an appropriate tool, breaks them, and collects matching drops.
6. The controller watches the process, reports progress, checks inventory capacity, and cancels the actual mine process plus pathing when stopped.

## Confirmed fixes in this pass

### Quotas now mean newly collected drops

Baritone's `MineProcess.mine(quantity, lookup)` treats quantity as the **total matching item count already in the player's inventory**, not the number of new items to collect.

The forestry controller previously passed the configured quantity directly. If the player already had that many logs, Baritone could immediately consider the task complete without chopping anything.

The controller now counts matching items before starting and passes:

`starting inventory count + requested additional quantity`

The UI now labels the setting as additional log drops. A value of zero remains unlimited.

The same additional-drop behavior is applied to ordinary autonomous mining so both gathering controls use consistent quota semantics.

### Forestry no longer wanders away looking for logs

The shared mining profile enabled Baritone's `exploreForBlocks` behavior. When no matching logs were currently known, MineProcess could switch to its fallback runaway goal and move away from the starting point while waiting for more targets.

Forestry now uses a dedicated profile that retains the mining safety settings but disables `exploreForBlocks`. It harvests matching logs in the nearby search area and stops when Baritone has no more reachable targets, instead of roaming off in search of another forest.

Ore mining keeps its existing exploration behavior.

### Startup and cleanup state

Quota baselines are cleared on normal stop, completion, exceptions, and rejected startup. The existing stop path explicitly cancels MineProcess and FarmProcess control before cancelling Baritone pathing, preventing a still-active mine filter from silently requesting another path after the UI says stop.

## Target behavior and limitations

- `*`, `any`, or `#minecraft:logs` targets blocks in the Minecraft logs tag.
- A specific registry ID such as `minecraft:oak_log` narrows the task to that block.
- Selector exclusions are supported, for example `#minecraft:logs,!minecraft:oak_log`.
- Forestry filters all resolved targets through the logs block tag, so arbitrary non-log blocks are rejected.
- Baritone chooses matching log positions by its own search and pathing rules. This is not a connected-tree algorithm.
- The current process does **not** guarantee one tree at a time, detect a tree's root, or replant a sapling.
- A broad logs selector can include logs used in player-built structures. Use a specific selector or exclusions near builds.
- Server protection plugins and region rules can reject otherwise valid block-breaking actions. Client-side code cannot override those rules.

## Safety behavior

Forestry inherits the guarded mining profile:

- Lava and magma avoidance remains enabled.
- Spawners, trial spawners, and vaults are avoided and protected from breaking.
- The no-water fall limit is capped conservatively.
- The player's previous Baritone settings are captured and restored when the task ends.
- The precision setting controls whether sprinting is permitted during pathing.
- Inventory capacity is checked against the actual matching log lookup, so a partial stack of a target log remains usable space.

## Live-game validation checklist

The source and build can validate wiring and compilation, but only an in-game run can prove server interaction and pathing behavior.

1. Start forestry beside a single oak tree with no oak logs in inventory. Confirm it chops and reports additional drops.
2. Repeat while already carrying a full stack of oak logs. Confirm it gathers the configured additional quantity rather than immediately completing.
3. Use a specific selector such as `minecraft:birch_log`. Confirm other tree species are ignored.
4. Use `#minecraft:logs` in a mixed forest. Confirm multiple log types are eligible.
5. Start in an area with no nearby logs. Confirm forestry stops rather than walking away indefinitely.
6. Stop while Baritone is travelling to a log. Confirm movement and breaking stop immediately.
7. Fill the inventory, then start forestry. Confirm it stops cleanly when no matching stack can accept more drops.
8. Test near a protected server region and near a trial chamber. Confirm server restrictions are respected and protected structures are not broken.

## Next forestry milestone

A true lumberjack mode should be implemented as a separate tree-aware workflow: identify connected log clusters, select one tree, harvest that cluster, collect its drops, then optionally replant the matching sapling at the original base when the location is still valid and a sapling is available. That behavior is not claimed by this release.
