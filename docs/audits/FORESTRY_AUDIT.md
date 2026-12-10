# Forestry / Tree Harvesting Audit

## Implementation

Forestry now uses a dedicated tree-aware controller instead of Baritone's generic `MineProcess`.

The controller:
1. Resolves the configured selector and filters it to the Minecraft logs block tag.
2. Incrementally scans a 16-block local radius for loaded matching log blocks, capped at 4,096 block-state checks per client tick.
3. Groups face-, edge-, and corner-adjacent logs into connected clusters so diagonal branches remain part of their tree.
4. Requires nearby leaf-tagged blocks before treating a cluster as a natural tree. This is a conservative heuristic intended to avoid ordinary wooden builds.
5. Rejects clusters larger than 256 logs.
6. Selects one tree, sorts its exact log positions from low to high, and registers a dedicated Baritone pathing process whose goal is the current log position.
7. Uses the shared `BlockInteractionGuard` to check actual block reach and raycast visibility. It samples exposed face points at several heights instead of aiming only at the log center, so an upper trunk log cannot hide every aim point on the lower target. Reachable logs are chopped immediately and the redundant route is cancelled.
8. Uses a forestry-only low block-placement penalty and allows Baritone to pull an eligible throwaway block from the main inventory, favoring tracked scaffolding/pillaring over long detours when a safe placement route is available.
9. Advances only after the current target position is no longer a matching log. A target that cannot be reached after the pathing grace period is skipped.
10. After a tree is harvested, searches all 36 player inventory slots for a matching sapling or fungus. If it is in the main inventory, it temporarily swaps it into the selected hotbar slot, attempts to replant it at the original base, and swaps the displaced hotbar item back when the slot still matches.
11. Waits for the client world to confirm the sapling placement before reporting it as replanted.
12. Searches for another nearby tree until the additional-drop quota is met or no eligible nearby tree remains.

The custom process is registered with Baritone's pathing control manager and uses exact `GoalGetToBlock` targets. Forestry chopping, sapling replanting, scaffold placement/recovery, dump-chest opening, and cobble-stockpile opening share the same reach/line-of-sight validation. Directly reachable logs bypass route calculation. When routing is needed, forestry lowers Baritone's block-placement penalty to 1 tick and enables inventory moves so accepted throwaway blocks can be used for scaffolding; the original placement penalty and inventory setting are restored when the task stops. It does not invoke MineProcess and does not enable the global explore-for-blocks fallback.

## Quota and inventory behavior

The configured forestry quota is additional matching log drops. The controller snapshots the count of eligible log items in the player's inventory at startup and stops after the requested additional amount has been collected. The default is zero (unlimited), so the configured forest-search radius is the default stopping boundary.

The inventory guard accepts empty slots and partially filled stacks of eligible log items. It stops when there is no remaining capacity for eligible drops.

## Tree identification and limits

This is a client-side heuristic, not a server-side tree classifier.

- Log connectivity includes all 26 neighboring positions, allowing diagonal branches.
- A candidate cluster must have nearby blocks in the Minecraft leaves tag.
- The local scan window is 16 blocks horizontally, 24 blocks below the player, and 64 blocks above. This is only the local discovery window; it does not limit long-distance forest exploration.
- The controller only examines already loaded chunks. Empty-area rescans are throttled to once every 40 ticks, and completed-tree history is capped at 512 bases. Crop-drop fallback scans are throttled to once every five ticks and are limited to the configured farm radius.
- Clusters above 1,024 logs are rejected.
- Tree grouping includes all 26 neighboring positions so diagonal branches stay connected. Dense player-built structures that contain connected logs and leaf blocks can still resemble a natural tree.
- Loaded-chunk scanning is incremental and limited to 4,096 block-state checks per client tick to avoid a large synchronous world scan.
- Tree growth styles with detached roots, unusual modded log tags, or leaves farther than the detection window may not be recognized.
- Only the matching vanilla sapling/fungus inferred from the lowest log's registry path is considered.
- Replanting can use a matching sapling/fungus from the hotbar or main inventory. If the source inventory slot changes before restoration, the controller avoids overwriting the changed slot.
- Forestry pauses direct replant and cleanup interactions while a GUI is open or while threat handling/critical-health recovery is active.
- The public forestry tick wraps the full task update in a runtime-exception boundary. An unexpected failure deactivates the custom Baritone process, cancels its path, restores guarded settings, and records a visible failure status instead of crashing the client tick.
- The block-placement mixin observes the Player parameter used by MultiPlayerGameMode.useItemOn, avoiding a LocalPlayer descriptor mismatch during scaffold placement and sapling replanting.
- Inventory dumping temporarily pauses forestry and uses non-destructive Baritone routing; the active tree target is retained for resumption.
- The server remains authoritative. Region protections, claim rules, spawn protection, and server-side anti-cheat can reject block breaking or placement.

## Safety and cleanup

- Forestry uses the guarded movement/mining safety profile. During long-distance discovery it disables block breaking and scaffold placement; controlled climbing/scaffolding is enabled only after a tree is selected.
- When the local tree scan is empty, it travels through unexplored chunks to discover additional forests. The default forest search radius is 8,192 blocks (about 5.1 miles), configurable from 1,024 to 65,536 blocks.
- It checks for lava, fire, riding, and inventory exhaustion while running.
- Forestry enables Baritone's controlled parkour ascent and temporary block placement so elevated logs remain reachable. Every placement made through the forestry-owned Baritone interaction is tracked, then verified and recovered after harvesting; ordinary navigation and mining profiles keep block placement disabled.
- Stop deactivates the custom process, cancels Baritone pathing, and restores the user's previous guarded Baritone settings.
- The controller retains one-tree-at-a-time targeting and does not issue a broad log-mining filter.

## Live-game validation checklist

A successful compile validates API compatibility only. The following still require actual Minecraft testing, especially on the user's multiplayer server:

1. Start beside a single oak tree with oak saplings in the hotbar. Confirm it selects only that tree, breaks all connected logs, and replants at the original base.
2. Repeat with an existing stack of oak logs. Confirm the quota counts only new drops.
3. Test birch, spruce, jungle, acacia, dark oak, cherry, pale oak, and mangrove trees.
4. Test a mixed forest and confirm the selector restricts eligible log types.
5. Stand near a wooden house with leaves nearby. Confirm the natural-leaf heuristic does not select it.
6. Start where there are no nearby trees. Confirm it enters chunk exploration, finds a distant forest, and stops only when the configured radius or log quota is reached.
7. Stop while exploring or travelling to a log. Confirm exploration and pathing end and do not restart.
8. Fill the inventory and confirm it stops without leaving a live process.
9. Test with matching saplings in the main inventory but not the hotbar. Confirm the sapling is temporarily swapped, planted, and the displaced hotbar item is restored.
10. Test on the target multiplayer server to verify that server protections and interaction acknowledgements behave as expected.
11. Test a tall tree with an eligible throwaway block (dirt, cobblestone, netherrack, or stone) only in the main inventory. Confirm reachable logs are chopped without route calculation, then forestry pillars when needed and later recovers its placed blocks.
12. Repeat without any eligible throwaway blocks. Confirm forestry does not attempt unsafe placement and can still use a reachable natural route.

## Known follow-up work

- Consider per-tree distance/height limits for unusually large connected structures.
- Add runtime telemetry for tree discovery, current target, pathing, harvested logs, and replant confirmation.
- Validate Forestry's axe selection against vanilla and modded axes, including tool swaps from the main inventory.
- Validate the custom Baritone process under path calculation failures, pauses, combat interruption, world changes, reconnects, and multi-mile ExploreProcess travel.
