package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.gathering.GatheringInventoryCleanup;
import com.tato.potatocraft.fabric.client.gathering.TreeHarvestController;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.ServerHomeCommandController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Temporarily takes Baritone control to unload non-essential main-inventory items.
 * The interrupted Baritone process remains active and resumes after the chest is closed.
 */
public final class InventoryDumpController {
    private static final int MAX_DUMP_POINTS = 16;
    private static final int INTERACTION_DISTANCE_SQUARED = 16;
    private static final int MENU_SYNC_TICKS = 4;
    private static final int PATH_STALL_LIMIT_TICKS = 200;
    private static final int HOME_COMMAND_WAIT_TICKS = 60;
    private static final double HOME_COMMAND_TELEPORT_DISTANCE_SQUARED = 16.0D;
    private static final DumpProcess PROCESS = new DumpProcess();

    private static IBaritone registeredBaritone;
    private static boolean running;
    private static BlockPos target;
    private static String targetRole = "MIXED";
    private static int targetIndex;
    private static int waitTicks;
    private static int sourceCountBeforeMove;
    private static ItemStack sourceStackBeforeMove = ItemStack.EMPTY;
    private static int menuSlot;
    private static int chestSlotCount;
    private static int movedStacks;
    private static int pathStallTicks;
    private static net.minecraft.world.phys.Vec3 lastPathPosition;
    private static double lastTargetDistanceSquared = Double.MAX_VALUE;
    private static Vec3 commandStartPosition;
    private static String commandStartDimension = "";
    private static int commandWaitTicks;
    private static List<BlockPos> dumpTargets = List.of();
    private static String status = "No dump point configured";
    private static String returnCommandAfterDump = "";
    private static String returnFinishMessage = "";
    private static DumpState state = DumpState.IDLE;
    private static int restockWaitTicks;
    private static int restockScanCooldownTicks;
    private static int restockPendingSlot = -1;
    private static int restockPendingCount;
    private static int restockMenuId = -1;
    private static final Set<Integer> RESTOCK_SKIPPED_SLOTS = new HashSet<>();
    private static String cachedRestockRules;
    private static Map<String, Integer> cachedRestockTargets = Map.of();
    private static String cachedCustomFilter;
    private static Set<String> cachedCustomFilterItems = Set.of();
    private static String cachedWorldPointsKey;
    private static String cachedWorldPointsConfig;
    private static List<String> cachedWorldPoints = List.of();
    private static BlockPos selectedDumpPoint;
    private static String selectedDumpWorldKey;

    private InventoryDumpController() {
    }

    private enum DumpState {
        IDLE,
        COMMAND_WAIT,
        PATHING,
        OPENING,
        TRANSFERRING,
        CLOSING,
        RETURN_COMMAND_WAIT
    }

    /** Adds the chest currently under the crosshair as a saved dump point. */
    public static boolean addLookedAtChest(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || !(minecraft.hitResult instanceof BlockHitResult hit)) {
            status = "Look directly at a chest first.";
            return false;
        }

        BlockPos position = hit.getBlockPos().immutable();
        if (!(minecraft.level.getBlockState(position).getBlock() instanceof ChestBlock)) {
            status = "The targeted block is not a chest.";
            return false;
        }

        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        boolean alreadyRegistered = points.stream()
            .map(InventoryDumpController::decode)
            .anyMatch(existing -> existing != null && existing.equals(position));
        if (alreadyRegistered) {
            status = "That chest or its double-chest partner is already registered.";
            return false;
        }
        if (points.size() >= MAX_DUMP_POINTS) {
            status = "Dump point limit reached (" + MAX_DUMP_POINTS + ").";
            return false;
        }

