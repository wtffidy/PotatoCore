package com.tato.potatocraft.fabric.client.gathering;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.inventory.InventorySellController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.ClaimProtectionTracker;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;

import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import baritone.api.IBaritone;
import baritone.api.process.IExploreProcess;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Harvests connected log clusters using Baritone pathing, including fallen or mushroom-associated
 * logs that have no leaves. The controller deliberately does not use MineProcess: every pathing goal
 * is tied to a specific log position so unrelated blocks are not treated as the target.
 */
public final class TreeHarvestController {
    private static final int SEARCH_HORIZONTAL_RADIUS = 16;
    private static final int SEARCH_BELOW = 24;
    private static final int SEARCH_ABOVE = 64;
    private static final int MAX_TREE_LOGS = 1024;
    private static final BlockPos[] LOG_NEIGHBORS = new BlockPos[] {
        new BlockPos(-1, -1, -1),
        new BlockPos(-1, -1, 0),
        new BlockPos(-1, -1, 1),
        new BlockPos(-1, 0, -1),
        new BlockPos(-1, 0, 0),
        new BlockPos(-1, 0, 1),
        new BlockPos(-1, 1, -1),
        new BlockPos(-1, 1, 0),
        new BlockPos(-1, 1, 1),
        new BlockPos(0, -1, -1),
        new BlockPos(0, -1, 0),
        new BlockPos(0, -1, 1),
        new BlockPos(0, 0, -1),
        new BlockPos(0, 0, 1),
        new BlockPos(0, 1, -1),
        new BlockPos(0, 1, 0),
        new BlockPos(0, 1, 1),
        new BlockPos(1, -1, -1),
        new BlockPos(1, -1, 0),
        new BlockPos(1, -1, 1),
        new BlockPos(1, 0, -1),
        new BlockPos(1, 0, 0),
        new BlockPos(1, 0, 1),
        new BlockPos(1, 1, -1),
        new BlockPos(1, 1, 0),
        new BlockPos(1, 1, 1)
    };
    private static final int MAX_REPLANT_WAIT_TICKS = 240;
    private static final int RESCAN_DELAY_TICKS = 40;
    private static final int MAX_COMPLETED_TREES = 4096;
    private static final int SCAN_BLOCK_BUDGET_PER_TICK = 4096;
    private static final int PATH_STALL_TICKS = 100;
    private static final int MAX_PATH_REPLANS = 2;
    private static final int DROP_SETTLE_TICKS = 60;
    private static final int DROP_EMPTY_WAIT_TICKS = 60;
    private static final int SHARED_CANOPY_EMPTY_WAIT_TICKS = 10;
    private static final int DROP_TARGET_WAIT_TICKS = 40;
    private static final int DROP_PICKUP_MAX_TICKS = 600;
    private static final int DROP_SCAN_INTERVAL_TICKS = 5;
    private static final double DROP_PICKUP_MARGIN = 0.15D;

    private static final TreeProcess PROCESS = new TreeProcess();
    private static IBaritone registeredBaritone;
    private static boolean running;
    private static String status = "Idle";
    private static String activeTarget = "";
    private static List<BlockPos> currentTree = List.of();
    private static int currentIndex;
    private static BlockPos currentBase;
    private static Block currentLogType;
    private static List<Block> allowedLogTypes = List.of();
    private static Set<Block> allowedLogTypeSet = Set.of();
    private static Block currentSapling;
    private static BlockPos currentTarget;
    private static BlockPos destroyingTarget;
    private static Direction destroyingFace;
    private static int startingDropCount;
    private static int requestedDrops;
    private static int pathStallTicks;
    private static int pathCalculationTicks;
    private static int pathReplanCount;
    private static Vec3 lastProgressPosition;
    private static double lastTargetDistanceSquared = Double.MAX_VALUE;
    private static int replantWaitTicks;
    private static boolean replantAttempted;
    private static boolean currentTreeHasSharedCanopy;
    private static boolean collectingDrops;
    private static AABB dropSearchArea;
    private static ItemEntity currentDropTarget;
    private static int dropSettleTicks;
    private static int dropEmptyTicks;
    private static int dropTargetWaitTicks;
    private static int dropScanTicks;
    private static int dropElapsedTicks;
    private static int dropPathFailureCount;
    private static final Set<Integer> ignoredDropEntityIds = new HashSet<>();
    private static boolean finishingAfterCleanup;
    private static boolean inventorySpacePausePending;
    private static boolean inventoryDumpPausePending;
    private static boolean exploring;
    private static BlockPos explorationOrigin;
    private static Level scanLevel;
    private static BlockPos scanOrigin;
    private static int scanMinY;
    private static int scanMaxY;
    private static int scanColumn;
    private static int scanY;
    private static boolean scanInProgress;
    private static final List<BlockPos> scanCandidates = new ArrayList<>();
    private static int rescanTicks;
    private static long lastClaimDenialCount;
    private static final Set<BlockPos> completedBases = new LinkedHashSet<>();

    private TreeHarvestController() {
    }

