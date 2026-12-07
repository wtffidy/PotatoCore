# Miscellaneous Safety Fixes

## Historical notes (0.1.17)

### Builder safety
- The actual Builder start path now validates that Baritone recognizes the schematic format and rejects invalid dimensions or volumes above 1,000,000 blocks, matching the preview limit. The check runs even when a user starts building without opening the preview first.
- The size check occurs after Baritone parses the schematic, so it prevents oversized builds but is not a hard memory limit on parsing unusually large or malformed source files.

### Current threat handling (2026-12-05)
- Creepers are scanned within six blocks even before they target the player, provided they are visible or actively targeting the player. A nearby creeper outranks the recently damaging mob.
- Two or more pressuring hostiles trigger a group retreat when emergency retreat is enabled.
- Dangerous ranged and boss-type mobs that cannot be safely engaged in melee trigger retreat when no usable shield is available. Shieldable ranged mobs can use a shield when one is present.
- Combat target locking and path-progress watchdogs reduce target switching and repeated path attempts. Retreat paths are also replanned after 60 ticks without meaningful movement.
- At critical health, nearby hostiles trigger a retreat before the saved Home route continues.
- The emergency group/creeper retreat setting is exposed in the Threats tab. Turning it off suppresses those retreat behaviors; it does not make creepers safe to melee.
- Runtime validation is still required on a live world/server. In particular, confirm group retreat, shield swaps, creeper detection, and Baritone process resumption.

### Death recovery
- Death Stone consumption alone is no longer treated as proof that teleportation succeeded. Recovery proceeds only after the player is confirmed within four blocks of the recorded death position in the recorded dimension.
- Death-drop pickup is no longer suppressed when the Death Stone itself was first collected at spawn.
- Death-drop pickup is restricted to an eight-block radius around the recorded death position and stops if the player changes dimension or moves away from the recovery location.
- Death Stone pickup at spawn is centered on the player's respawn position and remains limited to its configured ten-block search radius.
- Minecraft item entities do not provide a reliable general ownership guarantee to this controller. The reduced death-drop radius limits collateral pickup but does not prove that every nearby item belongs to the player.

### In-game validation checklist
- Stand near a creeper, ghast, skeleton, blaze, witch, or other excluded mob without being targeted. Confirm no combat path is issued.
- Allow a zombie or spider to target the player. Confirm automatic defense engages only when a sword or axe is available.
- Trigger low-health retreat and confirm the original Baritone task remains resumable.
- Test Death Stone use where the server teleports successfully and where it does not. Confirm item consumption without a verified return does not start death-drop pickup.
- Test a Death Stone dropped at spawn, return to the death point, and confirm nearby death drops are still collected.
- Confirm pickup stops on dimension change or if the player leaves the death-location radius.

Compilation and in-game behavior must be verified separately. The code-level changes do not establish runtime success.


## Current full survival review

See [SURVIVAL_AUDIT.md](SURVIVAL_AUDIT.md) for the 2026-12-05 review of critical-health return, auto-eating, Auto Totem, clutching, combat retreat, Baritone safety profiles, and the live-game test checklist.

## Current cross-feature audit fixes (2026-12-07)

- Creeper detection and retention now use the dedicated eight-block alert radius even when the configurable general threat radius is set lower. Previously, the initial scan could detect a creeper outside the general radius, then immediately clear that threat on the next refresh.
- Custom inventory-dump allowlists now select destinations only. They cannot bypass the protected-item blacklist, so explicitly listing a Death Stone, bucket, totem, enchanted item, or other protected supply cannot send it to storage.
- Chest transfer confirmation now checks the original source stack's item identity and components as well as its count. If the slot changes while a transfer is pending, the replacement stack is not automatically moved.
- AutoTame now waits until gathering, Baritone features/commands, inventory dumping, death recovery, clutch protection, click automation, and macros are idle. It no longer mounts a nearby horse or donkey while another automation owns movement, input, or inventory.
- Click automation pauses and clears queued inputs during both survival and gathering auto-eat. Macros stop cleanly, AutoTame defers, and AutoToolSwitcher declines both tick-based and direct callback swaps while either auto-eat controller owns the item-use/inventory state. Movement toggles also yield sprint/sneak control to the physical keys until eating finishes. AutoTotem also releases both auto-eat sessions before swapping a spare totem into the offhand. Threat and hazard response, plus emergency clutch lockout, also release both eating sessions before taking input or inventory control.
- Automated left/right click queues are cleared while a screen is open or the game is paused, and the next click interval is reset. This prevents queued automation input from firing unexpectedly when returning to the world.
- Combat movement overrides now track the revision of the guarded Baritone profile they were layered over. If a task profile changes or is restored during combat, the old combat snapshot is discarded or rebased rather than restoring stale mining permissions afterward.
- Crop farming now stops when the inventory has no empty slot or partial stack that can accept any item allowed by the farm pickup filter. The automatic dump check runs first, so configured storage still gets the chance to unload the inventory.
- Gathering selector previews are cached until their selector text changes, avoiding repeated full block-registry scans on every GUI render.

These are source-level fixes. CI must pass, and the corresponding combat, custom-dump, screen-transition, and selector-preview behavior still needs live-game verification.
