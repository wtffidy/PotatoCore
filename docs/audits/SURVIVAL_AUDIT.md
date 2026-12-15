# Survival and combat safety audit

**Review date:** 2026-12-08  
**Scope:** PotatoCraft Fabric 26.3 client automation on the current `main` branch.

This is a source-level audit. CI compilation can validate API compatibility, but it cannot prove that the target server accepts interactions or that every survival scenario succeeds in a live world.

## Critical health response

- Critical health is defined as health at or below **25%** of maximum health.
- On entering critical mode, PotatoCraft stops click automation, macros, movement toggles, gathering, crafting, inventory dumping, active Baritone feature tasks, and command-deck-owned processes.
- It deliberately keeps the emergency systems alive: threat handling, Auto Totem, emergency water extinguishing, and fall clutching.
- It dismounts the player and closes an open screen so a GUI or mount cannot hold up the Home route.
- It looks for a saved waypoint named `Home` (case-insensitive; the newest matching waypoint wins). If found, it travels there. Failed or interrupted routes are retried, and if the player is displaced from Home while still recovering, it routes back once nearby hostiles clear. It remains in critical mode until health recovers above **50%**.
- While returning Home, newly opened screens are closed and the player is dismounted again if needed.
- If no Home waypoint exists, automation is stopped and the status reports that no Home destination is available. It does not invent a destination.

## Food selection and restoration

- When health is full, auto-eating begins below the normal hunger reserve of **14**.
- When injured, the controller targets **18** hunger rather than full hunger. This retains the hunger level required for natural regeneration without consuming food to fill the last two hunger points.
- Food is selected against the current hunger deficit: it prefers the smallest single serving that reaches the target, uses saturation as a tiebreaker, and chooses the most useful partial serving when no single item can reach the target.
- A continuous eating session keeps the selected food available between servings and restores the original hotbar item only when the target is reached, the food stack runs out, or a safety condition interrupts eating.
- It avoids foods with known negative or disruptive effects, including rotten flesh, spider eyes, poisonous potatoes, pufferfish, raw chicken, chorus fruit, suspicious stew, and golden apples.
- Food may be selected from the offhand, hotbar, or main inventory. The survival controller chooses the smallest one-serving option that reaches its current target, using saturation as a tiebreaker.
- Main-inventory food swaps retain snapshots of both the displaced hotbar stack and the food moved into the hotbar. Restoration accepts the unchanged food stack or the expected one-item consumption, but rejects a different manually selected food stack.
- Food swap ownership is rebound after a reconnect only when the inventory and hotbar snapshots still match. Otherwise the current inventory layout is left untouched.
- A manual food-slot change ends the auto-eating session instead of letting the controller continue with a different item.
- Deferred restoration is retried after the GUI closes.
- Baritone gathering and Builder use their own pause process, but now follow the same food-safety policy: 18 hunger while injured, the configured reserve while healthy, unsafe foods excluded, serving selection based on the hunger deficit, and guarded inventory restoration.

## Death recovery and reconnect safety

- Survival auto-eating is stopped and its temporary food swap is restored before Death Stone recovery begins, preventing two survival systems from competing for the selected hotbar slot.
- Death Stone swaps retain the displaced hotbar snapshot and owner across disconnects. A new player object is accepted only when the main-inventory source and hotbar still match the expected Death Stone swap; otherwise recovery leaves the inventory untouched.
- Death recovery waits for stable ground and nearby hostiles to clear before collecting drops. It pauses for fire/lava, vehicles, flight, and open screens, retries stalled paths, and stops safely if the recovery dimension changes, the player moves away, or the inventory is full.
- Retained Baritone objectives resume with the appropriate profile after death: conservative navigation for travel/follow/pickup, guarded mining for excavation/tunnel/branch mining, and the builder profile for schematics. Auto crafting resumes without changing Baritone settings.

## Automatic Totem protection

- Auto Totem is enabled by default and can be disabled in the Survival tab.
- It equips a spare Totem of Undying at or below **55%** health, or at or below **75%** health while a hostile is within eight blocks or a retreat is active.
- It can equip a replacement after a totem is consumed if another is available.
- The original offhand item is tracked and restored only after health reaches **90%**, no threat is active, and **80 safe ticks** have elapsed.
- Offhand swaps convert player inventory indices to `InventoryMenu` slot IDs, including hotbar indices, before sending the swap action.
- It coordinates with combat shield handling and waits for a temporary shield swap to finish before restoring the original offhand item.
- It does not overwrite a manually changed offhand or inventory slot. If a tracked slot no longer matches its snapshot, it leaves the current inventory untouched.
- It requires a spare totem in the player's inventory. It cannot create one or retrieve one from a chest.

