# Crop Farming Audit

## Bundled implementation

PotatoCraft Fabric 26.3 bundles Baritone 1.20.0, the release built for Minecraft 26.3. The farm controller uses Baritone's built-in `FarmProcess`, with PotatoCraft managing settings, safety, inventory dumping, and process resumption.

## Supported plants

The bundled FarmProcess explicitly recognizes:

| Plant | Harvest condition | Replant / regrowth behavior |
|---|---|---|
| Wheat | CropBlock maximum age | Replants from wheat seeds when available |
| Carrots | CropBlock maximum age | Replants from carrots when available |
| Potatoes | CropBlock maximum age | Replants from potatoes when available |
| Beetroot | CropBlock maximum age | Replants from beetroot seeds when available |
| Melon | Fruit block present | Leaves the stem; collects melon and melon slices |
| Pumpkin | Fruit block present | Leaves the stem; collects pumpkin |
| Nether wart | Age 3 | Replants only when the Nether Wart option is enabled |
| Cocoa | Age 2 | Harvests cocoa pods; replanting on jungle logs is separately controlled and defaults off |
| Sugar cane | Upper segment when normal replanting is enabled | Leaves the base segment to regrow |
| Bamboo | Upper segment when normal replanting is enabled | Leaves the base segment to regrow |
| Cactus | Upper segment when normal replanting is enabled | Leaves the base segment to regrow |

The harvest and pickup lists are hard-coded in the bundled FarmProcess. This is not a general-purpose crop framework: sweet berry bushes, glow berries, torchflower, pitcher plants, and arbitrary modded crops are not included in that list.

## What the settings actually do

- **Farm search radius:** Baritone filters candidate positions by squared distance from the position where farming started. It is a radius, not a square plot. The configured center is retained when the task is resumed after a chest dump.
- **Replant harvested crops:** Enables planting on open farmland. With this disabled, sugar cane, bamboo, and cactus can be harvested from their base segments rather than being left to regrow. Cocoa placement is controlled separately.
- **Replant Nether Wart:** Adds open soul sand as a planting target. It only works when normal crop replanting is enabled.
- **Auto-refill planting items:** Maps to Baritone's `allowInventory` setting. This lets Baritone move a valid planting item from the main inventory into the hotbar. It does not fetch supplies from a chest.
- **Wait and rescan for crops to grow:** Backports the newer Baritone farm-wait behavior into the bundled 1.20.0 process. If a scan finds immature supported crops but no actionable goals, the farm process pauses instead of declaring the farm finished. If there are no immature supported crops in range, it still ends normally.
- **Use bone meal automatically:** Baritone otherwise uses bone meal whenever a valid bonemealable target and bone meal are available. This option can disable that behavior without moving or discarding the bone meal.
- **Plant cocoa on exposed jungle logs:** Off by default. Baritone considers any exposed jungle log a potential cocoa planting surface when normal replanting is enabled; this toggle prevents it from placing cocoa on unrelated jungle logs unless explicitly enabled.

## Scan and performance behavior

The farm process scans loaded chunks around the player for supported crop blocks, farmland, and planting surfaces. It then filters candidate positions to the configured farm radius around the original center. It does not explore unknown chunks to find a farm.

The upstream scanner uses `farmMaxScanSize` (default 256) as its scan threshold and a 10-chunk search radius. That setting is not the same thing as the PotatoCraft farm radius. PotatoCraft leaves the user's `farmMaxScanSize` unchanged.

Baritone's farm process uses `mineGoalUpdateInterval` for its rescan cadence. The default is 5 ticks, which can schedule scans four times per second. PotatoCraft now temporarily uses 40 ticks (2 seconds) during crop farming and restores the user's original value afterward. This reduces repeated scanning while keeping crop discovery responsive.

## Drops and bone meal

The process collects nearby dropped entities for its hard-coded crop/drop list, including seeds, wheat, beetroot, potatoes, carrots, melon, pumpkin, Nether Wart, cocoa beans, sugar cane, bamboo, and cactus. It can also use bone meal on valid bonemealable blocks when enabled. Cocoa pods can still be harvested with cocoa planting disabled.

The controller now stops crop farming when the non-equipment inventory has neither an empty slot nor a partial stack that can accept an item allowed by the farm pickup filter. This prevents FarmProcess from continuing to harvest while there is no capacity to collect its configured drops; automatic chest dumping gets its opportunity first.

It does not preserve the original crop type at each farmland position. For example, it may replant any available valid farmland crop item rather than remembering that a specific position previously held carrots instead of potatoes.

## Inventory and interruption handling

The inventory dump controller monitors active crop farming. It protects seeds, saplings, food, bone meal, buckets, tools, equipment, and the hotbar. When it takes Baritone control, PotatoCraft saves the original farm center and restarts FarmProcess with the same center and configured range after the chest operation.

The FarmProcess deactivates when it loses control, so the explicit restart is required. The task is not considered finished merely because it was temporarily interrupted for a dump.

## Remaining limitations

- Crop support is limited to the bundled Baritone's hard-coded vanilla list.
- There is no per-crop include/exclude selector yet.
- There is no category-based storage destination or chest-based seed restocking.
- Farming relies on loaded chunks and ordinary server-approved block interactions. Protection plugins can reject harvesting or planting.
- Baritone's current process may still stop on a path calculation failure; the growth-wait behavior only keeps it alive when an immature supported crop is actually present in range.
- In-game validation is still required for planting, bone meal behavior, multiplayer permissions, inventory dumping, and task resumption.


## Empty-area waiting

- With **Wait and rescan when no crop work is available** enabled, an empty farm scan is a normal idle state. The mixin intercepts Baritone's no-goals `onLostControl` branch (the second call inside `FarmProcess.onTick`) and returns `REQUEST_PAUSE` without deactivating the FarmProcess.
- Baritone continues its scheduled farm-world scan, so newly planted or newly grown crops inside the configured radius can become targets without restarting farming.
- Genuine path-calculation failures remain separate and can still enter the failed-path recovery flow.
- The status reports that it is scanning nearby crops and waiting for work/growth rather than claiming it has stopped.