        points.add(encodePoint(position, "MIXED", "", defaultDumpPointName(position), true));
        selectedDumpPoint = position.immutable();
        selectedDumpWorldKey = worldKey(minecraft);
        saveWorldPoints(minecraft, points);
        status = "Added and highlighted dump chest at " + format(position) + ".";
        return true;
    }

    /** Cycles the selected chest between mixed and category-specific storage roles. */
    public static boolean cycleLookedAtChestRole(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || !(minecraft.hitResult instanceof BlockHitResult hit)) {
            status = "Look directly at a registered chest first.";
            return false;
        }
        BlockPos position = hit.getBlockPos().immutable();
        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        int index = -1;
        for (int pointIndex = 0; pointIndex < points.size(); pointIndex++) {
            BlockPos saved = decode(points.get(pointIndex));
            if (saved != null && saved.equals(position)) {
                index = pointIndex;
                break;
            }
        }
        if (index < 0) {
            status = "Register this chest before assigning a storage category.";
            return false;
        }
        String[] roles = {"MIXED", "BLOCKS", "ORES", "FARMING", "MOB_DROPS", "CUSTOM"};
        String current = roleOf(points.get(index));
        int roleIndex = java.util.Arrays.asList(roles).indexOf(current);
        String next = roles[(roleIndex + 1) % roles.length];
        points.set(index, encodePoint(
            position,
            next,
            customFilterOf(points.get(index)),
            nameOf(points.get(index)),
            isHighlighted(points.get(index))
        ));
        saveWorldPoints(minecraft, points);
        status = "Storage chest category set to " + formatRole(next) + ".";
        return true;
    }

    /** Returns whether a chest is assigned to a saved storage or restock role. */
    public static boolean isRegisteredDumpPoint(Minecraft minecraft, BlockPos position) {
        if (minecraft == null || minecraft.level == null || position == null) return false;

        for (String encoded : getWorldPoints(minecraft)) {
            BlockPos registered = decode(encoded);
            if (registered == null) continue;
            if (registered.equals(position)) return true;

            // A marked double chest is represented by two adjacent block positions.
            // Keep the unmarked partner out of the dungeon-loot scanner as well.
            if (registered.distManhattan(position) == 1
                && minecraft.level.hasChunkAt(registered)
                && minecraft.level.hasChunkAt(position)
                && minecraft.level.getBlockState(registered).getBlock() instanceof ChestBlock
                && minecraft.level.getBlockState(position).getBlock() instanceof ChestBlock) {
                return true;
            }
        }
        return false;
    }

    /** Returns each saved dump chest with its editable label, category, and highlight state. */
    public static List<DumpPoint> getDumpPoints(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null) return List.of();
        List<DumpPoint> result = new ArrayList<>();
        for (String encoded : getWorldPoints(minecraft)) {
            BlockPos position = decode(encoded);
            if (position == null) continue;
            result.add(new DumpPoint(position.immutable(), nameOf(encoded), formatRole(roleOf(encoded)), isHighlighted(encoded)));
        }
        return List.copyOf(result);
    }

    /** Returns the currently selected saved chest, if it still belongs to this world. */
    public static BlockPos getSelectedDumpPoint(Minecraft minecraft) {
        if (selectedDumpPoint == null || minecraft == null || minecraft.level == null
            || !worldKey(minecraft).equals(selectedDumpWorldKey)) return null;
        return getWorldPoints(minecraft).stream()
            .map(InventoryDumpController::decode)
            .filter(position -> selectedDumpPoint.equals(position))
            .findFirst()
            .orElse(null);
    }

    /** Selects a saved chest from the settings list for renaming. */
    public static boolean selectDumpPoint(Minecraft minecraft, BlockPos position) {
        if (minecraft == null || minecraft.level == null || position == null) return false;
        boolean exists = getWorldPoints(minecraft).stream()
            .map(InventoryDumpController::decode)
            .anyMatch(saved -> position.equals(saved));
        if (!exists) return false;
        selectedDumpPoint = position.immutable();
        selectedDumpWorldKey = worldKey(minecraft);
        return true;
    }

    public static String getSelectedDumpPointName(Minecraft minecraft) {
        if (selectedDumpPoint == null || minecraft == null || minecraft.level == null
            || !worldKey(minecraft).equals(selectedDumpWorldKey)) return "";
        return getWorldPoints(minecraft).stream()
            .filter(value -> selectedDumpPoint.equals(decode(value)))
            .findFirst()
            .map(InventoryDumpController::nameOf)
            .orElse("");
    }

    /** Saves the selected chest's display name without changing its category or item filter. */
    public static boolean renameSelectedDumpPoint(Minecraft minecraft, String rawName) {
        if (minecraft == null || minecraft.level == null || selectedDumpPoint == null
            || !worldKey(minecraft).equals(selectedDumpWorldKey)) {
            status = "Select a saved dump chest before renaming it.";
            return false;
        }
        String name = sanitizeDumpPointName(rawName);
        if (name.isBlank()) {
            status = "Enter a name for the selected dump chest.";
            return false;
        }

        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        for (int index = 0; index < points.size(); index++) {
            String encoded = points.get(index);
            if (!selectedDumpPoint.equals(decode(encoded))) continue;
            points.set(index, encodePoint(
                selectedDumpPoint,
                roleOf(encoded),
                customFilterOf(encoded),
                name,
                isHighlighted(encoded)
            ));
            saveWorldPoints(minecraft, points);
            status = "Renamed dump chest to " + name + ".";
            return true;
        }

        selectedDumpPoint = null;
        selectedDumpWorldKey = null;
        status = "The selected dump chest is no longer registered.";
        return false;
    }

    /** Changes the world marker state for one saved chest. */
    public static boolean setDumpPointHighlighted(Minecraft minecraft, BlockPos position, boolean highlighted) {
        if (minecraft == null || minecraft.level == null || position == null) return false;
        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        for (int index = 0; index < points.size(); index++) {
            String encoded = points.get(index);
            if (!position.equals(decode(encoded))) continue;
            points.set(index, encodePoint(
                position,
                roleOf(encoded),
                customFilterOf(encoded),
                nameOf(encoded),
                highlighted
            ));
            saveWorldPoints(minecraft, points);
            status = (highlighted ? "Highlight enabled for " : "Highlight disabled for ")
                + nameOf(points.get(index)) + ".";
            return true;
        }
        return false;
    }

    /** Removes an individual chest directly from the saved-chest list. */
    public static boolean removeDumpPoint(Minecraft minecraft, BlockPos position) {
        if (minecraft == null || minecraft.level == null || position == null) return false;
        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        boolean removed = points.removeIf(value -> position.equals(decode(value)));
        if (!removed) {
            status = "That dump chest is no longer registered.";
            return false;
        }
        if (selectedDumpPoint != null && worldKey(minecraft).equals(selectedDumpWorldKey)
            && selectedDumpPoint.equals(position)) {
            selectedDumpPoint = null;
            selectedDumpWorldKey = null;
        }
        saveWorldPoints(minecraft, points);
        status = "Removed dump chest at " + format(position) + ".";
        return true;
    }

    /** Emits short-lived block gizmos each tick for individually highlighted dump chests. */
    public static void tickHighlights(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null) return;
        for (String encoded : getWorldPoints(minecraft)) {
            if (!isHighlighted(encoded)) continue;
            BlockPos position = decode(encoded);
            if (position == null || !minecraft.level.hasChunkAt(position)) continue;
            Gizmos.cuboid(
                position,
                0.035F,
                GizmoStyle.strokeAndFill(0xFF72D6AD, 2.0F, 0x2872D6AD)
            ).persistForMillis(125);
        }
    }

    public record DumpPoint(BlockPos position, String name, String role, boolean highlighted) {
    }

    /** Returns the storage category assigned to the chest under the crosshair. */
    public static String getLookedAtChestRole(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null || !(minecraft.hitResult instanceof BlockHitResult hit)) return "No chest selected";
        return getWorldPoints(minecraft).stream()
            .filter(value -> {
                BlockPos saved = decode(value);
                return saved != null && saved.equals(hit.getBlockPos());
            })
            .findFirst()
            .map(value -> formatRole(roleOf(value)))
            .orElse("Unregistered");
    }

    /** Returns the custom item IDs assigned to the registered chest under the crosshair. */
    public static String getLookedAtChestFilter(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null || !(minecraft.hitResult instanceof BlockHitResult hit)) return "";
        return getWorldPoints(minecraft).stream()
            .filter(value -> {
                BlockPos saved = decode(value);
                return saved != null && saved.equals(hit.getBlockPos());
            })
            .findFirst()
            .map(value -> customFilterOf(value).replace('|', ','))
            .orElse("");
    }

    /** Assigns an exact item-ID allowlist to the registered chest under the crosshair. */
    public static boolean setLookedAtChestFilter(Minecraft minecraft, String rawFilter) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || !(minecraft.hitResult instanceof BlockHitResult hit)) {
            status = "Look directly at a registered chest first.";
            return false;
        }
        BlockPos selected = hit.getBlockPos().immutable();
        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        for (int index = 0; index < points.size(); index++) {
            BlockPos saved = decode(points.get(index));
            if (saved == null || !saved.equals(selected)) continue;

            Set<String> itemIds = new java.util.LinkedHashSet<>();
            if (rawFilter != null && !rawFilter.isBlank()) {
                for (String token : rawFilter.split(",")) {
                    String itemId = normalizeItemId(token);
                    if (itemId != null) itemIds.add(itemId);
                }
            }
            if (itemIds.isEmpty()) {
                status = "Enter at least one valid item ID for this custom chest filter.";
                return false;
            }

            points.set(index, encodePoint(
                selected,
                "CUSTOM",
                String.join("|", itemIds),
                nameOf(points.get(index)),
                isHighlighted(points.get(index))
            ));
            saveWorldPoints(minecraft, points);
            status = "Custom chest filter saved for " + itemIds.size() + " item type(s).";
            return true;
        }
        status = "Register this chest before assigning a custom item filter.";
        return false;
    }

    private static String normalizeItemId(String value) {
        if (value == null) return null;
        String itemId = value.trim().toLowerCase(Locale.ROOT);
        if (itemId.isEmpty()) return null;
        if (!itemId.contains(":")) itemId = "minecraft:" + itemId;
        return itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") ? itemId : null;
    }

    /** Removes the chest currently under the crosshair from the saved dump points. */
    public static boolean removeLookedAtChest(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || !(minecraft.hitResult instanceof BlockHitResult hit)) {
            status = "Look directly at a registered chest first.";
            return false;
        }

        BlockPos selected = hit.getBlockPos().immutable();
        List<String> points = new ArrayList<>(getWorldPoints(minecraft));
        boolean removed = points.removeIf(value -> {
            BlockPos saved = decode(value);
            return saved != null && saved.equals(selected);
        });
        if (!removed) {
            status = "That chest is not a registered dump point.";
            return false;
        }

        if (selectedDumpPoint != null && worldKey(minecraft).equals(selectedDumpWorldKey)
            && selectedDumpPoint.equals(selected)) {
            selectedDumpPoint = null;
            selectedDumpWorldKey = null;
        }
        saveWorldPoints(minecraft, points);
        status = "Removed dump chest at " + format(hit.getBlockPos()) + ".";
        return true;
    }

    /** Starts a dump when the player's main inventory is approaching capacity. */
    public static boolean requestIfNeeded(Minecraft minecraft) {
        if (AutoClutchController.isClutchPending()
            || InventorySellController.isRunning()
            || !ClientConfig.inventoryAutoDumpEnabled || running
            || NearbyLootController.isRunning()
            || minecraft == null
            || minecraft.player == null || minecraft.level == null || minecraft.gui.screen() != null
            || minecraft.player.isPassenger()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            return false;
        }

        int freeSlots = countFreeMainInventorySlots(minecraft);
        boolean inventorySpacePausePending = AutonomousGatheringController.isPausedForInventorySpace()
            || BaritoneFeatureController.isMaterialGatheringPausedForInventorySpace()
            || TreeHarvestController.isPausedForInventorySpace();
        if (freeSlots > ClientConfig.inventoryDumpFreeSlots && !inventorySpacePausePending) {
            return false;
        }

        // Prefer configured junk cleanup before a storage trip. A task that is already
        // paused because its target drop cannot fit must still be allowed to dump even
        // when unrelated, partially filled inventory slots remain.
        boolean forestryActive = TreeHarvestController.isRunning();
        boolean miningActive = AutonomousGatheringController.isMiningActive()
            || BaritoneFeatureController.isMaterialGatheringActive();
        if (forestryActive || miningActive) {
            boolean autoSellEnabled = forestryActive
                ? ClientConfig.forestryAutoDropJunkEnabled
                : ClientConfig.miningAutoDropJunkEnabled;
            String trashItemIds = forestryActive
                ? ClientConfig.forestryTrashItemIds
                : ClientConfig.miningTrashItemIds;
            String taskName = forestryActive ? "Forestry" : "Mining";

            if (autoSellEnabled && InventorySellController.start(minecraft, taskName, trashItemIds)) {
                // Stop the task before /sellgui opens. Each controller retains its own
                // resume snapshot and restarts only after the sell menu has closed.
                AutonomousGatheringController.pauseForInventoryDump(minecraft);
                BaritoneFeatureController.pauseForInventoryDump(minecraft);
                TreeHarvestController.pauseForInventoryDump();
                status = InventorySellController.getStatus();
                return true;
            }

            int droppedTrashStacks = GatheringInventoryCleanup.dropConfiguredTrash(
                minecraft,
                autoSellEnabled,
                trashItemIds
            );
            if (droppedTrashStacks > 0) {
                status = (forestryActive ? "Forestry" : "Mining")
                    + " cleared " + droppedTrashStacks
                    + " configured junk stack(s); checking the freed inventory space before dumping.";
                return false;
            }
        }

        boolean taskCanResume = AutonomousGatheringController.hasInventorySpaceForPausedMining(minecraft)
            || BaritoneFeatureController.hasInventorySpaceForPausedMaterialGathering(minecraft)
            || TreeHarvestController.hasInventorySpaceForPausedForestry(minecraft);
        if (taskCanResume) {
            status = "Configured junk cleanup freed a usable slot; resuming the interrupted gathering task.";
            return false;
        }

        if (!hasEligibleMainInventoryItems(minecraft)) {
            status = "Inventory is full of protected essentials; nothing eligible to dump.";
            return false;
        }

        List<BlockPos> points = getWorldPoints(minecraft).stream()
            .map(InventoryDumpController::decode)
            .filter(position -> position != null)
            .sorted(Comparator
                .comparingInt((BlockPos position) -> rolePriority(roleForPosition(minecraft, position)))
                .thenComparingDouble(position -> minecraft.player.distanceToSqr(Vec3.atCenterOf(position))))
            .toList();
        if (points.isEmpty()) {
            status = "Inventory nearly full. Add a dump chest in PotatoCraft settings.";
            return false;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            ensureProcess(baritone);
            returnCommandAfterDump = forestryActive
                ? ClientConfig.forestryReturnCommand.trim()
                : miningActive ? ClientConfig.miningReturnCommand.trim() : "";
            returnFinishMessage = "";
            AutonomousGatheringController.pauseForInventoryDump(minecraft);
            BaritoneFeatureController.pauseForInventoryDump(minecraft);
            TreeHarvestController.pauseForInventoryDump();
            BaritoneSettingsGuard.applyTemporaryNavigationProfile();
            PROCESS.activate();
            running = true;
            dumpTargets = List.copyOf(points);
            targetIndex = 0;
            target = dumpTargets.get(0);
            targetRole = roleForPosition(minecraft, target);
            waitTicks = 0;
            movedStacks = 0;
            sourceCountBeforeMove = 0;
            sourceStackBeforeMove = ItemStack.EMPTY;
            pathStallTicks = 0;
            lastPathPosition = null;
            lastTargetDistanceSquared = Double.MAX_VALUE;
            state = DumpState.PATHING;
            clearHomeCommandWait();
            if (ClientConfig.serverHomeCommandEnabled
                && minecraft.player.blockPosition().distSqr(target) > INTERACTION_DISTANCE_SQUARED) {
                if (ServerHomeCommandController.sendConfiguredHomeCommand(minecraft)) {
                    commandStartPosition = minecraft.player.position();
                    commandStartDimension = minecraft.level.dimension().toString();
                    commandWaitTicks = 0;
                    state = DumpState.COMMAND_WAIT;
                    status = "Sent server Home command. Waiting before travelling to the dump chest.";
                } else {
                    status = "Server Home command unavailable; using the local route to the dump chest.";
                }
            } else {
                status = "Travelling to dump chest at " + format(target) + ".";
            }
            return true;
        } catch (RuntimeException exception) {
            reset("Could not start inventory dump: " + message(exception));
            return false;
        }
    }

    /** Advances navigation, chest interaction, and server-confirmed quick-move transfers. */
    public static void tick(Minecraft minecraft) {
        if (AutoClutchController.isClutchPending()) return;
        if (!running) {
            // Keep chest restocking out of active loot and survival interactions.
            if (!NearbyLootController.isRunning() && !ThreatHandlingController.hasCurrentThreat()
                && !ThreatHandlingController.isRetreating()
                && !SurvivalController.isCriticalHealthMode()) {
                tickRestockFromOpenChest(minecraft);
            }
            return;
        }
        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            reset("Inventory dump stopped because the world is unavailable.");
            return;
        }
        if (ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            status = "Inventory dumping paused while survival protection is active.";
            return;
        }

        try {
            if (state == DumpState.RETURN_COMMAND_WAIT) {
                boolean dimensionChanged = !commandStartDimension.equals(minecraft.level.dimension().toString());
                boolean teleported = dimensionChanged
                    || minecraft.player.position().distanceToSqr(commandStartPosition)
                        >= HOME_COMMAND_TELEPORT_DISTANCE_SQUARED;
                if (!teleported && ++commandWaitTicks < HOME_COMMAND_WAIT_TICKS) {
                    status = "Waiting for the configured return command to send you back to the gathering area.";
                    return;
                }

                String completion = teleported
                    ? returnFinishMessage + " Returned using the task-specific server command."
                    : returnFinishMessage + " Return command did not teleport; resuming from the current location.";
                finish(completion);
                return;
            }

            if (state == DumpState.COMMAND_WAIT) {
                boolean dimensionChanged = !commandStartDimension.equals(minecraft.level.dimension().toString());
                boolean teleported = minecraft.player.position().distanceToSqr(commandStartPosition)
                    >= HOME_COMMAND_TELEPORT_DISTANCE_SQUARED;
                if (dimensionChanged) {
                    finish("Home command changed dimensions; dump stopped because the saved chests belong to the previous dimension.");
                    return;
                }
                if (!teleported && ++commandWaitTicks < HOME_COMMAND_WAIT_TICKS) {
                    status = "Waiting for the server Home command before routing to storage.";
                    return;
                }

                clearHomeCommandWait();
                state = DumpState.PATHING;
                pathStallTicks = 0;
                lastPathPosition = null;
                lastTargetDistanceSquared = Double.MAX_VALUE;
                status = teleported
                    ? "Home command completed. Routing to the dump chest."
                    : "No teleport detected. Falling back to normal pathfinding for the dump chest.";
            }

            if (state == DumpState.PATHING) {
                if (minecraft.gui.screen() != null) {
                    status = "Waiting for the open screen to close before travelling to storage.";
                    return;
                }
                if (target == null || (minecraft.level.hasChunkAt(target)
                    && !(minecraft.level.getBlockState(target).getBlock() instanceof ChestBlock))) {
                    if (!selectNextPoint(minecraft)) {
                        finish("No reachable registered dump chest remains.");
                        return;
                    }
                }

                if (minecraft.player.blockPosition().distSqr(target) <= INTERACTION_DISTANCE_SQUARED) {
                    BlockInteractionGuard.TargetHit chestHit = BlockInteractionGuard.findVisibleHit(minecraft, target);
                    if (chestHit == null) {
                        if (++pathStallTicks > PATH_STALL_LIMIT_TICKS) {
                            status = "Dump chest at " + format(target) + " has no visible reachable face. Trying another chest.";
                            if (!selectNextPoint(minecraft)) finish("No reachable registered dump chest remains.");
                        } else {
                            status = "At dump chest range; checking for a clear, reachable face ("
                                + pathStallTicks + "/" + PATH_STALL_LIMIT_TICKS + ").";
                        }
                        return;
                    }

                    pathStallTicks = 0;
                    state = DumpState.OPENING;
                    waitTicks = 0;
                    minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, chestHit.aimPoint());
                    minecraft.gameMode.useItemOn(
                        minecraft.player,
                        InteractionHand.MAIN_HAND,
                        chestHit.hit()
                    );
                    status = "Opening dump chest at " + format(target) + ".";
                    return;
                }

                double targetDistanceSquared = minecraft.player.distanceToSqr(Vec3.atCenterOf(target));
                Vec3 playerPosition = minecraft.player.position();
                boolean madeProgress = lastPathPosition == null
                    || playerPosition.distanceToSqr(lastPathPosition) >= 0.04D
                    || targetDistanceSquared + 0.04D < lastTargetDistanceSquared;
                if (madeProgress) {
                    lastPathPosition = playerPosition;
                    lastTargetDistanceSquared = targetDistanceSquared;
                    pathStallTicks = 0;
                } else {
                    pathStallTicks++;
                }

                if (pathStallTicks > PATH_STALL_LIMIT_TICKS) {
                    status = "Path to dump chest at " + format(target) + " stalled. Trying another storage point.";
                    if (!selectNextPoint(minecraft)) {
                        finish("No reachable registered dump chest remains.");
                    }
                    return;
                }
                status = "Travelling to dump chest at " + format(target) + ".";
                return;
            }

            if (state == DumpState.OPENING) {
                if (minecraft.player.containerMenu instanceof ChestMenu chestMenu) {
                    chestSlotCount = chestMenu.getContainer().getContainerSize();
                    menuSlot = chestSlotCount;
                    waitTicks = 0;
                    state = DumpState.TRANSFERRING;
                    status = "Organizing inventory into dump chest.";
                    return;
                }
                if (++waitTicks > 60) {
                    if (!selectNextPoint(minecraft)) {
                        finish("Could not open any registered dump chest.");
                    }
                }
                return;
            }

            if (state == DumpState.TRANSFERRING) {
                if (!(minecraft.player.containerMenu instanceof ChestMenu chestMenu)) {
                    finish("Dump chest closed before transfers completed.");
                    return;
                }

                if (waitTicks > 0) {
                    if (--waitTicks > 0) {
                        return;
                    }
                    ItemStack current = chestMenu.getSlot(menuSlot).getItem();
                    int currentCount = current.getCount();
                    boolean sameSourceStack = !current.isEmpty()
                        && ItemStack.isSameItemSameComponents(current, sourceStackBeforeMove);
                    boolean sourceStackMoved = current.isEmpty() && !sourceStackBeforeMove.isEmpty();
                    if (sourceStackMoved || (sameSourceStack && currentCount < sourceCountBeforeMove)) {
                        movedStacks++;
                        if (sameSourceStack && isEligibleForTarget(current, targetRole, target)
                            && matchesRole(current, targetRole, target)) {
                            sourceCountBeforeMove = currentCount;
                            issueQuickMove(minecraft, chestMenu);
                            return;
                        }
                    }
                    sourceStackBeforeMove = ItemStack.EMPTY;
                    menuSlot++;
                }

                while (menuSlot < chestSlotCount + 27) {
                    ItemStack stack = chestMenu.getSlot(menuSlot).getItem();
                    if (stack.isEmpty() || !isEligibleForTarget(stack, targetRole, target) || !matchesRole(stack, targetRole, target)) {
                        menuSlot++;
                        continue;
                    }
                    sourceCountBeforeMove = stack.getCount();
                    issueQuickMove(minecraft, chestMenu);
                    status = "Depositing " + stack.getHoverName().getString() + ".";
                    return;
                }

                state = DumpState.CLOSING;
                return;
            }

            if (state == DumpState.CLOSING) {
                if (!(minecraft.player.containerMenu instanceof ChestMenu chestMenu)) {
                    finish("Dump chest closed before transfers completed.");
                    return;
                }
                boolean itemsRemain = hasEligibleInventoryItems(chestMenu);
                minecraft.player.closeContainer();
                if (itemsRemain && selectNextPoint(minecraft)) {
                    status = "Chest filled. Moving to the next registered dump point.";
                    return;
                }
                completeDump(minecraft, itemsRemain
                    ? "All registered dump chests are full. Remaining items were kept; resuming task."
                    : movedStacks > 0
                        ? "Inventory dump complete. Deposited " + movedStacks + " stack transfer(s); resuming task."
                        : "Dump chests have no available space for eligible items; resuming task.");
            }
        } catch (RuntimeException exception) {
            if (minecraft.player.containerMenu instanceof ChestMenu) {
                minecraft.player.closeContainer();
            }
            finish("Inventory dump failed safely: " + message(exception));
        }
    }

    /** Stops inventory dumping before emergency fall protection needs exclusive input and movement. */
    public static void stopForSafety(String reason) {
        resetRestockState();
        if (!running) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }
        finish(reason == null || reason.isBlank()
            ? "Inventory dump paused for survival protection."
            : reason);
    }

    /** Cancels an active dump when the owning gathering task is explicitly stopped. */
    public static void stop() {
        resetRestockState();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }
        PROCESS.deactivate();
        clearHomeCommandWait();
        BaritoneSettingsGuard.restoreTemporaryNavigationProfile();
        running = false;
        target = null;
        targetRole = "MIXED";
        dumpTargets = List.of();
        state = DumpState.IDLE;
        waitTicks = 0;
        sourceCountBeforeMove = 0;
        sourceStackBeforeMove = ItemStack.EMPTY;
        pathStallTicks = 0;
        status = "Inventory dump stopped.";
    }

    public static boolean isRunning() {
        return running;
    }

    public static String getStatus() {
        return status;
    }

    public static int getDumpPointCount(Minecraft minecraft) {
        return minecraft == null || minecraft.level == null ? 0 : getWorldPoints(minecraft).size();
    }

    private static boolean hasEligibleInventoryItems(ChestMenu menu) {
        int end = Math.min(chestSlotCount + 27, menu.slots.size());
        for (int slot = chestSlotCount; slot < end; slot++) {
            ItemStack stack = menu.getSlot(slot).getItem();
            if (!stack.isEmpty() && isEligibleForAnyDump(stack, Minecraft.getInstance())) {
                return true;
            }
        }
        return false;
    }

    private static void issueQuickMove(Minecraft minecraft, ChestMenu menu) {
        sourceStackBeforeMove = menu.getSlot(menuSlot).getItem().copy();
        sourceCountBeforeMove = sourceStackBeforeMove.getCount();
        minecraft.gameMode.handleContainerInput(
            menu.containerId,
            menuSlot,
            0,
            ContainerInput.QUICK_MOVE,
            minecraft.player
        );
        waitTicks = MENU_SYNC_TICKS;
    }

    private static boolean selectNextPoint(Minecraft minecraft) {
        targetIndex++;
        if (targetIndex >= dumpTargets.size()) {
            return false;
        }
        target = dumpTargets.get(targetIndex);
        targetRole = roleForPosition(Minecraft.getInstance(), target);
        state = DumpState.PATHING;
        waitTicks = 0;
        pathStallTicks = 0;
        lastPathPosition = null;
        lastTargetDistanceSquared = Double.MAX_VALUE;
        status = "Trying next dump chest at " + format(target) + ".";
        return true;
    }

    private static void ensureProcess(IBaritone baritone) {
        if (registeredBaritone == baritone) {
            return;
        }
        registeredBaritone = baritone;
        baritone.getPathingControlManager().registerProcess(PROCESS);
    }

    private static boolean hasEligibleMainInventoryItems(Minecraft minecraft) {
        for (int slot = 9; slot < 36; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (!stack.isEmpty() && isEligibleForAnyDump(stack, minecraft)) {
                return true;
            }
        }
        return false;
    }

    private static int countFreeMainInventorySlots(Minecraft minecraft) {
        int free = 0;
        for (int slot = 9; slot < 36; slot++) {
            if (minecraft.player.getInventory().getItem(slot).isEmpty()) {
                free++;
            }
        }
        return free;
    }

    private static void resetRestockState() {
        restockMenuId = -1;
        restockWaitTicks = 0;
        restockScanCooldownTicks = 0;
        restockPendingSlot = -1;
        restockPendingCount = 0;
        RESTOCK_SKIPPED_SLOTS.clear();
    }

    private static void tickRestockFromOpenChest(Minecraft minecraft) {
        if (!ClientConfig.inventoryRestockEnabled || minecraft == null || minecraft.player == null
            || minecraft.gameMode == null || minecraft.gui.screen() == null
            || !(minecraft.player.containerMenu instanceof ChestMenu menu)) {
            resetRestockState();
            return;
        }
        if (restockMenuId != menu.containerId) {
            resetRestockState();
            restockMenuId = menu.containerId;
        }
        if (restockWaitTicks > 0) {
            if (--restockWaitTicks > 0) return;
            ItemStack pending = menu.getSlot(restockPendingSlot).getItem();
            if (pending.getCount() >= restockPendingCount) RESTOCK_SKIPPED_SLOTS.add(restockPendingSlot);
            restockPendingSlot = -1;
            return;
        }
        if (restockScanCooldownTicks > 0) {
            restockScanCooldownTicks--;
            return;
        }
        for (int slot = 0; slot < menu.getContainer().getContainerSize(); slot++) {
            if (RESTOCK_SKIPPED_SLOTS.contains(slot)) continue;
            ItemStack stack = menu.getSlot(slot).getItem();
            if (stack.isEmpty()) continue;
            int targetCount = getRestockTargetCount(stack);
            if (targetCount <= 0 || countItemInMainInventory(minecraft, stack) >= targetCount) continue;
            restockPendingSlot = slot;
            restockPendingCount = stack.getCount();
            minecraft.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.QUICK_MOVE, minecraft.player);
            restockWaitTicks = MENU_SYNC_TICKS;
            status = "Restocking " + stack.getHoverName().getString() + " from the open chest.";
            return;
        }
        restockScanCooldownTicks = 10;
    }

    private static int getRestockTargetCount(ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String rules = ClientConfig.inventoryRestockRules;
        if (rules == null || rules.isBlank()) return 0;

        if (!rules.equals(cachedRestockRules)) {
            Map<String, Integer> parsed = new HashMap<>();
            for (String entry : rules.split(",")) {
                String[] parts = entry.trim().split("=", 2);
                if (parts.length != 2 || parts[0].isBlank()) continue;
                try {
                    int count = Integer.parseInt(parts[1].trim());
                    parsed.putIfAbsent(parts[0].trim().toLowerCase(Locale.ROOT), Math.max(0, Math.min(2304, count)));
                } catch (NumberFormatException ignored) {
                    // Ignore malformed entries without breaking valid restock rules.
                }
            }
            cachedRestockRules = rules;
            cachedRestockTargets = Map.copyOf(parsed);
        }

        return cachedRestockTargets.getOrDefault(itemId.toLowerCase(Locale.ROOT), 0);
    }

    private static int countItemInMainInventory(Minecraft minecraft, ItemStack target) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (ItemStack.isSameItemSameComponents(stack, target)) count += stack.getCount();
        }
        return count;
    }

    private static int rolePriority(String role) {
        return role == null || role.equals("MIXED") ? 1 : 0;
    }

    private static boolean matchesRole(ItemStack stack, String role, BlockPos chestPosition) {
        if (role == null || role.equals("MIXED")) return true;
        if (role.equals("CUSTOM")) return matchesCustomFilter(stack, chestPosition);
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        return switch (role) {
            case "BLOCKS" -> containsAny(path, "stone", "cobble", "dirt", "grass_block", "sand", "gravel", "deepslate",
                "netherrack", "end_stone", "bone_block", "planks", "log", "wood", "brick", "glass", "terracotta", "concrete", "slab", "stairs");
            case "ORES" -> path.endsWith("_ore") || path.startsWith("raw_")
                || containsAny(path, "diamond", "emerald", "lapis", "redstone", "coal", "quartz",
                    "amethyst", "iron_ingot", "gold_ingot", "copper_ingot", "ancient_debris", "netherite");
            case "FARMING" -> containsAny(path, "wheat", "carrot", "potato", "beetroot", "seed", "sapling", "fungus",
                "sugar_cane", "bamboo", "melon", "pumpkin", "wart", "cocoa", "hay", "bone_meal", "berry", "mushroom");
            case "MOB_DROPS" -> !path.equals("bone_meal") && !path.equals("bone_block")
                && containsAny(path, "rotten_flesh", "bone", "string", "gunpowder", "spider_eye", "ender_pearl",
                "blaze_rod", "ghast_tear", "slime_ball", "magma_cream", "phantom_membrane", "leather", "feather", "arrow",
                "ink_sac", "prismarine_shard", "prismarine_crystals", "shulker_shell", "nautilus_shell", "turtle_scute");
            default -> true;
        };
    }

    private static boolean matchesCustomFilter(ItemStack stack, BlockPos chestPosition) {
        if (chestPosition == null) return false;
        String encoded = getWorldPoints(Minecraft.getInstance()).stream()
            .filter(value -> {
                BlockPos saved = decode(value);
                return saved != null && saved.equals(chestPosition);
            })
            .findFirst()
            .orElse(null);
        String rawFilter = customFilterOf(encoded);
        if (rawFilter.isBlank()) return false;
        if (!rawFilter.equals(cachedCustomFilter)) {
            Set<String> parsed = new HashSet<>();
            for (String itemId : rawFilter.split("\\|")) {
                String normalized = normalizeItemId(itemId);
                if (normalized != null) parsed.add(normalized);
            }
            cachedCustomFilter = rawFilter;
            cachedCustomFilterItems = Set.copyOf(parsed);
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT);
        return cachedCustomFilterItems.contains(itemId);
    }

    private static boolean containsAny(String value, String... fragments) {
        for (String fragment : fragments) {
            if (value.contains(fragment)) return true;
        }
        return false;
    }

    private static String roleForPosition(Minecraft minecraft, BlockPos position) {
        if (minecraft == null || minecraft.level == null || position == null) return "MIXED";
        return getWorldPoints(minecraft).stream()
            .filter(value -> {
                BlockPos saved = decode(value);
                return saved != null && saved.equals(position);
            })
            .findFirst()
            .map(InventoryDumpController::roleOf)
            .orElse("MIXED");
    }

    private static String roleOf(String encoded) {
        String[] fields = metadataFields(encoded);
        if (fields.length < 2) return "MIXED";
        String role = fields[1].toUpperCase(Locale.ROOT);
        return List.of("MIXED", "BLOCKS", "ORES", "FARMING", "MOB_DROPS", "CUSTOM").contains(role)
            ? role
            : "MIXED";
    }

    private static String customFilterOf(String encoded) {
        String[] fields = metadataFields(encoded);
        return fields.length < 3 ? "" : fields[2];
    }

    private static String nameOf(String encoded) {
        String[] fields = metadataFields(encoded);
        if (fields.length >= 4 && !fields[3].isBlank()) return fields[3];
        BlockPos position = decode(encoded);
        return position == null ? "Dump chest" : defaultDumpPointName(position);
    }

    private static boolean isHighlighted(String encoded) {
        String[] fields = metadataFields(encoded);
        return fields.length >= 5 && "1".equals(fields[4]);
    }

    private static String[] metadataFields(String encoded) {
        return encoded == null ? new String[0] : encoded.split("~", -1);
    }

    private static String encodePoint(BlockPos position, String role, String customFilter, String name, boolean highlighted) {
        return encode(position) + "~" + role + "~" + (customFilter == null ? "" : customFilter)
            + "~" + sanitizeDumpPointName(name) + "~" + (highlighted ? "1" : "0");
    }

    private static String defaultDumpPointName(BlockPos position) {
        return "Dump chest " + position.getX() + " " + position.getY() + " " + position.getZ();
    }

    private static String sanitizeDumpPointName(String rawName) {
        if (rawName == null) return "";
        String name = rawName.trim()
            .replaceAll("[,;=~|:\\r\\n]", " ")
            .replaceAll("\\s+", " ");
        return name.length() > 40 ? name.substring(0, 40).trim() : name;
    }

    private static String formatRole(String role) {
        return switch (role) {
            case "BLOCKS" -> "Blocks";
            case "ORES" -> "Ores and minerals";
            case "FARMING" -> "Farm goods";
            case "MOB_DROPS" -> "Mob drops";
            case "CUSTOM" -> "Custom item filter";
            default -> "Mixed storage";
        };
    }

    private static boolean isEligibleForTarget(ItemStack stack, String role, BlockPos chestPosition) {
        return !isProtected(stack) && matchesRole(stack, role, chestPosition);
    }

    private static boolean isEligibleForAnyDump(ItemStack stack, Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null) return false;

        for (String encoded : getWorldPoints(minecraft)) {
            BlockPos position = decode(encoded);
            if (position == null) continue;

            String role = roleOf(encoded);
            if (!isProtected(stack) && matchesRole(stack, role, position)) {
                return true;
            }
        }

        return false;
    }

    private static boolean isProtected(ItemStack stack) {
        Item item = stack.getItem();
        String itemPath = BuiltInRegistries.ITEM.getKey(item).getPath().toLowerCase(Locale.ROOT);
        return stack.isDamageableItem()
            || stack.isEnchanted()
            || stack.is(Items.ENCHANTED_BOOK)
            || stack.has(DataComponents.CUSTOM_NAME)
            || stack.has(DataComponents.LORE)
            || (stack.has(DataComponents.FOOD) && stack.has(DataComponents.CONSUMABLE))
            || itemPath.contains("potion")
            || itemPath.contains("ominous_bottle")
            || itemPath.contains("experience_bottle")
            || itemPath.contains("enchanted_book")
            || itemPath.contains("map")
            || itemPath.contains("compass")
            || itemPath.equals("clock")
            || itemPath.equals("name_tag")
            || itemPath.equals("saddle")
            || itemPath.equals("lead")
            || itemPath.contains("horse_armor")
            || itemPath.contains("music_disc")
            || itemPath.contains("disc_fragment")
            || itemPath.contains("smithing_template")
            || itemPath.contains("pottery_sherd")
            || itemPath.contains("banner_pattern")
            || itemPath.equals("nether_star")
            || itemPath.equals("heart_of_the_sea")
            || itemPath.contains("seed")
            || itemPath.endsWith("_sapling")
            || itemPath.endsWith("_fungus")
            || itemPath.equals("nether_wart")
            || itemPath.equals("cocoa_beans")
            || itemPath.contains("totem")
            || itemPath.endsWith("death_stone")
            || itemPath.endsWith("deathstone")
            || itemPath.equals("bucket")
            || itemPath.endsWith("_bucket")
            || itemPath.contains("ender_pearl")
            || itemPath.contains("torch")
            || itemPath.endsWith("_arrow")
            || itemPath.equals("arrow")
            || itemPath.equals("firework_rocket")
            || itemPath.endsWith("_shulker_box");
    }

    private static List<String> getWorldPoints(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null) {
            return List.of();
        }

        String key = worldKey(minecraft);
        String all = ClientConfig.inventoryDumpPoints;
        if (key.equals(cachedWorldPointsKey) && Objects.equals(all, cachedWorldPointsConfig)) {
            return cachedWorldPoints;
        }

        if (all == null || all.isBlank()) {
            cachedWorldPointsKey = key;
            cachedWorldPointsConfig = all;
            cachedWorldPoints = List.of();
            return cachedWorldPoints;
        }

        List<String> points = new ArrayList<>();
        for (String entry : all.split(";")) {
            int separator = entry.indexOf('=');
            if (separator > 0 && entry.substring(0, separator).equals(key)) {
                String value = entry.substring(separator + 1);
                if (!value.isBlank()) {
                    points.addAll(List.of(value.split(",")));
                }
            }
        }

        cachedWorldPointsKey = key;
        cachedWorldPointsConfig = all;
        cachedWorldPoints = List.copyOf(points);
        return cachedWorldPoints;
    }

    private static void saveWorldPoints(Minecraft minecraft, List<String> points) {
        String key = worldKey(minecraft);
        List<String> entries = new ArrayList<>();
        String all = ClientConfig.inventoryDumpPoints;
        if (all != null && !all.isBlank()) {
            for (String entry : all.split(";")) {
                int separator = entry.indexOf('=');
                if (separator > 0 && !entry.substring(0, separator).equals(key)) {
                    entries.add(entry);
                }
            }
        }
        entries.add(key + "=" + String.join(",", points));
        ClientConfig.inventoryDumpPoints = String.join(";", entries);
        ClientConfig.save();
    }

    private static String worldKey(Minecraft minecraft) {
        String server = minecraft.getCurrentServer() == null
            ? "singleplayer"
            : minecraft.getCurrentServer().ip;
        String world = minecraft.getSingleplayerServer() == null
            ? server
            : minecraft.getSingleplayerServer().getWorldData().getLevelName();
        return (world + "|" + minecraft.level.dimension().toString()).replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static String encode(BlockPos position) {
        return position.getX() + ":" + position.getY() + ":" + position.getZ();
    }

    private static BlockPos decode(String value) {
        try {
            int roleSeparator = value.indexOf('~');
            String coordinateValue = roleSeparator < 0 ? value : value.substring(0, roleSeparator);
            String[] coordinates = coordinateValue.split(":");
            return coordinates.length == 3
                ? new BlockPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]), Integer.parseInt(coordinates[2]))
                : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static void clearHomeCommandWait() {
        commandStartPosition = null;
        commandStartDimension = "";
        commandWaitTicks = 0;
    }

    /** Returns a completed inventory dump to the active mining or forestry home when configured. */
    private static void completeDump(Minecraft minecraft, String message) {
        String command = returnCommandAfterDump == null ? "" : returnCommandAfterDump.trim();
        if (command.isBlank()) {
            finish(message);
            return;
        }

        if (!ServerHomeCommandController.sendCommand(minecraft, command)) {
            finish(message + " Could not send the configured return command; resuming at the dump location.");
            return;
        }

        returnFinishMessage = message;
        commandStartPosition = minecraft.player.position();
        commandStartDimension = minecraft.level.dimension().toString();
        commandWaitTicks = 0;
        state = DumpState.RETURN_COMMAND_WAIT;
        status = "Sent return command " + command + ". Waiting to return to the gathering area.";
    }

    private static void finish(String message) {
        PROCESS.deactivate();
        clearHomeCommandWait();
        BaritoneSettingsGuard.restoreTemporaryNavigationProfile();
        running = false;
        target = null;
        dumpTargets = List.of();
        targetIndex = 0;
        state = DumpState.IDLE;
        waitTicks = 0;
        pathStallTicks = 0;
        lastPathPosition = null;
        lastTargetDistanceSquared = Double.MAX_VALUE;
        sourceCountBeforeMove = 0;
        sourceStackBeforeMove = ItemStack.EMPTY;
        returnCommandAfterDump = "";
        returnFinishMessage = "";
        status = message;
    }

    private static void reset(String message) {
        finish(message);
    }

    private static String message(RuntimeException exception) {
        String value = exception.getMessage();
        return value == null || value.isBlank() ? exception.getClass().getSimpleName() : value;
    }

    private static final class DumpProcess implements IBaritoneProcess {
        private BlockPos goal;
        private boolean active;

        private void activate() {
            active = true;
        }

        private void deactivate() {
            active = false;
            goal = null;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            if (!active || target == null || state != DumpState.PATHING || Minecraft.getInstance().gui.screen() != null) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            if (calcFailed || goal == null || !goal.equals(target)) {
                goal = target;
                return new PathingCommand(new GoalGetToBlock(target), PathingCommandType.SET_GOAL_AND_PATH);
            }
            return new PathingCommand(new GoalGetToBlock(target), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // The dump state is retained if a higher-priority safety process takes control.
        }

        @Override
        public double priority() {
            return 98.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft inventory dump";
        }
    }
}
