# PotatoCraft Fabric mining reliability audit

## Scope

This audit follows the standalone Gathering mining path and the Builder material-gathering path through the bundled Baritone v1.20.0 API. It distinguishes source-level findings from behavior that still requires a live Minecraft test.

## Mining lifecycle

1. The Gathering screen resolves the selector into registered Minecraft blocks or block tags.
2. PotatoCraft creates a `BlockOptionalMetaLookup` from those blocks.
3. The guarded Baritone profile enables block breaking, applies conservative movement/liquid rules, limits the no-water fall height, and protects spawners and vaults.
4. `IMineProcess.mine(quantity, lookup)` starts Baritone's MineProcess.
5. Baritone scans cached and loaded chunk data, chooses reachable targets, paths to them, breaks blocks, collects matching loot, and rescans.
6. The process ends when its matching-item quota is met or Baritone can no longer continue. PotatoCraft translates the configured amount into an additional-drop quota by adding the player's starting matching-item count. Ore mining keeps `exploreForBlocks` enabled, so it can explore while looking for more targets.
7. PotatoCraft restores the settings it temporarily changed when the task finishes or stops.

## Confirmed defects fixed

### Stop only cancelled pathing

The old standalone stop routine called `cancelEverything()` but did not cancel the MineProcess itself. Baritone's MineProcess remains active while its filter is non-null; cancelling its current path does not clear that filter. The process could therefore request another path after PotatoCraft reported it stopped.

The stop and cleanup paths now explicitly call `getMineProcess().cancel()` and `getFarmProcess().onLostControl()` before cancelling path execution. This is applied to normal stop, process replacement, emergency cleanup, guarded-command aborts, and feature cleanup.

MineProcess target filtering now runs against the current loaded client world rather than launching a detached asynchronous scan from the mixin. This avoids stale background results overwriting a replacement task and lets the filter reject invalidated, protected, or unsafe positions before Baritone selects them. The trade-off is that a large rescan can add client-thread work; keep mining ranges conservative and validate tick-time performance on the target server.

### Mining progress used a nonexistent Baritone field

The old telemetry mixin shadowed `blocksMined`, but the bundled Baritone v1.20.0 MineProcess does not declare that field. A later rollback removed the interface implementation while the controllers still expected it, making the reader return unavailable.

The invalid telemetry classes and calls have been removed. PotatoCraft now uses the same `BlockOptionalMetaLookup.has(ItemStack)` matching logic Baritone uses for its quota. The displayed count is matching loot items in the player's non-equipment inventory, not an invented block-break counter.

The live status also reports whether Baritone currently has a path or is searching/waiting for a target.

### Standalone mining quotas counted existing inventory as progress

Baritone interprets the mine quantity as a total matching-item count. The standalone mining controller now snapshots the starting inventory count and passes the starting count plus the configured additional amount. The Gathering screen labels this as additional matching drops, so carrying ore before starting no longer causes the task to finish immediately.

### Builder material-gathering quota was too low

The schematic planner supplies the number of missing items, but Baritone's quota is an inventory total. Passing only the missing amount could make Baritone stop immediately when the player already had that many items.

Builder material gathering now computes the current matching-loot count and asks Baritone for the current count plus the missing amount. It verifies the resulting inventory count when each task ends and reports an early stop instead of silently advancing.

### Mining route bias and dropped-item pickup

- Mining disables Baritone's previous-path favoring coefficient while the guarded mining profile is active. This prevents an old route from being artificially preferred during replanning; ordinary navigation settings are restored after the task.
- Mining disables `cancelOnGoalInvalidation` while active. Baritone documents that cancelling as soon as a broken ore ceases to be a goal can skip the dropped item; the mining profile now continues into the mined block's position.
- The post-break drop loiter window is raised to at least 1,000 ms so the drop can spawn and be collected before the next target is selected. The user's prior value is restored afterward.

### Block interaction reach checks

The MineProcess watchdog uses Baritone's current selected-block raycast and independently checks the nearest point on that block's outline against the active reach distance before allowing the forced attack input to remain held. A missing, unloaded, or out-of-reach target releases the attack input.

