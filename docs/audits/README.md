# PotatoCraft Fabric audit documentation

These documents record focused code reviews, known limitations, and live-game validation checklists for PotatoCraft Fabric 26.3.

| Audit | Scope |
| --- | --- |
| [Mining](MINING_AUDIT.md) | Mining lifecycle, pathing, block handling, and mining validation |
| [Survival](SURVIVAL_AUDIT.md) | Critical-health recovery, combat retreat, totems, food, and clutching |
| [Forestry](FORESTRY_AUDIT.md) | Tree detection, chopping, collection, and sapling replanting |
| [Farming](FARMING_AUDIT.md) | Crop scanning, harvesting, collection, replanting, and growth waiting |
| [Inventory dumping](INVENTORY_DUMP_AUDIT.md) | Chest routing, item protection, unloading, and task resumption |
| [Miscellaneous safety](MISC_SAFETY_AUDIT.md) | Cross-feature safety checks and supporting review notes |

These are engineering notes, not a substitute for testing in the target Minecraft version and on the intended server. Compilation success does not establish correct live-game behavior.