## Combat and threat response

- Creepers receive proximity detection before they have selected the player as their target. Proximity alone triggers detection, including through obstructing terrain, and uses the same configurable threat radius as every other mob.
- Creeper alerts, group-pressure detection, recent-attacker resolution, shield eligibility, and threat retention all use the configured radius. No separate hard-coded eight-block scan overrides the Threats setting.
- Unknown hostile/modded mobs are classified conservatively as dangerous until explicitly mapped; mobs actively targeting or recently damaging the player are recognized even when they do not implement vanilla `Enemy`.
- A nearby creeper outranks the recently damaging mob, preventing a zombie/skeleton target lock from hiding an approaching creeper.
- With **Proactive melee defense** enabled, safe melee hostiles are acquired throughout the configured threat radius even before they target or damage the player. Mining also has its earlier close-range defense trigger, so combat does not wait for the first hit.
- Ranged and explosive threats are acquired proactively as well. Skeleton-family and pillager threats can raise a shield before their first confirmed hit when a shield is available; the shield stays up while closing or waiting for weapon cooldown, and is lowered for a real counterattack only at striking distance with a fully charged hit. If a usable shield cannot be raised, unsafe ranged threats fall back to retreat. Other non-melee hostile types, including bosses and heavy threats, are included in early retreat recognition; neutral Endermen are not treated as an automatic distant retreat target.
- Melee defense selects and keeps the best weapon equipped while closing distance, not only after entering attack range. It scores material, weapon type, and durability, searches both hotbar and main inventory, temporarily swaps a better weapon when needed, and restores the displaced item only when the source slot is unchanged.
- Automatic attacks respect the full weapon cooldown even after the player has been damaged. The controller no longer bypasses the cooldown for a recent attacker, preventing weak, repeated swings.
- Two or more pressuring hostiles trigger a group retreat when emergency retreat is enabled and the selected threat is unsafe to melee. Groups of ordinary safe melee hostiles are fought proactively instead of automatically causing a retreat. Group goals are periodically refreshed and revalidated if the destination becomes unsafe or is reached; failed safe-route searches are briefly cached to avoid expensive repeated scans.
- Retreat goals are selected from checked standable positions, reject dangerous support blocks and block entities, and favor distance from the threat.
- Retreat pathing has a progress watchdog. If the player makes no meaningful progress for 60 ticks while a retreat path is active, the route is replanned.
- Dangerous ranged and boss-type threats that cannot be safely engaged in melee trigger retreat when no usable shield response is available.
- Skeleton, stray, bogged, and pillager threats can trigger shield use when a shield is available. Shield swaps are restored after the threat clears, and the controller only lowers a shield for a charged close-range counterattack.
- At critical health, any nearby hostile is treated as a reason to create distance before continuing Home.
- The emergency retreat setting is exposed in the Threats tab. Disabling it does not make creepers safe to melee; it suppresses the automatic retreat behavior and reports the disabled state.

## Fall clutch and fire response

- Fall-damage clutch protection has a dedicated on/off toggle in the Survival tab. When enabled, it can use water buckets, safe full-block items, boats/rafts, wind charges, and ender pearls when those items are available.
- Water buckets are searched in priority order: hotbar, offhand, then main inventory. A carried water bucket takes priority over safe blocks and other fallbacks whenever the player is in a dimension where water can be placed.
- Main-inventory bucket swaps wait for the water bucket to appear in the chosen hotbar slot before placing. If the swap or water interaction is rejected, the clutch stops rather than silently placing an unrelated block.
- The delayed water pickup restores the displaced hotbar stack only if its full item components and count still match. The original swap slot is tracked separately from the slot used to retrieve an empty bucket.
- Water is not attempted in the Nether. On other dimensions, the controller attempts the carried water bucket even when the landing support has a fluid state; if the server rejects that interaction, it stops instead of silently switching to an unrelated block.
- Boats/rafts, wind charges, and ender pearls are still hotbar-only clutch options.
- Block clutches reject block entities, falling blocks, non-solid/partial blocks, explosives, and hazardous landing materials.
- Open screens are dismissed before automatic bucket pickup, and selected-slot restoration avoids overwriting a manual slot change.
- Failed clutch attempts use a short retry cooldown rather than repeatedly sending rejected interactions every tick. Pending water recovery reasserts Baritone's temporary pause after reconnects and process handoffs.
- Proximity-based lava retreat only scans and takes movement control while an automation task owns movement; it no longer pulls the player away from nearby lava during manual play or mounted horse control. Actual fire/lava contact still retains emergency extinguishing and escape behavior.
- Emergency extinguishing uses a water bucket from the hotbar or main inventory and rejects unsafe support positions. Water is not a valid extinguishing method in the Nether; there is no automatic fire-resistance potion workflow yet.