Bounded Builder clearing and Excavation use Baritone's `RotationUtils.reachable` when selecting a break target. Crop Farming retains Baritone's native FarmProcess target rotations, with a PotatoCraft watchdog that releases stale left/right interaction input when there is no selected block inside reach. PotatoCraft's custom direct interactions use the shared `BlockInteractionGuard` to find an exposed target face inside block reach before sending the interaction.

### Trial-spawner and vault protection had been reverted

A prior safety change protecting spawners, trial spawners, and vaults, plus the three-block no-water fall limit, had been removed during a later baseline rollback. The mining profile now restores those protections and restores the user's previous settings when the task ends.

## Selector behavior

- `#minecraft:ores` resolves the vanilla ore block tag.
- `c:ores` resolves the common tag when present and falls back to `minecraft:ores` when it is empty.
- Exact registry IDs and display names are supported.
- Comma-separated selectors and `!` exclusions are supported.
- Forestry further filters resolved blocks to the vanilla log tag.
- The Gather tab caches the mining and forestry preview results while the selector text is unchanged. Registry/tag resolution therefore runs when the selector changes rather than on every GUI render frame; the actual task still resolves its selector at startup.

A tag can still resolve differently on a server if the server's synced tags or modded block registry differ from the local client.

## Safeguards currently applied

- Ordinary navigation profiles disable block breaking and block placement, so waypoint travel, following, exploration, and pickup route around obstacles instead of digging through them.
- Mining profiles explicitly enable block breaking, disable block placement, and permit controlled downward mining with the no-water fall height capped at three blocks.
- Parkour and risky diagonal/overshoot descents are disabled by the guarded profiles.
- Lava, magma, cactus, campfires, fire, wither roses, berry bushes, powder snow, pointed dripstone, respawn anchors, TNT, and portal blocks are avoided and disallowed as break targets.
- MineProcess targets are filtered for stale/air positions, block entities, fluids, falling blocks, unbreakable blocks, dangerous blocks, and blocks that no longer match the active selector.
- Water-bucket falls and fluid placement are disabled for the mining profile.
- Spawners, trial spawners, and vaults are protected through block-entity filtering and the Baritone avoid/disallow lists.
- Excavation A/B corners can be set at the player's current position or entered as explicit X, Y, Z coordinates. Both input methods share the same preview and bounded-region safety validation.
- Bounded Builder clearing replaces Baritone's coordinate-order first-reachable block choice with nearest-candidate ordering. It locks the current break target until the block is removed and allows the player to path closer before direct breaking, using a preferred maximum of 3.5 blocks from player position to block center.
- Excavation and tunnel UI workflows validate loaded chunks, region size, block entities, fluids, falling blocks, explosives, portals, and environmental hazards before starting. Manual excavation now permits up to 262,144 cells in the selected bounding box (increased from the overly restrictive 4,096-cell cap); this is a scan-work budget that includes air, not a limit on the number of solid blocks in the selection.
- Raw `cleararea`, `tunnel`, `explore`, `mine`, and `farm` commands are rejected in the command deck so they cannot bypass the guarded PotatoCraft workflows.
- Mining stops when no inventory space remains for matching drops.
- Mining stops on lava contact.
- Mining-hole repair tracks only openings created during an owned mining action, verifies a four-block-deep shaft below the opening, and uses only known safe full-block covers. Covers may be sourced from the main inventory; the displaced hotbar stack is checked before restoration.
- Inventory dumping temporarily applies a non-destructive navigation profile so Baritone cannot mine through walls on the way to a chest. The exact mining/farming settings active before the trip are restored afterward.
- Baritone's active mine/farm processes are explicitly cancelled on stop.

## Validation still required in game

CI can compile the mod and validate the installer syntax, but cannot prove that a server accepts mining actions or that a specific world provides reachable targets. A live smoke test should cover:

