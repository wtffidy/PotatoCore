# Native Navigation Migration (Minecraft 26.3)

## Goal

Replace the bundled Baritone runtime and every PotatoCraft integration that depends on Baritone APIs with a PotatoCraft-owned navigation and task execution system for Fabric 26.3.

Talos is the reference implementation for the independent simulated-physics pathfinder. PotatoCraft will not depend on the Talos mod at runtime. The implementation must be adapted to Minecraft 26.3 and Mojang mappings, and must not include Talos's optional Baritone adapter.

## Current dependency inventory

The current Fabric build downloads and checksum-validates `baritone-unoptimized-fabric-1.20.0.jar`, compiles client sources against it, embeds it in `META-INF/jars`, declares it in `fabric.mod.json`, and loads `potatocraft.baritone.mixins.json`.

Direct Baritone API consumers currently include:

- `AutonomousGatheringController`: mining and farming process APIs.
- `BaritoneFeatureController`: navigation, builder, exploration, follow, and process lifecycle.
- `BaritoneCommandController`: command dispatch and process state.
- `BaritoneSettingsGuard`: global navigation settings.
- `BaritoneScreenPauseController`: process arbitration while screens are open.
- `ThreatHandlingController`: combat path goals and process arbitration.
- `TreeHarvestController`: forestry navigation and input overrides.
- `InventoryDumpController`: storage navigation.
- `DeathRecoveryController`: death-item pickup navigation.
- `StatusHud`: current route and goal display.
- `AutomationBlockTracker`: input state.
- `ClaimProtectionTracker`: mining process state.
- `MineProcessMixin`, `FarmProcessMixin`, and `MineProcessInvoker`: internal Baritone process hooks.
- `PotatoCraftSettingsScreen`: waypoint and Baritone API integration.

This list must be re-audited with repository-wide searches before the dependency is removed.

## Target architecture

1. **World snapshot and movement model**
   - Capture immutable, bounded world snapshots on the client thread.
   - Simulate player movement, collision, gravity, jumping, swimming, climbing, and equipment/status-effect modifiers.
   - Keep all live Minecraft world/entity access on the client thread.
2. **Path planner**
   - Port/adapt Talos's simulated-physics planner and coarse corridor planner.
   - Run expensive searches against immutable snapshots on bounded background workers.
   - Support cancellation, deadlines, node budgets, partial routes, and replanning.
3. **Route follower**
   - Translate route segments into normal client movement inputs.
   - Verify actual progress against predicted movement.
   - Replan on obstruction, world changes, target changes, or stalls.
4. **Hazard and survival layer**
   - Treat lava, fire, dangerous drops, suffocation, and unsafe fluids as explicit route costs or hard exclusions.
   - Keep a safety margin around hazards, not merely a one-block collision check.
   - Let emergency survival actions interrupt navigation without destroying the parent task.
5. **Task coordinator**
   - Give mining, farming, forestry, combat, waypoints, exploration, storage, building, and death recovery goals to the same navigation interface.
   - Define task priorities, interrupt/resume semantics, and ownership of movement inputs centrally.
6. **HUD and diagnostics**
   - Report task, action, destination, route state, blockers, and combat/hazard interruptions in plain language.
   - Expose planner failures and replan reasons for debugging.

## Migration sequence

- [ ] Add a Mojang-mapped 26.3 native navigation module and focused planner tests.
- [ ] Port/adapt Talos's simulation, snapshot, coarse search, A* and route-following code; preserve the MIT notice and attribution for reused substantial portions.
- [ ] Implement PotatoCraft's navigation facade and replace one low-risk consumer first.
- [ ] Migrate forestry, storage, death recovery, waypoints/exploration, combat, mining, and farming onto the facade.
- [ ] Replace Baritone-only builder/excavation and command functionality or explicitly redesign/remove those features before dependency removal.
- [ ] Remove Baritone mixins, settings guards, process hooks, jar download/checksum, embedded jar, manifest entry, and Baritone-specific notices only after no references remain.
- [ ] Add CI checks that fail if Baritone classes, imports, mixin targets, or bundled jars remain.
- [ ] Build and publish a prerelease only after the Baritone-free artifact passes CI.

## Safety and acceptance criteria

- No route may intentionally enter lava or fire; hazard clearance must account for the player's full collision box and stopping distance.
- A route must be cancellable immediately when combat or survival takes priority.
- A task interruption must not silently discard the parent task.
- The follower must detect lack of real movement, not merely the existence of a route calculation.
- Tests must cover flat ground, slabs/stairs, one-block obstacles, jumps, gaps, water, ladders/vines, lava boundaries, unloaded chunks, and route cancellation.
- No feature is considered gameplay-verified from compilation alone.

## Reference and licensing

Reference project: https://github.com/sheepishlyroyal/talos

Talos's main built-in pathing engine is independent of its separate optional Baritone adapter. PotatoCraft will port/adapt the built-in engine only. Talos is MIT-licensed; retain the copyright and license notice for any substantial reused code and document the adapted files.