## Baritone and excavation safety

- Ordinary navigation profiles disable block breaking and block placement. Waypoint travel, following, exploration, and item pickup should route around obstacles rather than tunnel through them.
- Mining profiles explicitly enable breaking, but reject stale targets, block entities, fluids, falling blocks, explosive/portal blocks, and known environmental hazards. Automatic tool selection can move the best eligible tool from the main inventory into the hotbar; threat defense separately selects swords/axes by tier and durability.
- Both the tick-based and direct left-click auto-tool entry points decline to swap tools while a fall clutch, active threat, or retreat owns survival control.
- Ore selector aliases (`#minecraft:ores`, `#ores`, `c:ores`, and bare `ores`) resolve from block tags first. When an ore tag is missing or has not synchronized, the selector falls back to conventional ore registry names so the Gather tab preview and mining target list remain populated.
- Death Stones are protected from automatic inventory dumping by their item ID suffix, so a configured dump chest does not silently move the recovery item out of the player's inventory.
- Deep mining holes tracked by PotatoCraft can be covered with a safe block from the hotbar or main inventory when the player is directly above a verified deep opening.
- Navigation and mining profiles avoid and disallow breaking lava, magma, cactus, campfires, fire, wither roses, berry bushes, powder snow, pointed dripstone, respawn anchors, TNT, and portal blocks.
- Excavation corner A and B can be set at the player position or entered as explicit X, Y, Z coordinates. The same bounded-region preview and safety validation applies to either input method.
- During bounded clearing, Builder target selection sorts reachable break candidates by distance, keeps one target locked until it is cleared, and lets Baritone approach until the block is within a preferred 3.5-block player-to-block distance before direct breaking. This avoids the old coordinate-order scan that could jump between distant blocks. The mixin also excludes the player's current feet-support column from below-level break candidates.
- Excavation and tunnel UI workflows validate loaded chunks, region dimensions/volume, block entities, fluids, falling blocks, explosives, portals, and environmental hazards before starting. Coordinate dimension arithmetic uses `long` values before subtraction and multiplication, preventing extreme signed coordinates from overflowing the 4,096-block region cap.
- Raw `cleararea`, `tunnel`, `explore`, `mine`, and `farm` commands are rejected in the command deck because they bypass PotatoCraft's task-specific limits and inventory/target safeguards. Use the guarded UI workflows instead.

## Remaining limitations

- This is client-side automation. The server remains authoritative for movement, block breaking, placement, inventory swaps, and interactions.
- Waypoint travel accepts either a saved name or X, Y, Z coordinates; coordinate targets are saved into the current world's waypoint collection so they can also be added to routes.
- Waypoint travel can optionally auto-mount a nearby tamed, saddled horse. Mounted navigation uses conservative direct steering, permits only short one-block jumps, and pauses at hazards, unsupported drops, unloaded boundaries, or taller obstacles. It snapshots and restores the prior vanilla and Baritone movement-input states without blindly clearing controls owned by another input source. It is not a full mounted A* pathfinder; dismounting falls back to ordinary Baritone travel.
- There is no automatic cross-dimension Home travel.
- There is no PvP player-combat controller; threat handling focuses on hostile mobs.
- There is no automatic fire-resistance potion use in the Nether.
- Auto Totem and clutch actions require the relevant items to already be in inventory.
- The food selector intentionally avoids rare golden apples and several risky foods; it does not use potions or special-effect foods.
- GitHub Actions run **#1058** passed Java 25 compilation, bundled Baritone mixin-target verification, installer PowerShell validation, single-file Windows installer compilation, and prerelease publication on commit `f3d075a`. This verifies source/API compatibility and packaging for the reviewed changes, but not behavior in a live world. This audit did not include live in-game or multiplayer verification.

## In-game validation checklist

