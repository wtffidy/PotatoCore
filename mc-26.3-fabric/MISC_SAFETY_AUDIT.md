# Miscellaneous Safety Fixes

## Version 0.1.17

### Builder safety
- The actual Builder start path now validates that Baritone recognizes the schematic format and rejects invalid dimensions or volumes above 1,000,000 blocks, matching the preview limit. The check runs even when a user starts building without opening the preview first.
- The size check occurs after Baritone parses the schematic, so it prevents oversized builds but is not a hard memory limit on parsing unusually large or malformed source files.

### Threat handling
- Threat detection now selects only living mobs whose current target is the player. The persistent last-attacker reference is deliberately excluded because it has no reliable short-lived freshness guarantee and could keep a previously attacked mob classified as a threat long after combat ended.
- Nearby monsters that are not currently targeting the player do not trigger combat behavior. This intentionally favors avoiding false-positive combat over reacting to a mob that was hit by the player but has not targeted them.
- Automatic melee engagement is blocked for explosive, ranged, flying, and high-risk mob types, including creepers, ghasts, blazes, skeleton variants, witches, breezes, shulkers, guardians, wardens, bosses, pillagers, evokers, and ravagers.
- Threat avoidance remains active for nearby mobs. Emergency retreat remains available when health is at or below the configured threshold.
- Runtime validation is still required on a live world/server. In particular, confirm hostile targeting behavior and ensure Baritone's interrupted process resumes correctly.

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