    /** Starts tree-aware forestry with bounded travel through unexplored chunks. */
    public static boolean start(Minecraft minecraft, String selector, int quantity, List<Block> allowedLogs) {
        stop();
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            status = "Join a world before starting forestry.";
            return false;
        }
        if (allowedLogs == null || allowedLogs.isEmpty()) {
            status = "No log blocks match: " + selector;
            return false;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (registeredBaritone != baritone) {
                baritone.getPathingControlManager().registerProcess(PROCESS);
                registeredBaritone = baritone;
            }

            BaritoneSettingsGuard.applyForestryProfile(!ClientConfig.miningPrecisionMode);
            PROCESS.activate();
            explorationOrigin = minecraft.player.blockPosition().immutable();
            exploring = false;
            startingDropCount = countAllowedLogs(minecraft, allowedLogs);
            lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
            requestedDrops = Math.max(0, quantity);
            allowedLogTypes = List.copyOf(allowedLogs);
            allowedLogTypeSet = Set.copyOf(allowedLogs);
            completedBases.clear();
            resetPathProgress();
            resetDropRecovery();
            replantWaitTicks = 0;
            rescanTicks = 0;
            running = true;
            finishingAfterCleanup = false;
            inventorySpacePausePending = false;
            inventoryDumpPausePending = false;

            if (!selectNextTree(minecraft)) {
                if (scanInProgress) {
                    status = "Forestry: scanning nearby trees before travelling.";
                } else {
                    beginExploration(minecraft);
                }
            }

            if (currentTarget != null) {
                status = "Forestry: selected tree with " + currentTree.size() + " logs.";
            }
            return true;
        } catch (RuntimeException exception) {
            stopInternal(true);
            status = "Could not start tree harvesting: " + message(exception);
            return false;
        }
    }

    /** Advances exact-block harvesting, quota checks, and optional sapling replanting. */
    public static void tick() {
        if (!running) {
            return;
        }

        try {
            tickActiveTask();
        } catch (RuntimeException exception) {
            String failure = message(exception);
            try {
                stopInternal(true);
                status = "Forestry stopped safely after an unexpected error: " + failure;
            } catch (RuntimeException cleanupException) {
                running = false;
                PROCESS.deactivate();
                status = "Forestry stopped after an error: " + failure
                    + ". Cleanup also failed: " + message(cleanupException);
            }
        }
    }

    /** Runs one forestry update; the public tick boundary owns failure cleanup. */
    private static void tickActiveTask() {
        Minecraft minecraft = Minecraft.getInstance();
        if (inventoryDumpPausePending) {
            if (InventoryDumpController.isRunning() || InventorySellController.isRunning()) {
                status = "Forestry paused while inventory is being dumped.";
                return;
            }

            inventoryDumpPausePending = false;
            inventorySpacePausePending = false;
            if (exploring) {
                BaritoneSettingsGuard.applyForestryExplorationMode();
            } else {
                BaritoneSettingsGuard.applyForestryProfile(!ClientConfig.miningPrecisionMode);
            }

            if (collectingDrops && currentDropTarget != null && currentDropTarget.isAlive()) {
                PROCESS.setPickupTarget(currentDropTarget.blockPosition());
            } else if (currentTarget != null) {
                PROCESS.setTarget(currentTarget);
            }
            status = "Forestry resumed after inventory dump.";
        }

        // Baritone requires a process to deactivate itself when it loses control.
        // Re-arm the retained target on the next client tick so higher-priority
        // safety processes can take over without leaving this process half-active.
        PROCESS.activate();

        if (minecraft.player == null || minecraft.level == null || !minecraft.player.isAlive()) {
            stopInternal(true);
            status = "Forestry stopped because the player or world is unavailable.";
            return;
        }
        if (ThreatHandlingController.hasCurrentThreat() || SurvivalController.isCriticalHealthMode()) {
            stopDestroying(minecraft);
            status = "Forestry paused while survival protection is active.";
            return;
        }
        BaritoneFeatureController.tickAutoEatingForGathering(minecraft);
        if (minecraft.gui.screen() != null) {
            stopDestroying(minecraft);
            status = "Forestry paused while a screen is open.";
            return;
        }
        if (minecraft.player.isPassenger()) {
            stopDestroying(minecraft);
            stopInternal(true);
            status = "Forestry paused by safety guard: exit your vehicle first.";
            return;
        }
        if (inventorySpacePausePending) {
            if (InventorySellController.isRunning()) {
                status = InventorySellController.getStatus();
                return;
            }
            if (!hasInventorySpace(minecraft)) {
                status = "Forestry paused: waiting for inventory space or a registered dump chest.";
                return;
            }
            inventorySpacePausePending = false;
            if (collectingDrops && currentDropTarget != null && currentDropTarget.isAlive()) {
                PROCESS.setPickupTarget(currentDropTarget.blockPosition());
            } else if (currentTarget != null) {
                PROCESS.setTarget(currentTarget);
            }
            status = "Forestry resumed after inventory space was freed.";
        }
        if (!exploring) {
            BaritoneSettingsGuard.ensureForestryPermissions();
        }

        if (exploring && hasReachedExplorationLimit(minecraft)) {
            int gathered = Math.max(0, countAllowedLogs(minecraft, allowedLogTypes) - startingDropCount);
            int radius = ClientConfig.forestryExploreRadius;
            stopInternal(true);
            status = "Forestry finished: explored " + radius + " blocks ("
                + String.format(Locale.ROOT, "%.1f miles", radius / 1609.344D)
                + ") and collected " + gathered + " additional logs.";
            return;
        }

        if (requestedDrops > 0 && countAllowedLogs(minecraft, allowedLogTypes) - startingDropCount >= requestedDrops) {
            requestedDrops = 0;
            finishingAfterCleanup = true;

            // Finish the already-selected tree so its leaf drops are collected and its
            // temporary climbing blocks are recovered before the quota stops forestry.
            if (currentBase == null) {
                currentTree = List.of();
                currentTarget = null;
                currentSapling = null;
                resetDropRecovery();
                PROCESS.setTarget(null);
                status = "Forestry quota reached. Recovering temporary climbing blocks.";
            } else {
                status = "Forestry quota reached. Finishing this tree and collecting its drops.";
            }
        }

        if (minecraft.gui.screen() == null && !hasInventorySpace(minecraft)) {
            stopDestroying(minecraft);
            try {
                BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Keep the forestry objective paused even if Baritone is already releasing control.
            }
            PROCESS.deactivate();
            inventorySpacePausePending = true;

            if (ClientConfig.forestryAutoDropJunkEnabled
                && InventorySellController.start(minecraft, "Forestry", ClientConfig.forestryTrashItemIds)) {
                status = InventorySellController.getStatus();
                return;
            }

            int droppedStacks = GatheringInventoryCleanup.dropConfiguredTrash(
                minecraft, ClientConfig.forestryAutoDropJunkEnabled, ClientConfig.forestryTrashItemIds);
            if (droppedStacks > 0 && hasInventorySpace(minecraft)) {
                status = "Dropped " + droppedStacks + " configured junk stack(s); forestry will resume.";
                return;
            }

            status = "Forestry paused: inventory full. Waiting for sell, storage, or a free slot.";
            return;
        }

        if (exploring && currentTarget == null) {
            status = getExplorationStatus(minecraft);
        }

        if (ClaimProtectionTracker.getDenialCount() > lastClaimDenialCount) {
            lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
            String denial = ClaimProtectionTracker.getLastMessage();
            if (currentTarget != null) {
                status = "Claim protection blocked log at " + format(currentTarget) + ". Skipping it.";
                advanceTarget(minecraft);
                return;
            }
            if (currentBase != null && currentSapling != null) {
                replantAttempted = true;
                replantWaitTicks = 40;
                status = "Claim protection blocked replanting. Skipping this sapling.";
                finishCurrentTree(minecraft);
                return;
            }
            status = "Claim protection denied an action: " + denial;
        }

        if (currentTarget != null) {
            if (!isTargetLog(minecraft, currentTarget)) {
                stopDestroying(minecraft);
                advanceTarget(minecraft);
                return;
            }

            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();

            // Prefer a direct chop over waiting for Baritone to calculate a route.
            // This prevents needless path calculations when the log is already in reach.
            if (hasDirectChopAccess(minecraft)) {
                baritone.getPathingBehavior().cancelEverything();
                PROCESS.setTarget(null);
                if (tryChopTarget(minecraft)) {
                    resetPathProgress();
                    status = "Chopping tree: log " + (currentIndex + 1) + "/" + currentTree.size()
                        + " at " + format(currentTarget) + ".";
                    return;
                }
                PROCESS.setTarget(currentTarget);
            }

            if (PROCESS.consumePathFailure(currentTarget)) {
                baritone.getPathingBehavior().cancelEverything();
                if (pathReplanCount >= MAX_PATH_REPLANS) {
                    status = "Skipping unreachable log at " + format(currentTarget)
                        + " after repeated failed route calculations.";
                    advanceTarget(minecraft);
                    return;
                }

                pathReplanCount++;
                pathCalculationTicks = 0;
                pathStallTicks = 0;
                lastProgressPosition = minecraft.player.position();
                lastTargetDistanceSquared = minecraft.player.position()
                    .distanceToSqr(Vec3.atCenterOf(currentTarget));
                PROCESS.setTarget(currentTarget);
                status = "Forestry route failed for log " + format(currentTarget)
                    + ". Retrying (" + pathReplanCount + "/" + MAX_PATH_REPLANS + ").";
                return;
            }

            if (baritone.getPathingBehavior().getInProgress().isPresent()) {
                if (++pathCalculationTicks >= PATH_STALL_TICKS) {
                    baritone.getPathingBehavior().cancelEverything();
                    if (pathReplanCount >= MAX_PATH_REPLANS) {
                        status = "Skipping a log with a route that repeatedly fails to calculate at " + format(currentTarget) + ".";
                        advanceTarget(minecraft);
                        return;
                    }

                    pathReplanCount++;
                    pathCalculationTicks = 0;
                    pathStallTicks = 0;
                    PROCESS.setTarget(currentTarget);
                    status = "Forestry route calculation stalled. Recalculating log " + format(currentTarget) + ".";
                    return;
                }

                status = "Forestry: calculating a route to " + format(currentTarget)
                    + " (" + pathCalculationTicks + "/" + PATH_STALL_TICKS + " ticks).";
                return;
            }
            pathCalculationTicks = 0;
            if (isBaritoneBreaking()) {
                resetPathProgress();
                status = "Forestry: clearing an obstruction on the way to log " + format(currentTarget) + ".";
                return;
            }

            if (tryChopTarget(minecraft)) {
                resetPathProgress();
                status = "Chopping tree: log " + (currentIndex + 1) + "/" + currentTree.size()
                    + " at " + format(currentTarget) + ".";
                return;
            }

            Vec3 currentPosition = minecraft.player.position();
            double targetDistanceSquared = currentPosition.distanceToSqr(Vec3.atCenterOf(currentTarget));
            boolean madeProgress = lastProgressPosition == null
                || currentPosition.distanceToSqr(lastProgressPosition) >= 0.04D
                || targetDistanceSquared + 0.04D < lastTargetDistanceSquared;
            if (madeProgress) {
                lastProgressPosition = currentPosition;
                lastTargetDistanceSquared = targetDistanceSquared;
                pathStallTicks = 0;
                pathReplanCount = 0;
            } else if (++pathStallTicks >= PATH_STALL_TICKS) {
                baritone.getPathingBehavior().cancelEverything();
                if (pathReplanCount >= MAX_PATH_REPLANS) {
                    status = "Skipping an unreachable log at " + format(currentTarget) + ".";
                    advanceTarget(minecraft);
                    return;
                }

                pathReplanCount++;
                pathStallTicks = 0;
                lastProgressPosition = currentPosition;
                lastTargetDistanceSquared = targetDistanceSquared;
                PROCESS.setTarget(currentTarget);
                status = "Forestry path stalled. Replanning log " + format(currentTarget) + ".";
                return;
            }

            status = "Chopping tree: log " + (currentIndex + 1) + "/" + currentTree.size()
                + " at " + format(currentTarget) + ".";
            return;
        }

        if (collectingDrops && tickDropRecovery(minecraft)) {
            return;
        }

        // Recover temporary climbing blocks before replanting so the player does not
        // plant while still standing on the scaffold used to reach the upper logs.
        if (AutomationBlockTracker.tickForestryCleanup(minecraft)) {
            status = "Forestry: recovering temporary climbing blocks.";
            return;
        }

        if (currentBase != null && currentSapling != null) {
            if (tryReplant(minecraft)) {
                finishCurrentTree(minecraft);
                return;
            }
            replantWaitTicks++;
            if (replantWaitTicks >= MAX_REPLANT_WAIT_TICKS) {
                status = "Tree harvested. Replant skipped: couldn't safely reach or place its sapling.";
                finishCurrentTree(minecraft);
                return;
            }
            status = "Tree harvested. Returning to its base to replant.";
            return;
        }

        if (currentBase != null) {
            finishCurrentTree(minecraft);
            return;
        }
        if (finishingAfterCleanup) {
            stopInternal(true);
            status = "Forestry finished: quota reached and temporary climbing blocks recovered.";
            return;
        }

        if (!scanInProgress) {
            if (rescanTicks++ < RESCAN_DELAY_TICKS) {
                return;
            }
            rescanTicks = 0;
        }

        if (!selectNextTree(minecraft)) {
            if (scanInProgress) {
                status = exploring
                    ? getExplorationStatus(minecraft)
                    : "Forestry: scanning nearby trees.";
            } else {
                beginExploration(minecraft);
            }
        }
    }

    /** Stops the active tree process and releases Baritone movement control. */
    public static void stop() {
        // Always clear the custom process, even while it is between targets or waiting to replant.
        stopInternal(true);
        status = "Stopped";
    }

    /** Sets a temporary cleanup destination for a block placed by this forestry task. */
    public static void setCleanupTarget(BlockPos position) {
        if (running && currentTarget == null && position != null) {
            PROCESS.setTarget(position);
        }
    }

    /** Clears the temporary cleanup destination after its block has been recovered. */
    public static void clearCleanupTarget(BlockPos position) {
        if (currentTarget == null && PROCESS.targetEquals(position)) {
            PROCESS.setTarget(null);
        }
    }

    /** Returns whether tree-aware forestry currently owns a harvesting task. */
    public static boolean isRunning() {
        return running;
    }

    /** Returns whether forestry needs an inventory dump before harvesting can continue. */
    public static boolean isPausedForInventorySpace() {
        return running && inventorySpacePausePending;
    }

    /** Checks whether the retained tree task can accept more log drops after junk cleanup. */
    public static boolean hasInventorySpaceForPausedForestry(Minecraft minecraft) {
        return running && inventorySpacePausePending && minecraft != null
            && minecraft.player != null && hasInventorySpace(minecraft);
    }

    /** Releases Baritone's tree process while preserving the current tree and drop-recovery state. */
    public static void pauseForInventoryDump() {
        if (!running || inventoryDumpPausePending) return;

        Minecraft minecraft = Minecraft.getInstance();
        stopDestroying(minecraft);
        PROCESS.deactivate();
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // The task state is retained and re-armed after the dump completes.
        }
        inventorySpacePausePending = false;
        inventoryDumpPausePending = true;
        status = "Forestry paused for inventory dump.";
    }

    /** Returns the current tree-harvesting status. */
    public static String getStatus() {
        return status;
    }

    /** Returns the current tree or exact log target for the settings overview. */
    public static String getActiveTarget() {
        return running ? activeTarget : "";
    }

    private static boolean selectNextTree(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null || allowedLogTypeSet.isEmpty()) {
            resetTreeScan();
            return false;
        }

        if (!scanInProgress) {
            beginTreeScan(minecraft);
        } else if (scanLevel != minecraft.level) {
            resetTreeScan();
            beginTreeScan(minecraft);
        }

        Set<Block> allowedLogSet = allowedLogTypeSet;
        BlockPos.MutableBlockPos scanPosition = new BlockPos.MutableBlockPos();
        int width = SEARCH_HORIZONTAL_RADIUS * 2 + 1;
        int columnCount = width * width;
        int budget = SCAN_BLOCK_BUDGET_PER_TICK;

        while (scanColumn < columnCount && budget > 0) {
            int x = scanOrigin.getX() - SEARCH_HORIZONTAL_RADIUS + scanColumn / width;
            int z = scanOrigin.getZ() - SEARCH_HORIZONTAL_RADIUS + scanColumn % width;
            if (scanY == scanMinY) {
                scanPosition.set(x, scanMinY, z);
                if (!minecraft.level.hasChunkAt(scanPosition)) {
                    scanColumn++;
                    continue;
                }
            }

            while (scanY <= scanMaxY && budget > 0) {
                scanPosition.set(x, scanY, z);
                BlockState state = minecraft.level.getBlockState(scanPosition);
                // Keep all nearby log types so unselected trunks can be recognized
                // as support for a shared canopy during drop recovery.
                if (state.is(BlockTags.LOGS)) {
                    scanCandidates.add(scanPosition.immutable());
                }
                scanY++;
                budget--;
            }

            if (scanY > scanMaxY) {
                scanColumn++;
                scanY = scanMinY;
            }
        }

        if (scanColumn < columnCount) {
            scanInProgress = true;
            return false;
        }

        scanInProgress = false;
        scanOrigin = null;
        scanLevel = null;
        scanCandidates.sort(Comparator.comparingDouble(position -> position.distToCenterSqr(minecraft.player.position())));
        Set<BlockPos> visited = new HashSet<>();
        for (BlockPos candidate : scanCandidates) {
            if (visited.contains(candidate)
                || !allowedLogSet.contains(minecraft.level.getBlockState(candidate).getBlock())) {
                continue;
            }
            List<BlockPos> cluster = collectConnectedLogs(minecraft, candidate, allowedLogSet, visited);
            if (cluster.isEmpty() || cluster.size() > MAX_TREE_LOGS) {
                continue;
            }

            boolean hasLeaves = hasNaturalLeaves(minecraft, cluster);
            if (!hasLeaves && !isLeaflessLogCluster(minecraft, cluster)) {
                continue;
            }

            BlockPos base = cluster.stream().min(Comparator.comparingInt(BlockPos::getY)).orElse(candidate);
            if (completedBases.contains(base)) {
                continue;
            }

            Block logType = minecraft.level.getBlockState(base).getBlock();
            // Chop the closest log first instead of forcing the player to start at the
            // lowest log even when another exposed trunk section is already reachable.
            cluster.sort(Comparator
                .comparingDouble((BlockPos position) -> position.distToCenterSqr(minecraft.player.position()))
                .thenComparingInt(BlockPos::getY));
            if (exploring) {
                stopExploration(minecraft);
            }
            BaritoneSettingsGuard.applyForestryHarvestingMode();
            currentTree = List.copyOf(cluster);
            currentTreeHasSharedCanopy = hasNearbyUnharvestedLeafSupportingLogs(minecraft, currentTree, scanCandidates);
            currentIndex = 0;
            currentBase = base;
            currentLogType = logType;
            // Leafless fallen logs are debris, not a live tree to replant.
            currentSapling = hasLeaves ? resolveSapling(logType) : null;
            currentTarget = currentTree.get(0);
            activeTarget = BuiltInRegistries.BLOCK.getKey(logType).toString() + " tree (" + currentTree.size() + " logs)";
            resetPathProgress();
            replantWaitTicks = 0;
            replantAttempted = false;
            PROCESS.setTarget(currentTarget);
            PROCESS.activate();
            scanCandidates.clear();
            return true;
        }
        scanCandidates.clear();
        return false;
    }

    private static void beginTreeScan(Minecraft minecraft) {
        if (exploring) {
            stopExploration(minecraft);
        }
        scanLevel = minecraft.level;
        scanOrigin = minecraft.player.blockPosition().immutable();
        scanMinY = Math.max(minecraft.level.getMinY(), scanOrigin.getY() - SEARCH_BELOW);
        scanMaxY = Math.min(minecraft.level.getMaxY() - 1, scanOrigin.getY() + SEARCH_ABOVE);
        scanColumn = 0;
        scanY = scanMinY;
        scanCandidates.clear();
        scanInProgress = true;
    }

    private static void resetTreeScan() {
        scanLevel = null;
        scanOrigin = null;
        scanMinY = 0;
        scanMaxY = -1;
        scanColumn = 0;
        scanY = 0;
        scanInProgress = false;
        scanCandidates.clear();
    }

    private static List<BlockPos> collectConnectedLogs(Minecraft minecraft, BlockPos seed, Set<Block> allowedLogs, Set<BlockPos> visited) {
        List<BlockPos> cluster = new ArrayList<>();
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        pending.add(seed);
        visited.add(seed);

        while (!pending.isEmpty() && cluster.size() <= MAX_TREE_LOGS) {
            BlockPos current = pending.removeFirst();
            cluster.add(current);
            for (BlockPos offset : LOG_NEIGHBORS) {
                neighbor.set(
                    current.getX() + offset.getX(),
                    current.getY() + offset.getY(),
                    current.getZ() + offset.getZ()
                );
                if (visited.contains(neighbor) || !minecraft.level.hasChunkAt(neighbor)) {
                    continue;
                }
                BlockState state = minecraft.level.getBlockState(neighbor);
                if (state.is(BlockTags.LOGS) && allowedLogs.contains(state.getBlock())) {
                    BlockPos immutableNeighbor = neighbor.immutable();
                    visited.add(immutableNeighbor);
                    pending.addLast(immutableNeighbor);
                }
            }
        }
        return cluster;
    }

    private static boolean hasNaturalLeaves(Minecraft minecraft, List<BlockPos> logs) {
        for (BlockPos log : logs) {
            if (hasNaturalLeavesNearLog(minecraft, log)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Detects another living trunk inside the selected tree's canopy area.
     * Leaves supported by that trunk cannot decay until its logs are harvested.
     */
    private static boolean hasNearbyUnharvestedLeafSupportingLogs(
        Minecraft minecraft,
        List<BlockPos> harvestedLogs,
        List<BlockPos> scannedLogs
    ) {
        if (minecraft == null || minecraft.level == null || harvestedLogs.isEmpty() || scannedLogs.isEmpty()) {
            return false;
        }

        Set<BlockPos> harvested = new HashSet<>(harvestedLogs);
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos log : harvestedLogs) {
            minX = Math.min(minX, log.getX() - 8);
            minY = Math.min(minY, log.getY() - 8);
            minZ = Math.min(minZ, log.getZ() - 8);
            maxX = Math.max(maxX, log.getX() + 8);
            maxY = Math.max(maxY, log.getY() + 8);
            maxZ = Math.max(maxZ, log.getZ() + 8);
        }

        for (BlockPos candidate : scannedLogs) {
            if (harvested.contains(candidate)
                || candidate.getX() < minX || candidate.getX() > maxX
                || candidate.getY() < minY || candidate.getY() > maxY
                || candidate.getZ() < minZ || candidate.getZ() > maxZ) {
                continue;
            }

            if (hasNaturalLeavesNearLog(minecraft, candidate)) {
                return true;
            }
        }

        return false;
    }

    private static boolean hasNaturalLeavesNearLog(Minecraft minecraft, BlockPos log) {
        BlockPos.MutableBlockPos nearby = new BlockPos.MutableBlockPos();
        for (int x = -3; x <= 3; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -3; z <= 3; z++) {
                    nearby.set(log.getX() + x, log.getY() + y, log.getZ() + z);
                    if (minecraft.level.hasChunkAt(nearby)
                        && minecraft.level.getBlockState(nearby).is(BlockTags.LEAVES)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Accepts fallen logs and logs with nearby mushrooms even after their leaves are gone. */
    private static boolean isLeaflessLogCluster(Minecraft minecraft, List<BlockPos> logs) {
        // Require both a fallen-log orientation and nearby fungi so ordinary horizontal
        // player-built beams are not mistaken for leafless trees.
        return hasHorizontalLog(minecraft, logs) && hasNearbyMushrooms(minecraft, logs);
    }

    private static boolean hasHorizontalLog(Minecraft minecraft, List<BlockPos> logs) {
        for (BlockPos log : logs) {
            BlockState state = minecraft.level.getBlockState(log);
            if (state.hasProperty(RotatedPillarBlock.AXIS)
                && state.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNearbyMushrooms(Minecraft minecraft, List<BlockPos> logs) {
        BlockPos.MutableBlockPos nearby = new BlockPos.MutableBlockPos();
        for (BlockPos log : logs) {
            for (int x = -2; x <= 2; x++) {
                for (int y = -2; y <= 2; y++) {
                    for (int z = -2; z <= 2; z++) {
                        nearby.set(log.getX() + x, log.getY() + y, log.getZ() + z);
                        if (!minecraft.level.hasChunkAt(nearby)) {
                            continue;
                        }

                        String path = BuiltInRegistries.BLOCK.getKey(minecraft.level.getBlockState(nearby).getBlock()).getPath();
                        if (path.contains("mushroom") || path.contains("fungus")) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static void advanceTarget(Minecraft minecraft) {
        currentIndex++;
        resetPathProgress();
        if (currentIndex < currentTree.size()) {
            currentTarget = currentTree.get(currentIndex);
            PROCESS.setTarget(currentTarget);
            return;
        }

        currentTarget = null;
        PROCESS.setTarget(null);
        beginDropRecovery(minecraft);
    }

    private static boolean tryReplant(Minecraft minecraft) {
        if (currentBase == null || currentSapling == null || minecraft.gameMode == null) return true;

        BlockPos saplingPosition = currentBase;
        if (minecraft.level.getBlockState(saplingPosition).is(currentSapling)) return true;
        if (replantAttempted) return replantWaitTicks >= 40;

        BlockPos soilPosition = saplingPosition.below();
        BlockState saplingState = currentSapling.defaultBlockState();
        if (!minecraft.level.getBlockState(saplingPosition).isAir()
            || !minecraft.level.getBlockState(soilPosition).isSolid()
            || !saplingState.canSurvive(minecraft.level, saplingPosition)) return true;

        int saplingSlot = findSaplingSlot(minecraft, currentSapling);
        if (saplingSlot < 0) {
            status = "Tree harvested. No matching sapling is available in the inventory.";
            return true;
        }

        if (minecraft.player.distanceToSqr(Vec3.atCenterOf(soilPosition)) > 25.0D) {
            PROCESS.setTarget(saplingPosition);
            return false;
        }

        BlockInteractionGuard.TargetHit saplingHit = BlockInteractionGuard.findVisibleHit(minecraft, soilPosition, Direction.UP);
        if (saplingHit == null) {
            PROCESS.setTarget(saplingPosition);
            status = "Tree harvested. Moving to a side with a visible, reachable soil face to replant.";
            return false;
        }

        net.minecraft.client.player.LocalPlayer player = minecraft.player;
        int originalSelectedSlot = player.getInventory().getSelectedSlot();
        int interactionSlot = saplingSlot;
        boolean borrowedSlot = saplingSlot >= 9;
        ItemStack displaced = ItemStack.EMPTY;
        if (borrowedSlot) {
            if (!(player.containerMenu instanceof InventoryMenu)) return false;
            interactionSlot = HotbarSlotPolicy.reserveEmptySlot(player, "forestry-sapling");
            if (interactionSlot < 0) {
                status = "Tree harvested. Replant waiting for an empty hotbar slot; existing items were preserved.";
                return false;
            }

            displaced = player.getInventory().getItem(interactionSlot).copy();
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId, saplingSlot, interactionSlot, ContainerInput.SWAP, player);
            ItemStack equippedSapling = player.getInventory().getItem(interactionSlot);
            if (!equippedSapling.is(currentSapling.asItem())) {
                HotbarSlotPolicy.release("forestry-sapling");
                status = "Could not safely move the sapling into an empty hotbar slot.";
                return false;
            }
        }

        net.minecraft.world.InteractionResult result;
        try {
            player.getInventory().setSelectedSlot(interactionSlot);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, saplingHit.aimPoint());
            result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, saplingHit.hit());
        } finally {
            if (borrowedSlot) {
                ItemStack currentSource = player.getInventory().getItem(saplingSlot);
                ItemStack currentHotbar = player.getInventory().getItem(interactionSlot);
                if (ItemStackSnapshotMatcher.matches(currentSource, displaced)
                    && (currentHotbar.isEmpty() || currentHotbar.is(currentSapling.asItem()))) {
                    minecraft.gameMode.handleContainerInput(
                        player.inventoryMenu.containerId, saplingSlot, interactionSlot, ContainerInput.SWAP, player);
                } else {
                    status = "Sapling inventory changed during replanting; preserving the current items.";
                }
                if (player.getInventory().getSelectedSlot() == interactionSlot) {
                    player.getInventory().setSelectedSlot(originalSelectedSlot);
                }
                HotbarSlotPolicy.release("forestry-sapling");
            } else if (player.getInventory().getSelectedSlot() == interactionSlot) {
                player.getInventory().setSelectedSlot(originalSelectedSlot);
            }
        }

        replantAttempted = true;
        replantWaitTicks = 0;
        PROCESS.setTarget(null);
        status = result.consumesAction()
            ? "Replanting the harvested tree"
            : "Sapling placement was rejected; skipping this tree";
        return false;
    }

    /** Starts a bounded pickup pass around the harvested tree while its leaves decay. */
    private static void beginDropRecovery(Minecraft minecraft) {
        resetDropRecovery();
        if (currentTree.isEmpty() || minecraft == null || minecraft.level == null) {
            return;
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos log : currentTree) {
            minX = Math.min(minX, log.getX());
            minY = Math.min(minY, log.getY());
            minZ = Math.min(minZ, log.getZ());
            maxX = Math.max(maxX, log.getX());
            maxY = Math.max(maxY, log.getY());
            maxZ = Math.max(maxZ, log.getZ());
        }

        // Include the canopy around the trunk so falling leaf drops remain in scope.
        dropSearchArea = new AABB(minX, minY, minZ, maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D)
            .inflate(8.0D, 8.0D, 8.0D);
        collectingDrops = true;
        // Shared leaves cannot decay while another trunk still supports them. Move
        // on to that trunk instead of waiting for drops that cannot spawn yet.
        dropSettleTicks = currentTreeHasSharedCanopy ? 0 : DROP_SETTLE_TICKS;
        dropEmptyTicks = 0;
        dropTargetWaitTicks = 0;
        dropScanTicks = 0;
        dropElapsedTicks = 0;
        dropPathFailureCount = 0;
        currentDropTarget = null;
        ignoredDropEntityIds.clear();
        PROCESS.setTarget(null);
        status = currentTreeHasSharedCanopy
            ? "Tree harvested. Shared leaves are still supported by another trunk; moving on to it."
            : "Tree harvested. Waiting for leaves to decay and drops to spawn.";
    }

    /** Collects matching tree drops before scaffold recovery and sapling replanting. */
    private static boolean tickDropRecovery(Minecraft minecraft) {
        if (!collectingDrops) {
            return false;
        }
        if (minecraft == null || minecraft.player == null || minecraft.level == null || dropSearchArea == null) {
            finishDropRecovery();
            return false;
        }

        if (++dropElapsedTicks >= DROP_PICKUP_MAX_TICKS) {
            finishDropRecovery();
            status = "Forestry: drop collection timed out; continuing tree cleanup.";
            return false;
        }

        if (dropSettleTicks > 0) {
            dropSettleTicks--;
            status = "Forestry: waiting for leaves to decay (" + dropSettleTicks + " ticks).";
            return true;
        }

        if (currentDropTarget != null) {
            ItemStack stack = currentDropTarget.getItem();
            if (!currentDropTarget.isAlive() || stack.isEmpty()) {
                currentDropTarget = null;
                dropTargetWaitTicks = 0;
                dropPathFailureCount = 0;
                PROCESS.setTarget(null);
            } else {
                if (!hasDropInventorySpace(minecraft, stack)) {
                    ignoredDropEntityIds.add(currentDropTarget.getId());
                    currentDropTarget = null;
                    PROCESS.setTarget(null);
                    status = "Forestry: inventory has no room for " + stack.getHoverName().getString() + ".";
                    return true;
                }

                if (minecraft.player.getBoundingBox().inflate(DROP_PICKUP_MARGIN)
                    .intersects(currentDropTarget.getBoundingBox())) {
                    PROCESS.setTarget(null);
                    if (++dropTargetWaitTicks >= DROP_TARGET_WAIT_TICKS) {
                        ignoredDropEntityIds.add(currentDropTarget.getId());
                        currentDropTarget = null;
                        dropTargetWaitTicks = 0;
                        status = "Forestry: a tree drop did not register; moving to the next item.";
                    } else {
                        status = "Forestry: waiting for " + stack.getHoverName().getString() + " to be picked up.";
                    }
                    return true;
                }

                BlockPos targetPosition = currentDropTarget.blockPosition();
                if (!PROCESS.isPickupTarget() || !PROCESS.targetEquals(targetPosition)) {
                    PROCESS.setPickupTarget(targetPosition);
                    dropPathFailureCount = 0;
                }
                if (PROCESS.consumePathFailure(targetPosition)) {
                    if (++dropPathFailureCount >= MAX_PATH_REPLANS) {
                        ignoredDropEntityIds.add(currentDropTarget.getId());
                        currentDropTarget = null;
                        PROCESS.setTarget(null);
                        status = "Forestry: skipping an unreachable tree drop.";
                    } else {
                        PROCESS.setPickupTarget(targetPosition);
                        status = "Forestry: retrying the route to a tree drop.";
                    }
                    return true;
                }

                dropEmptyTicks = 0;
                status = "Forestry: collecting " + stack.getHoverName().getString() + ".";
                return true;
            }
        }

        if (dropScanTicks > 0) {
            dropScanTicks--;
            return true;
        }
        dropScanTicks = DROP_SCAN_INTERVAL_TICKS;

        ItemEntity nextDrop = findNearestForestryDrop(minecraft);
        if (nextDrop == null) {
            PROCESS.setTarget(null);
            int emptyWaitLimit = currentTreeHasSharedCanopy
                ? SHARED_CANOPY_EMPTY_WAIT_TICKS
                : DROP_EMPTY_WAIT_TICKS;
            if (++dropEmptyTicks >= emptyWaitLimit) {
                finishDropRecovery();
                return false;
            }

            status = currentTreeHasSharedCanopy
                ? "Forestry: nearby trunks still support shared leaves; moving to the next tree."
                : "Forestry: waiting for remaining leaf drops.";
            return true;
        }

        currentDropTarget = nextDrop;
        dropTargetWaitTicks = 0;
        dropPathFailureCount = 0;
        PROCESS.setPickupTarget(nextDrop.blockPosition());
        status = "Forestry: collecting " + nextDrop.getItem().getHoverName().getString() + ".";
        return true;
    }

    /** Finds the nearest eligible item inside the current tree's bounded drop area. */
    private static ItemEntity findNearestForestryDrop(Minecraft minecraft) {
        return minecraft.level.getEntitiesOfClass(
            ItemEntity.class,
            dropSearchArea,
            entity -> entity.isAlive()
                && !entity.getItem().isEmpty()
                && !ignoredDropEntityIds.contains(entity.getId())
                && isForestryDrop(entity.getItem())
        ).stream()
            .min(Comparator.comparingDouble(minecraft.player::distanceToSqr))
            .orElse(null);
    }

    /** Includes the tree's logs, matching saplings, sticks, apples, and other vanilla sapling variants. */
    private static boolean isForestryDrop(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }

        if (stack.is(Items.STICK) || stack.is(Items.APPLE)
            || (currentLogType != null && stack.is(currentLogType.asItem()))
            || (currentSapling != null && stack.is(currentSapling.asItem()))) {
            return true;
        }

        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return itemPath.endsWith("_sapling")
            || itemPath.endsWith("_propagule")
            || itemPath.endsWith("_fungus");
    }

    /** Avoids pathing to a drop that cannot fit in any player inventory slot. */
    private static boolean hasDropInventorySpace(Minecraft minecraft, ItemStack targetStack) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack inventoryStack = minecraft.player.getInventory().getItem(slot);
            if (inventoryStack.isEmpty()
                || (ItemStack.isSameItemSameComponents(inventoryStack, targetStack)
                    && inventoryStack.getCount() < inventoryStack.getMaxStackSize())) {
                return true;
            }
        }

        return false;
    }

    private static void finishDropRecovery() {
        collectingDrops = false;
        dropSearchArea = null;
        currentDropTarget = null;
        dropSettleTicks = 0;
        dropEmptyTicks = 0;
        dropTargetWaitTicks = 0;
        dropScanTicks = 0;
        dropElapsedTicks = 0;
        dropPathFailureCount = 0;
        ignoredDropEntityIds.clear();
        PROCESS.setTarget(null);
    }

    private static void resetDropRecovery() {
        finishDropRecovery();
    }

    private static boolean isBaritoneBreaking() {
        try {
            return BaritoneAPI.getProvider().getPrimaryBaritone()
                .getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Checks whether the current log can be hit from the player's current position
     * without changing the camera or waiting for Baritone pathing.
     */
    private static boolean hasDirectChopAccess(Minecraft minecraft) {
        if (minecraft.gameMode == null || currentTarget == null || !isTargetLog(minecraft, currentTarget)) {
            return false;
        }

        Vec3 targetCenter = Vec3.atCenterOf(currentTarget);
        if (minecraft.player.position().distanceToSqr(targetCenter) > 25.0D) {
            return false;
        }

        return BlockInteractionGuard.findVisibleHit(minecraft, currentTarget) != null;
    }

    /** Starts or resumes chunk exploration while keeping the overall search bounded. */
    private static void beginExploration(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null || scanInProgress) return;

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IExploreProcess exploreProcess = baritone.getExploreProcess();
            if (!exploreProcess.isActive()) {
                BlockPos center = minecraft.player.blockPosition();
                exploreProcess.explore(center.getX(), center.getZ());
            }

            exploring = exploreProcess.isActive();
            PROCESS.deactivate();
            BaritoneSettingsGuard.applyForestryExplorationMode();
            status = getExplorationStatus(minecraft);
        } catch (RuntimeException exception) {
            stopInternal(true);
            status = "Forestry could not start forest exploration: " + message(exception);
        }
    }

    /** Releases Baritone's exploration process before the dedicated tree process takes control. */
    private static void stopExploration(Minecraft minecraft) {
        if (!exploring) return;

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IExploreProcess exploreProcess = baritone.getExploreProcess();
            if (exploreProcess.isActive()) {
                exploreProcess.onLostControl();
            }
            if (exploring && (baritone.getPathingBehavior().hasPath()
                || baritone.getPathingBehavior().getInProgress().isPresent())) {
                baritone.getPathingBehavior().cancelEverything();
            }
        } catch (RuntimeException ignored) {
            // Baritone can be unavailable during a disconnect or client shutdown.
        } finally {
            exploring = false;
        }
    }

    private static boolean hasReachedExplorationLimit(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || explorationOrigin == null) return true;

        double radius = Math.max(1024, ClientConfig.forestryExploreRadius);
        double deltaX = minecraft.player.getX() - explorationOrigin.getX();
        double deltaZ = minecraft.player.getZ() - explorationOrigin.getZ();
        return deltaX * deltaX + deltaZ * deltaZ >= radius * radius;
    }

    private static String getExplorationStatus(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || explorationOrigin == null) {
            return "Forestry: exploring for a forest.";
        }

        double deltaX = minecraft.player.getX() - explorationOrigin.getX();
        double deltaZ = minecraft.player.getZ() - explorationOrigin.getZ();
        double distance = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
        int radius = Math.max(1024, ClientConfig.forestryExploreRadius);
        return String.format(
            Locale.ROOT,
            "Forestry: exploring for trees | %,d / %,d blocks (%.1f / %.1f miles)",
            Math.round(distance),
            radius,
            distance / 1609.344D,
            radius / 1609.344D
        );
    }

    private static boolean tryChopTarget(Minecraft minecraft) {
        if (minecraft.gameMode == null || currentTarget == null || !isTargetLog(minecraft, currentTarget)) {
            stopDestroying(minecraft);
            return false;
        }

        if (minecraft.player.position().distanceToSqr(Vec3.atCenterOf(currentTarget)) > 25.0D) {
            stopDestroying(minecraft);
            return false;
        }

        if (AutoToolSwitcher.switchForForestry(minecraft.player, minecraft.level, currentTarget)) {
            stopDestroying(minecraft);
            return false;
        }

        BlockInteractionGuard.TargetHit aim = BlockInteractionGuard.findVisibleHit(minecraft, currentTarget);
        if (aim == null) {
            stopDestroying(minecraft);
            return false;
        }

        // Use the nearest exposed face inside the player's actual block reach.
        minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, aim.aimPoint());

        Direction face = aim.hit().getDirection();
        if (!currentTarget.equals(destroyingTarget) || destroyingFace != face) {
            stopDestroying(minecraft);
            if (!minecraft.gameMode.startDestroyBlock(currentTarget, face)) {
                return false;
            }

            destroyingTarget = currentTarget.immutable();
            destroyingFace = face;
        } else {
            minecraft.gameMode.continueDestroyBlock(destroyingTarget, destroyingFace);
        }

        return true;
    }

    private static void stopDestroying(Minecraft minecraft) {
        if (destroyingTarget == null) return;

        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.stopDestroyBlock();
        }

        destroyingTarget = null;
        destroyingFace = null;
    }

    private static void resetPathProgress() {
        pathStallTicks = 0;
        pathCalculationTicks = 0;
        pathReplanCount = 0;
        lastProgressPosition = null;
        lastTargetDistanceSquared = Double.MAX_VALUE;
    }

    private static void finishCurrentTree(Minecraft minecraft) {
        boolean replantExpected = currentSapling != null;
        boolean replanted = currentBase != null && replantExpected
            && minecraft.level.getBlockState(currentBase).is(currentSapling);
        if (currentBase != null) {
            while (completedBases.size() >= MAX_COMPLETED_TREES) {
                completedBases.remove(completedBases.iterator().next());
            }
            completedBases.add(currentBase);
        }
        currentTree = List.of();
        currentTreeHasSharedCanopy = false;
        currentIndex = 0;
        currentBase = null;
        currentLogType = null;
        currentSapling = null;
        currentTarget = null;
        activeTarget = "";
        replantWaitTicks = 0;
        replantAttempted = false;
        resetDropRecovery();
        PROCESS.setTarget(null);
        rescanTicks = 0;
        status = !replantExpected
            ? "Tree harvested. Searching for the next nearby tree."
            : replanted
                ? "Tree harvested and replanted. Searching for the next nearby tree."
                : "Tree harvested. Replant skipped because the sapling could not be placed safely.";
    }

    private static Block resolveSapling(Block logBlock) {
        String path = BuiltInRegistries.BLOCK.getKey(logBlock).getPath();
        if (path.startsWith("stripped_")) {
            path = path.substring("stripped_".length());
        }
        for (String suffix : new String[] { "_log", "_wood", "_stem", "_hyphae" }) {
            if (path.endsWith(suffix)) {
                path = path.substring(0, path.length() - suffix.length());
                break;
            }
        }
        String itemName = switch (path) {
            case "crimson" -> "crimson_fungus";
            case "warped" -> "warped_fungus";
            case "mangrove" -> "mangrove_propagule";
            default -> path + "_sapling";
        };
        try {
            return BuiltInRegistries.BLOCK.getOptional(Identifier.parse("minecraft:" + itemName)).orElse(null);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static int findSaplingSlot(Minecraft minecraft, Block sapling) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(sapling.asItem())) {
                return slot;
            }
        }
        return -1;
    }

    private static int countAllowedLogs(Minecraft minecraft, List<Block> allowedLogs) {
        if (minecraft.player == null) {
            return 0;
        }
        Set<Block> allowed = Set.copyOf(allowedLogs);
        int count = 0;
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && allowed.contains(Block.byItem(stack.getItem()))) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static boolean hasInventorySpace(Minecraft minecraft) {
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()
                || (allowedLogTypeSet.contains(Block.byItem(stack.getItem()))
                    && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTargetLog(Minecraft minecraft, BlockPos position) {
        if (!minecraft.level.hasChunkAt(position)) {
            return false;
        }
        BlockState state = minecraft.level.getBlockState(position);
        return state.is(BlockTags.LOGS) && allowedLogTypeSet.contains(state.getBlock());
    }

        private static void stopInternal(boolean cancelPathing) {
        InventorySellController.stop(Minecraft.getInstance());
        stopExploration(Minecraft.getInstance());
        running = false;
        inventorySpacePausePending = false;
        inventoryDumpPausePending = false;
        PROCESS.deactivate();
        if (cancelPathing) {
            try {
                IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
                baritone.getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Baritone may already be shutting down.
            }
            BaritoneSettingsGuard.restore();
        }
        currentTree = List.of();
        currentTreeHasSharedCanopy = false;
        currentIndex = 0;
        currentBase = null;
        currentLogType = null;
        allowedLogTypes = List.of();
        allowedLogTypeSet = Set.of();
        currentSapling = null;
        currentTarget = null;
        activeTarget = "";
        stopDestroying(Minecraft.getInstance());
        startingDropCount = 0;
        lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
        requestedDrops = 0;
        resetPathProgress();
        replantWaitTicks = 0;
        replantAttempted = false;
        resetDropRecovery();
        finishingAfterCleanup = false;
        rescanTicks = 0;
        exploring = false;
        explorationOrigin = null;
        resetTreeScan();
        completedBases.clear();
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static String message(RuntimeException exception) {
        String value = exception.getMessage();
        return value == null || value.isBlank() ? exception.getClass().getSimpleName() : value;
    }

    private static final class TreeProcess implements IBaritoneProcess {
        private BlockPos target;
        private BlockPos failedTarget;
        private boolean active;
        private boolean pickupTarget;

        private void activate() {
            active = true;
        }

        private void deactivate() {
            active = false;
            target = null;
            failedTarget = null;
            pickupTarget = false;
        }

        private void setTarget(BlockPos position) {
            setTarget(position, false);
        }

        private void setPickupTarget(BlockPos position) {
            setTarget(position, true);
        }

        private void setTarget(BlockPos position, boolean pickup) {
            if (target == null || !target.equals(position) || pickupTarget != pickup) {
                failedTarget = null;
            }
            target = position == null ? null : position.immutable();
            pickupTarget = position != null && pickup;
        }

        private boolean consumePathFailure(BlockPos expectedTarget) {
            if (failedTarget == null || !failedTarget.equals(expectedTarget)) return false;

            failedTarget = null;
            return true;
        }

        private boolean targetEquals(BlockPos position) {
            return target != null && target.equals(position);
        }

        private boolean isPickupTarget() {
            return pickupTarget;
        }

        @Override
        public boolean isActive() {
            return active && target != null;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            if (calcFailed && target != null) failedTarget = target.immutable();
            return new PathingCommand(
                target == null ? null : new GoalNear(target, pickupTarget ? 0 : 1),
                PathingCommandType.REVALIDATE_GOAL_AND_PATH
            );
        }

        @Override
        public boolean isTemporary() {
            return false;
        }

        @Override
        public void onLostControl() {
            // Baritone asserts that a process is inactive after losing control.
            // Keep the target, but let the controller re-arm it on its next tick.
            active = false;
        }

        @Override
        public double priority() {
            return 1.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft tree harvesting";
        }
    }
}