1. Put a shield in the offhand and a spare totem in inventory. Trigger a low-health state and confirm the totem equips, then confirm the shield returns after recovery.
2. Repeat with an empty offhand and with a totem consumed, ensuring another totem is equipped if available.
3. Move or change the original offhand item while Auto Totem is active. Confirm the controller does not overwrite the manual change.
4. Approach a creeper before it targets the player. Confirm it is detected and retreat begins without a melee chase.
5. Enable Proactive melee defense and allow two safe melee hostiles to approach. Confirm the controller engages the nearest mob instead of retreating; then test multiple ranged/unsafe threats with Emergency retreat enabled and confirm it creates distance.
6. Test a skeleton with and without a shield. Confirm shield use when available, a charged close-range counterattack after the approach, and retreat when the shield is unavailable.
7. Trigger critical health with a saved `Home` waypoint. Confirm other automation stops, the GUI closes, the player dismounts, and Home travel begins.
8. Repeat without a `Home` waypoint. Confirm automation stops and the missing destination is reported.
9. Fall with a water bucket in the main inventory and blocks in the main inventory. Confirm the clutch can swap and restore inventory safely.
10. Test the Nether separately. Confirm no water bucket is wasted there and understand that fire-resistance potion use is not automated.
11. Open inventory during food or water restoration, move an item in the tracked slot, then close the GUI. Confirm PotatoCraft preserves the manual inventory layout.
12. Start a bounded excavation with TNT, a respawn anchor, a block entity, falling blocks, or lava inside the selected region. Confirm it refuses to start.
13. Trigger a disconnect while food, shield, totem, water, or Death Stone is temporarily swapped. Reconnect and verify that only validated swaps are restored and manual inventory changes are preserved.
14. Resume waypoint travel, exploration, follow, item pickup, excavation, tunnel, branch mining, or Builder after death. Confirm the correct task-specific Baritone profile is active and the task's safety bounds remain enforced.
15. Fall without a water bucket or alternate clutch item. Confirm no bucket interaction is attempted; repeat with a water bucket in the main inventory and verify the original hotbar slot is restored after pickup.
16. During a water clutch, make the originally selected hotbar slot unavailable for bucket pickup while another empty bucket exists. Confirm the displaced item returns to its original slot.
17. At full health, test auto-eating with 19 hunger points. Confirm it does not consume food just to fill the missing half-shank.
18. While injured, test at 19, 18, and 17 hunger points. Confirm it waits at 19 and 18, then eats only enough to reach 18.
19. Put low-nutrition and high-nutrition foods in separate inventory slots with a small hunger deficit. Confirm the selector chooses the smallest serving that reaches the configured target.
20. Put a water bucket in the offhand and fall toward a safe solid surface. Confirm the water bucket is used instead of a carried block, then confirm the bucket is recovered when possible.
21. Put the water bucket in the main inventory with a valuable item in the selected hotbar slot. Confirm the delayed swap is validated before placement and the displaced item is restored after pickup.
22. In Gather, enter `#minecraft:ores`, `#ores`, `c:ores`, and `ores` separately. Confirm the right-side preview cycles through matching ore blocks and Start mining receives the same resolved target set.
23. Start Builder or gathering with multiple foods available, including a small serving and a large serving. Confirm the smallest useful serving is selected, unsafe foods are skipped, and a manual food-slot change stops auto-eating without overwriting the manual choice.
24. Configure a dump chest and keep a Death Stone in the main inventory. Trigger inventory dumping and confirm the Death Stone remains with the player.
25. With Proactive melee defense enabled and the player healthy, approach a zombie or skeleton without allowing it to hit first. Confirm the controller acquires the target, keeps the best weapon equipped while closing, and attacks only on a fully charged cooldown; verify skeletons can shield before the first arrow and only lower the shield for a charged close-range counterattack.
26. Stand near lava without running automation. Confirm proximity retreat does not take movement control. Start a movement automation task near lava and confirm proximity retreat resumes; then test actual fire/lava contact for emergency extinguishing.
27. Toggle Fall-damage clutch protection OFF and fall toward a damaging landing. Confirm it does not take control. Toggle it ON and repeat with a safe clutch item available.
28. Enter both excavation corners manually as X, Y, Z, then preview and start a small region. Confirm it matches the equivalent two in-world corner selections.
29. Mine a bounded region with several blocks at different distances. Confirm it works on the nearest block first, holds the current target until it breaks, and approaches closer rather than repeatedly swapping among far reachable blocks.
30. Enter waypoint coordinates such as `120, 64, -35`. Confirm the coordinate target is saved and can be travelled to or added to a route.
31. Enable horse auto-mount with a nearby tamed, saddled horse. Test travel across flat terrain, a one-block rise, and a cliff edge or hazardous block. Confirm the controller stops safely at unsupported drops and taller obstacles; dismount and confirm ordinary Baritone travel resumes without losing pre-existing movement-key states.
32. Enter extreme signed X/Z coordinates for excavation corners and preview the region. Confirm the 4,096-block safety limit rejects the oversized region without attempting an enormous scan.

