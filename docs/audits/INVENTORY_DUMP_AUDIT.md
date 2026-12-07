# Inventory Dump Audit

## Scope

PotatoCraft can register up to 16 chest dump points per world and dimension. Points are saved in the client configuration and remain separate between single-player worlds and multiplayer server addresses.

Automatic dumping is enabled by default. It starts when the main inventory has at or below the configured number of empty slots (default: 3), provided there is at least one eligible item and the player is not currently using another GUI.

## Workflow

1. The active gathering controller detects inventory pressure before its own full-inventory stop condition.
2. The dump controller takes temporary Baritone control at higher priority and retains the interrupted task state. It applies a temporary navigation-only Baritone profile with breaking and placing disabled, then restores the exact active mining/farming profile when the dump ends.
3. It selects the nearest registered chest, paths to it, and opens it through the normal client interaction API.
4. It quick-moves eligible main-inventory stacks into the chest. Minecraft's normal quick-move behavior merges matching stacks before using empty slots.
5. Each transfer is checked against the source slot after the server menu sync, including item identity and components as well as count. If the source slot changes to a different stack while the transfer is pending, the controller does not continue moving the replacement item. Unchanged stacks are treated as rejected/full slots; items are never thrown onto the ground.
6. If eligible items remain, it tries the next registered chest. Unreachable, invalid, and full chests are skipped.
7. It closes the container and resumes the interrupted task.

## Preserved items

- Entire hotbar and equipment slots are excluded from transfer.
- Damageable and enchanted items, enchanted books, consumable food, custom-named or lore-tagged items, seeds, saplings, fungi, Nether Wart, cocoa beans, bone meal, buckets, totems, potions, ominous/experience bottles, maps, compasses, clocks, name tags, saddles, leads, horse armor, music discs, disc fragments, smithing templates, pottery sherds, banner patterns, Nether Stars, and Hearts of the Sea are protected.
- Only the player's main inventory slots are considered for deposit.

## Resume behavior

- **Mining:** accumulated matching-drop progress is retained across deposits. The next MineProcess target is rebased to the post-deposit inventory count plus the remaining quota.
- **Forestry:** the custom tree process retains its current tree and target while the dump process has control. It resumes pathing after the dump controller relinquishes control.
- **Crop farming:** the original farm center is retained. Baritone's FarmProcess deactivates when it loses control, so PotatoCraft explicitly restarts it with the original center and configured range.
- **Schematic material gathering:** the current task's collected quantity is accumulated across deposits, then the remaining amount is rebased before the MineProcess restarts.

## Configuration

Open PotatoCraft Settings -> Gathering:

- **Add looked-at chest as dump point:** register the chest under the crosshair.
- **Remove looked-at chest:** unregister the targeted point.
- **Auto dump:** enable or disable automatic unloading.
- **Free slots:** choose the empty-slot threshold from 1 to 12.

The add-dump-point key mapping is also available in Minecraft Controls and is unbound by default.

## Deliberate limitations

- Only vanilla chest blocks (including trapped chests) are supported. Barrels, shulker boxes, ender chests, and modded storage are not included.
- Dumping is local to the current dimension. It does not teleport between dimensions.
- Registered points can be long-distance targets, but pathfinding still depends on the server allowing travel and loading the route.
- Each chest can be assigned a `MIXED`, `BLOCKS`, `ORES`, `FARMING`, `MOB_DROPS`, or `CUSTOM` role. Custom chests use an exact item-ID allowlist. The allowlist selects destinations only and cannot override the global protected-item blacklist; protected supplies, equipment, Death Stones, buckets, and other reserved items remain excluded even when explicitly listed. Automatic dumping only sends an eligible item to a matching role/filter; vanilla quick-move still handles merging and slot placement.
- Items in the hotbar are deliberately retained. The controller does not attempt to move equipment or protected supplies.
- Builder placement itself is not interrupted for dumping; the supported builder workflow is its schematic **material-gathering** phase.
- Active dumping and chest restocking pause during threat handling, retreat, or critical-health recovery. If combat closes the chest, the dump releases control and the owning gathering task waits until the threat clears before resuming.

## Validation status

The implementation is source-audited. The latest Java 25 / Minecraft 26.3 Fabric CI build, Baritone mixin-target validation, installer syntax validation, and Windows installer compilation passed. A successful build does not prove that a server accepts chest interactions or that every server-specific container plugin behaves identically. In-game validation is still required for pathing, menu synchronization, transfer permissions, and resumption on multiplayer servers.