1. Singleplayer: mine a nearby exposed coal or iron ore target to a small matching-drop quota.
2. Multiplayer: repeat on the target server and confirm the server accepts ordinary block-breaking actions.
3. Stop: start mining, stop it while pathing, and verify the player remains still and the process does not restart.
4. Inventory: fill the inventory and verify mining stops before repeatedly pathing into dropped items.
5. Safety: approach a trial spawner/vault and verify the route avoids it; verify a one-block detour around lava is accepted without reversing toward the old path; verify fall guards.
6. Drops: mine one diamond ore without Silk Touch and confirm Baritone walks into the drop and collects it before selecting the next ore.
7. Search: start with no matching ore visible and confirm the status shows searching/waiting rather than falsely claiming a completed quota.
8. Builder: gather a material when some of that material is already in inventory and confirm the target is current count plus the missing amount.
9. Bounded excavation: enter A/B coordinates manually, then repeat with the in-world corner buttons. Confirm both preview the same region.
10. Bounded excavation: clear a small region containing blocks at different distances. Confirm the nearest block is selected first, the current block remains selected until it breaks, and the player approaches closer before swinging at more distant targets.

No source-only audit can replace those runtime tests. Server-side protection plugins, custom loot tables, and nonstandard block behavior can change what the client can successfully mine or collect.


## Tunnel and branch excavation workflows (0.1.20 development)

- Tunnel excavation uses Baritone's BuilderProcess `clearArea` with a bounded cuboid oriented to the player's horizontal facing direction.
- Tunnel dimensions are validated before starting; the total excavation volume is capped at 4,096 blocks and world build-height boundaries are checked.
- Branch excavation first clears a perpendicular access crosscut, then runs a fixed sequence of parallel, one-block-wide lanes. Each segment is a separate BuilderProcess clear-area task, and PotatoCraft advances only after the previous segment becomes inactive.
- Branch dimensions are bounded to 2-4 blocks high, 8-48 blocks long, 2-5 lanes, and 3-8 blocks of lateral spacing. The combined lane and crosscut volume is capped at 4,096 blocks.
- Tunnel and branch mining require at least two empty inventory slots before starting and stop if fewer than two remain. It does not yet automatically dump branch-mining drops into configured chests.
- Both workflows stop on lava contact, restore temporary Baritone settings, and are cancelled by the global stop routine.
- The GUI currently exposes a fixed three-lane profile: 2 blocks high, 32 blocks long, 4 blocks apart.

These BuilderProcess-based excavation workflows are source-implemented but require in-game validation. In particular, verify BuilderProcess clear-area behavior on multiplayer servers, how the process routes between parallel lanes, and whether server claim protections pause or reject excavation as expected. Claim-aware per-position skipping is not yet implemented.


## Claim-aware ore target skipping (0.1.22 development)

- When a recognized server claim-denial message arrives during an active Baritone MineProcess, PotatoCraft records the block under the player's current crosshair when one is available.
- The MineProcess mixin filters recorded denied positions and unsafe targets from Baritone's known ore target list on the client thread. Target-list checks are throttled to once every 10 ticks, with an immediate check when a new claim denial is recorded, and are also applied after each rescan. When a target is removed, the cached goal command is invalidated so Baritone recalculates its next target.
- The denial counter remains session-scoped, and the denied-position set is cleared on server disconnect.
- If a denial arrives but no target position can be identified, PotatoCraft retains the conservative behavior and stops mining rather than risk repeating an unknown protected action.
- Mining status reports the number of unique protected positions skipped during the session.

This is a client-side best-effort integration. Validate on the target GriefPrevention server that the denial message arrives while the denied block is still under the crosshair and that Baritone selects a different ore afterward. It cannot detect claims whose plugin denies actions silently or uses an unrecognized message.


## Selector input hardening (0.1.23)

- Block and tag selector parsing now normalizes identifier casing and treats malformed identifiers, empty namespace paths (for example `#Minecraft:`), and parser runtime exceptions as unmatched selectors rather than allowing an exception to escape into the client tick or screen action.
- A malformed selector resolves to no targets; mining reports that no blocks match the selector and does not start Baritone.
