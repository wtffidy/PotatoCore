package com.tato.potatocraft.fabric.client;


import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;

import com.tato.potatocraft.fabric.client.gathering.TreeHarvestController;
import com.tato.potatocraft.fabric.client.gathering.FarmPickupFilterController;
import com.tato.potatocraft.fabric.client.gathering.ClientHarvestCompatibility;
import com.tato.potatocraft.fabric.client.gathering.GatheringInventoryCleanup;
import com.tato.potatocraft.fabric.client.inventory.NearbyLootController;
import com.tato.potatocraft.fabric.client.inventory.ItemPickupFilterController;

import com.tato.potatocraft.fabric.client.gathering.ResourceTargetSelector;

import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.inventory.InventorySellController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IFarmProcess;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Runs autonomous mining, forestry, and crop farming through Baritone. */
public final class AutonomousGatheringController {
    private enum ActiveProcess {
        NONE,
        MINE,
        FARM
    }

    private static String status = "Idle";
    private static String activeTarget = "";
    private static boolean running;
    private static ActiveProcess activeProcess = ActiveProcess.NONE;
    private static BlockOptionalMetaLookup activeMiningLookup;
    private static int activeQuantity;
    private static int activeStartingCount;
    private static String activeTaskName = "";
    private static boolean farmSettingsCaptured;
    private static boolean previousReplantCrops;
    private static boolean previousReplantNetherWart;
    private static boolean lastTaskWasTree;
    private static int activeGatheredBeforeDump;
    private static boolean inventoryDumpResumePending;
    private static boolean inventorySpacePausePending;
    private static boolean inventoryDumpPickupPending;
    private static boolean inventoryDumpPickupAttempted;
    private static int inventoryDumpPickupTicks;
    private static int inventoryDumpPickupEmptyTicks;
    private static final int INVENTORY_DUMP_PICKUP_MAX_TICKS = 160;
    private static final int INVENTORY_DUMP_PICKUP_EMPTY_TICKS = 10;
    private static BlockPos activeFarmCenter;
    private static long lastClaimDenialCount;
    private enum DeathResumeProcess {
        NONE,
        MINE,
        FARM,
        FORESTRY
    }

    private static DeathResumeProcess deathResumeProcess = DeathResumeProcess.NONE;
    private static String deathResumeSelector = "";
    private static int deathResumeQuantity;

    private AutonomousGatheringController() {
    }

    public static boolean startMining(Minecraft minecraft) {
        lastTaskWasTree = false;
        if (running && activeProcess == ActiveProcess.MINE && inventoryDumpResumePending) {
            status = "Mining is paused for an inventory dump and will resume automatically when it finishes.";
            return true;
        }
        if (running && activeProcess == ActiveProcess.MINE && inventorySpacePausePending) {
            return resumeAfterInventorySpaceAvailable();
        }
        return start(minecraft, ClientConfig.miningSelector, ClientConfig.miningQuantity, "Mining", false);
    }

    public static boolean startForestry(Minecraft minecraft) {
        String selector = ClientConfig.forestrySelector;
        if (selector == null || selector.isBlank() || selector.trim().equals("*") || selector.trim().equalsIgnoreCase("any")) {
            selector = "#minecraft:logs";
        } else {
            selector = selector.trim();
        }

        List<Block> logs = ResourceTargetSelector.resolve(selector).stream()
            .filter(block -> block.defaultBlockState().is(BlockTags.LOGS))
            .toList();
        BaritoneFeatureController.stop();
        stop();
        lastTaskWasTree = true;
        return TreeHarvestController.start(minecraft, selector, ClientConfig.forestryQuantity, logs);
    }

    public static boolean startCropFarming(Minecraft minecraft) {
        lastTaskWasTree = false;
        if (minecraft.player == null || minecraft.level == null) {
            status = "Join a world first";
            return false;
        }

        BaritoneFeatureController.stop();
        stop();

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IFarmProcess farmProcess = baritone.getFarmProcess();

            previousReplantCrops = BaritoneAPI.getSettings().replantCrops.value;
            previousReplantNetherWart = BaritoneAPI.getSettings().replantNetherWart.value;
            farmSettingsCaptured = true;

            BaritoneSettingsGuard.applyFarmProfile(!ClientConfig.miningPrecisionMode, ClientConfig.farmAutoRefillEnabled);
            BaritoneAPI.getSettings().replantCrops.value = ClientConfig.farmReplantCrops;
            BaritoneAPI.getSettings().replantNetherWart.value = ClientConfig.farmReplantNetherWart;

            activeFarmCenter = minecraft.player.blockPosition();
            farmProcess.farm(ClientConfig.farmRange, activeFarmCenter);
            if (!farmProcess.isActive()) {
                restoreFarmSettings();
                BaritoneSettingsGuard.restore();
                activeProcess = ActiveProcess.NONE;
                activeFarmCenter = null;
                status = "Baritone rejected crop-farming startup. Check farm range and nearby mature crops.";
                running = false;
                return false;
            }
            activeProcess = ActiveProcess.FARM;
            activeMiningLookup = null;
            activeQuantity = 0;
            activeGatheredBeforeDump = 0;
            inventoryDumpResumePending = false;
            activeTaskName = "Crop farming";
            activeTarget = "Mature crops";
            status = "Crop farming running" + ClientHarvestCompatibility.getFarmStatusSuffix()
                + (ClientHarvestCompatibility.isLoaded()
                    ? " | PotatoCraft keeps Baritone's native crop replanting enabled."
                    : "");
            running = true;
            return true;
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            restoreFarmSettings();
            BaritoneSettingsGuard.restore();
            activeProcess = ActiveProcess.NONE;
            activeMiningLookup = null;
            activeTarget = "";
            status = "Could not start crop farming: " + exception.getMessage();
            running = false;
            return false;
        }
    }

    private static boolean start(Minecraft minecraft, String selector, int quantity, String taskName, boolean forestry) {
        List<Block> targets = forestry
            ? ResourceTargetSelector.resolve(selector)
            : ResourceTargetSelector.resolveMining(selector, minecraft == null ? null : minecraft.level);
        return start(minecraft, selector, quantity, taskName, targets, forestry);
    }

    private static boolean start(Minecraft minecraft, String selector, int quantity, String taskName, List<Block> targets, boolean forestry) {
        lastTaskWasTree = false;
        if (minecraft.player == null || minecraft.level == null) {
            status = "Join a world first";
            return false;
        }

        if (targets.isEmpty()) {
            BaritoneFeatureController.stop();
            stop();
            status = "No blocks match: " + selector;
            return false;
        }

        BaritoneFeatureController.stop();
        stop();

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (forestry) {
                BaritoneSettingsGuard.applyForestryProfile(!ClientConfig.miningPrecisionMode);
            } else {
                BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
            }
            baritone.api.process.IMineProcess mineProcess = baritone.getMineProcess();
            BlockOptionalMetaLookup lookup = new BlockOptionalMetaLookup(targets.toArray(Block[]::new));
            int startingCount = countMatchingItems(minecraft, lookup);
            int targetCount = quantity > 0 ? startingCount + quantity : 0;
            mineProcess.mine(targetCount, lookup);

            if (!mineProcess.isActive()) {
                mineProcess.cancel();
                releaseBaritoneInputs();
                BaritoneSettingsGuard.restore();
                activeProcess = ActiveProcess.NONE;
                activeTarget = "";
                activeMiningLookup = null;
                activeQuantity = 0;
                activeStartingCount = 0;
                activeTaskName = "";
                status = "Baritone rejected " + taskName + " startup. Check allowBreak and the selected block targets.";
                running = false;
                return false;
            }

            lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
            activeProcess = ActiveProcess.MINE;
            activeQuantity = Math.max(0, quantity);
            activeStartingCount = startingCount;
            activeGatheredBeforeDump = 0;
            inventoryDumpResumePending = false;
            inventorySpacePausePending = false;
            activeTaskName = taskName;
            activeMiningLookup = lookup;
            activeTarget = selector;
            status = taskName + " running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            BaritoneSettingsGuard.restore();
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
            activeMiningLookup = null;
            activeQuantity = 0;
            activeStartingCount = 0;
            activeTaskName = "";
            status = "Could not start " + taskName + ": " + exception.getMessage();
            running = false;
            return false;
        }
    }

    /** Saves the active gathering mode before death cleanup releases Baritone control. */
    public static void suspendForDeath() {
        DeathResumeProcess resumeProcess = DeathResumeProcess.NONE;
        String selector = "";
        int remainingQuantity = 0;

        if (TreeHarvestController.isRunning()) {
            resumeProcess = DeathResumeProcess.FORESTRY;
            selector = ClientConfig.forestrySelector;
            remainingQuantity = ClientConfig.forestryQuantity;
        } else if (running && activeProcess == ActiveProcess.MINE && activeMiningLookup != null) {
            resumeProcess = DeathResumeProcess.MINE;
            selector = activeTarget;
            int matchingItems = countMatchingItems(Minecraft.getInstance(), activeMiningLookup);
            int gatheredItems = activeGatheredBeforeDump + Math.max(0, matchingItems - activeStartingCount);
            remainingQuantity = activeQuantity > 0 ? Math.max(0, activeQuantity - gatheredItems) : 0;
        } else if (running && activeProcess == ActiveProcess.FARM) {
            resumeProcess = DeathResumeProcess.FARM;
        }

        if (resumeProcess != DeathResumeProcess.NONE) {
            deathResumeProcess = resumeProcess;
            deathResumeSelector = selector;
            deathResumeQuantity = remainingQuantity;
        }

        stopInternal(true);
        if (deathResumeProcess != DeathResumeProcess.NONE) {
            status = "Gathering paused until respawn recovery completes";
        }
    }

    /** Cancels a pending post-death restart when the user explicitly stops automation. */
    public static void cancelDeathResume() {
        deathResumeProcess = DeathResumeProcess.NONE;
        deathResumeSelector = "";
        deathResumeQuantity = 0;
    }

    public static void tick() {
        if (ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            if (running || inventoryDumpResumePending || deathResumeProcess != DeathResumeProcess.NONE) {
                status = "Gathering paused while survival protection handles nearby threats.";
            }
            return;
        }

        if (deathResumeProcess != DeathResumeProcess.NONE
            && Minecraft.getInstance().player != null
            && Minecraft.getInstance().level != null
            && !DeathRecoveryController.isRunning()) {
            DeathResumeProcess resumeProcess = deathResumeProcess;
            String selector = deathResumeSelector;
            int quantity = deathResumeQuantity;
            cancelDeathResume();

            boolean resumed = switch (resumeProcess) {
                case MINE -> {
                    ClientConfig.miningSelector = selector;
                    ClientConfig.miningQuantity = quantity;
                    ClientConfig.save();
                    yield start(Minecraft.getInstance(), selector, quantity, "Mining", false);
                }
                case FARM -> startCropFarming(Minecraft.getInstance());
                case FORESTRY -> {
                    ClientConfig.forestrySelector = selector;
                    ClientConfig.forestryQuantity = quantity;
                    ClientConfig.save();
                    yield startForestry(Minecraft.getInstance());
                }
                case NONE -> false;
            };

            status = resumed
                ? resumeProcess.name().toLowerCase(java.util.Locale.ROOT) + " resumed after death"
                : "Could not resume gathering after death: " + status;
            return;
        }
        if (InventoryDumpController.isRunning() || NearbyLootController.isRunning()) {
            return;
        }
        if (InventorySellController.isRunning()) {
            status = InventorySellController.getStatus();
            return;
        }
        if (inventoryDumpPickupPending) {
            tickInventoryDumpDropRecovery();
            return;
        }
        if (inventoryDumpResumePending) {
            resumeAfterInventoryDump();
            return;
        }
        if (inventorySpacePausePending) {
            resumeAfterInventorySpaceAvailable();
            return;
        }
        if (TreeHarvestController.isRunning()) {
            try {
                TreeHarvestController.tick();
            } catch (RuntimeException exception) {
                TreeHarvestController.stop();
                lastTaskWasTree = false;
                status = "Forestry stopped safely after an error: " + exception.getMessage();
            }
            return;
        }
        if (!running) {
            return;
        }

        try {
            // Navigation-only profiles disable breaking. Reassert the active task permissions
            // after inventory-trip snapshots have been restored and before Baritone ticks.
            if (activeProcess == ActiveProcess.MINE) {
                BaritoneSettingsGuard.ensureMiningPermissions();
            } else if (activeProcess == ActiveProcess.FARM) {
                BaritoneSettingsGuard.ensureFarmingPermissions();
            }

            if (Minecraft.getInstance().player == null || Minecraft.getInstance().level == null) {
                stop();
                status = "Gathering stopped because the world is unavailable.";
                return;
            }

            BaritoneFeatureController.tickAutoEatingForGathering(Minecraft.getInstance());

            if (activeProcess == ActiveProcess.MINE
                && ClaimProtectionTracker.getDenialCount() > lastClaimDenialCount) {
                lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
                if (ClaimProtectionTracker.getLastDeniedTarget() == null) {
                    stopAfterClaimDenial(Minecraft.getInstance());
                    return;
                }
            }

            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            boolean active = switch (activeProcess) {
                case MINE -> baritone.getMineProcess().isActive();
                case FARM -> baritone.getFarmProcess().isActive();
                case NONE -> false;
            };

            if (activeProcess == ActiveProcess.FARM) {
                boolean farmPathing = baritone.getPathingBehavior().hasPath()
                    || baritone.getPathingBehavior().getInProgress().isPresent();
                String clientHarvestStatus = ClientHarvestCompatibility.getFarmStatusSuffix();
                status = farmPathing
                    ? "Crop farming: travelling to harvest or planting work." + clientHarvestStatus
                    : ClientConfig.farmWaitForGrowthEnabled
                        ? "Crop farming active: scanning nearby crops; waiting for work or growth." + clientHarvestStatus
                        : "Crop farming active: scanning for nearby crop work." + clientHarvestStatus;
            }

            if (activeProcess == ActiveProcess.MINE) {
                int matchingItems = countMatchingItems(Minecraft.getInstance(), activeMiningLookup);
                int gatheredItems = activeGatheredBeforeDump + Math.max(0, matchingItems - activeStartingCount);
                boolean pathing = baritone.getPathingBehavior().hasPath()
                    || baritone.getPathingBehavior().getInProgress().isPresent();
                String phase = pathing ? "pathing" : "searching / waiting for a target";
                String claimStatus = ClaimProtectionTracker.getDeniedTargetCount() > 0
                    ? " | skipped " + ClaimProtectionTracker.getDeniedTargetCount() + " protected blocks"
                    : "";
                status = activeQuantity > 0
                    ? activeTaskName + ": " + gatheredItems + "/" + activeQuantity + " additional drops" + claimStatus + " | " + phase
                    : activeTaskName + ": " + gatheredItems + " additional drops collected" + claimStatus + " | " + phase;
            }

            if (!active) {
                ActiveProcess finishedProcess = activeProcess;
                String finishedTaskName = activeTaskName;
                int finishedQuantity = activeQuantity;
                int finishedStartingCount = activeStartingCount;
                int matchingItems = finishedProcess == ActiveProcess.MINE
                    ? countMatchingItems(Minecraft.getInstance(), activeMiningLookup)
                    : -1;
                int gatheredItems = matchingItems < 0 ? -1 : activeGatheredBeforeDump + Math.max(0, matchingItems - finishedStartingCount);
                releaseBaritoneInputs();
                running = false;
                activeProcess = ActiveProcess.NONE;
                activeTarget = "";
                activeMiningLookup = null;
                activeStartingCount = 0;
                if (gatheredItems >= 0 && finishedQuantity > 0 && gatheredItems < finishedQuantity) {
                    status = finishedTaskName + " stopped early: " + gatheredItems + "/" + finishedQuantity
                        + " additional drops collected. No reachable targets may remain.";
                } else if (gatheredItems >= 0 && finishedQuantity > 0) {
                    status = finishedTaskName + " finished: " + gatheredItems + "/" + finishedQuantity + " additional drops";
                } else if (gatheredItems >= 0) {
                    status = finishedTaskName + " finished: " + gatheredItems + " additional drops collected";
                } else {
                    status = finishedProcess == ActiveProcess.FARM
                        ? "Crop farming stopped: no reachable work or immature crops remain in range."
                        : "Task finished";
                }
                activeQuantity = 0;
                activeTaskName = "";
                restoreFarmSettings();
                BaritoneSettingsGuard.restore();
            }

            if (active && activeProcess == ActiveProcess.FARM && Minecraft.getInstance().gui.screen() == null
                && !FarmPickupFilterController.hasInventorySpaceForFarmDrops(Minecraft.getInstance())) {
                stop();
                status = "Inventory full. Clear space and restart crop farming.";
                return;
            }

            if (active && activeProcess == ActiveProcess.MINE && Minecraft.getInstance().gui.screen() == null
                && !hasInventorySpace(Minecraft.getInstance())) {
                pauseForInventorySpace(Minecraft.getInstance());
                return;
            }
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            running = false;
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
            activeMiningLookup = null;
            activeQuantity = 0;
            activeStartingCount = 0;
            activeTaskName = "";
            inventorySpacePausePending = false;
            status = "Gathering stopped: " + exception.getMessage();
            restoreFarmSettings();
            BaritoneSettingsGuard.restore();
        }
    }

    /** Pauses mining without discarding its target or collected-drop quota when the inventory fills. */
    private static void pauseForInventorySpace(Minecraft minecraft) {
        if (!inventorySpacePausePending) {
            int matchingItems = countMatchingItems(minecraft, activeMiningLookup);
            if (matchingItems >= 0) {
                activeGatheredBeforeDump += Math.max(0, matchingItems - activeStartingCount);
                activeStartingCount = matchingItems;
            }

            try {
                BaritoneAPI.getProvider().getPrimaryBaritone().getMineProcess().cancel();
            } catch (RuntimeException exception) {
                status = "Mining could not pause safely for a full inventory: " + exception.getMessage();
                return;
            }
            inventorySpacePausePending = true;
        }

        if (ClientConfig.miningAutoDropJunkEnabled
            && InventorySellController.start(minecraft, "Mining", ClientConfig.miningTrashItemIds)) {
            status = InventorySellController.getStatus();
            return;
        }

        int droppedStacks = GatheringInventoryCleanup.dropConfiguredTrash(
            minecraft,
            ClientConfig.miningAutoDropJunkEnabled,
            ClientConfig.miningTrashItemIds
        );
        if (droppedStacks > 0 && hasInventorySpace(minecraft)) {
            resumeAfterInventorySpaceAvailable();
            return;
        }

        status = "Mining paused: inventory full. Free a slot or use a registered dump chest; mining progress is saved.";
    }

    /** Reissues the saved mining objective after the player or inventory manager frees space. */
    private static boolean resumeAfterInventorySpaceAvailable() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!running || activeProcess != ActiveProcess.MINE || !inventorySpacePausePending) {
            return false;
        }
        if (minecraft.player == null || minecraft.level == null) {
            inventorySpacePausePending = false;
            stop();
            status = "Mining stopped because the world became unavailable while inventory space was needed.";
            return false;
        }
        if (InventoryDumpController.isRunning() || NearbyLootController.isRunning()) {
            status = "Mining is paused while the inventory or nearby-loot task finishes.";
            return false;
        }
        if (minecraft.gui.screen() != null) {
            status = "Mining is paused for inventory space. Close the open screen after freeing a slot.";
            return false;
        }

        if (!hasInventorySpace(minecraft)) {
            int droppedStacks = GatheringInventoryCleanup.dropConfiguredTrash(
                minecraft,
                ClientConfig.miningAutoDropJunkEnabled,
                ClientConfig.miningTrashItemIds
            );
            if (droppedStacks == 0 || !hasInventorySpace(minecraft)) {
                status = "Mining paused: inventory full. Free a slot or register a dump chest; mining progress is saved.";
                return false;
            }
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (beginNearbyInventoryDropRecovery(minecraft, baritone)) {
                inventorySpacePausePending = false;
                return true;
            }

            int currentCount = countMatchingItems(minecraft, activeMiningLookup);
            activeGatheredBeforeDump += Math.max(0, currentCount - activeStartingCount);
            int remaining = activeQuantity > 0 ? Math.max(0, activeQuantity - activeGatheredBeforeDump) : 0;
            activeStartingCount = currentCount;
            BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
            baritone.getMineProcess().mine(activeQuantity > 0 ? currentCount + remaining : 0, activeMiningLookup);
            if (!baritone.getMineProcess().isActive()) {
                throw new IllegalStateException("Baritone rejected the resumed mining task.");
            }

            inventorySpacePausePending = false;
            status = activeQuantity > 0
                ? activeTaskName + " resumed after inventory space was freed (" + activeGatheredBeforeDump + "/" + activeQuantity + " drops)."
                : activeTaskName + " resumed after inventory space was freed.";
            return true;
        } catch (RuntimeException exception) {
            inventorySpacePausePending = false;
            stop();
            status = "Could not resume mining after inventory space was freed: " + exception.getMessage();
            return false;
        }
    }

    /** Stops mining when a claim denial arrives without an identifiable target position. */
    private static void stopAfterClaimDenial(Minecraft minecraft) {
        int matchingItems = countMatchingItems(minecraft, activeMiningLookup);
        int gatheredItems = activeGatheredBeforeDump + Math.max(0, matchingItems - activeStartingCount);
        releaseBaritoneInputs();
        running = false;
        activeProcess = ActiveProcess.NONE;
        activeTarget = "";
        activeMiningLookup = null;
        activeStartingCount = 0;
        activeQuantity = 0;
        activeTaskName = "";
        restoreFarmSettings();
        BaritoneSettingsGuard.restore();
        status = "Mining stopped by claim protection after collecting " + gatheredItems
            + " additional drops. No target block could be identified safely, so mining was stopped.";
    }

    public static void stop() {
        cancelDeathResume();
        stopInternal(false);
    }

    private static void stopInternal(boolean preserveDeathResume) {
        if (!preserveDeathResume) {
            cancelDeathResume();
        }
        InventorySellController.stop(Minecraft.getInstance());
        InventoryDumpController.stop();
        NearbyLootController.stop();
        TreeHarvestController.stop();
        BaritoneFeatureController.stopAutoEating(Minecraft.getInstance());
        releaseBaritoneInputs();
        running = false;
        activeProcess = ActiveProcess.NONE;
        activeTarget = "";
        activeMiningLookup = null;
        activeQuantity = 0;
        activeStartingCount = 0;
        activeGatheredBeforeDump = 0;
        inventoryDumpResumePending = false;
        inventorySpacePausePending = false;
        inventoryDumpPickupPending = false;
        inventoryDumpPickupAttempted = false;
        inventoryDumpPickupTicks = 0;
        inventoryDumpPickupEmptyTicks = 0;
        activeFarmCenter = null;
        activeTaskName = "";
        restoreFarmSettings();
        BaritoneSettingsGuard.restore();
        status = "Stopped";
    }

    private static boolean hasInventorySpace(Minecraft minecraft) {
        if (minecraft.player == null) {
            return false;
        }

        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()
                || (activeMiningLookup != null && activeMiningLookup.has(stack) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }

        return false;
    }

    private static void releaseBaritoneInputs() {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            baritone.getMineProcess().cancel();
            baritone.getFarmProcess().onLostControl();
            baritone.getFollowProcess().cancel();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized yet, for example before entering a world.
        }
    }

    private static void restoreFarmSettings() {
        if (!farmSettingsCaptured) {
            return;
        }

        try {
            BaritoneAPI.getSettings().replantCrops.value = previousReplantCrops;
            BaritoneAPI.getSettings().replantNetherWart.value = previousReplantNetherWart;
        } catch (RuntimeException ignored) {
            // Baritone settings may be unavailable during client shutdown.
        }

        farmSettingsCaptured = false;
    }

    private static int countMatchingItems(Minecraft minecraft, BlockOptionalMetaLookup lookup) {
        if (minecraft.player == null || lookup == null) {
            return -1;
        }

        int total = 0;
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (lookup.has(stack)) total += stack.getCount();
        }
        return total;
    }

    /** Captures quota progress before Baritone's mine/farm process loses control to the dump process. */
    public static void pauseForInventoryDump(Minecraft minecraft) {
        if (!running || inventoryDumpResumePending || minecraft == null || minecraft.player == null) {
            return;
        }

        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (activeProcess == ActiveProcess.MINE) {
            if (!inventorySpacePausePending) {
                int matchingItems = countMatchingItems(minecraft, activeMiningLookup);
                if (matchingItems >= 0) {
                    activeGatheredBeforeDump += Math.max(0, matchingItems - activeStartingCount);
                    activeStartingCount = matchingItems;
                }
            }

            // The travel profile disables block breaking. Stop MineProcess first so it
            // cannot keep ticking against that profile while the inventory trip owns Baritone.
            baritone.getMineProcess().cancel();
            inventorySpacePausePending = false;
            inventoryDumpResumePending = true;
        } else if (activeProcess == ActiveProcess.FARM) {
            baritone.getFarmProcess().onLostControl();
            inventoryDumpResumePending = true;
        }
    }

    private static void resumeAfterInventoryDump() {
        inventorySpacePausePending = false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            stop();
            status = "Gathering stopped because the world is unavailable after inventory dump.";
            return;
        }
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (activeProcess == ActiveProcess.MINE && activeMiningLookup != null) {
                if (beginNearbyInventoryDropRecovery(minecraft, baritone)) {
                    return;
                }

                int currentCount = countMatchingItems(minecraft, activeMiningLookup);
                activeGatheredBeforeDump += Math.max(0, currentCount - activeStartingCount);
                int gathered = activeGatheredBeforeDump;
                int remaining = activeQuantity > 0 ? Math.max(0, activeQuantity - gathered) : 0;
                activeStartingCount = currentCount;
                BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
                baritone.getMineProcess().mine(activeQuantity > 0 ? currentCount + remaining : 0, activeMiningLookup);
                if (!baritone.getMineProcess().isActive()) {
                    throw new IllegalStateException("Baritone rejected the resumed mining task.");
                }
                inventoryDumpPickupAttempted = false;
                status = activeQuantity > 0
                    ? activeTaskName + " resumed after inventory dump (" + gathered + "/" + activeQuantity + " drops)."
                    : activeTaskName + " resumed after inventory dump.";
            } else if (activeProcess == ActiveProcess.FARM && activeFarmCenter != null) {
                BaritoneSettingsGuard.applyFarmProfile(!ClientConfig.miningPrecisionMode, ClientConfig.farmAutoRefillEnabled);
                baritone.getFarmProcess().farm(ClientConfig.farmRange, activeFarmCenter);
                if (!baritone.getFarmProcess().isActive()) {
                    inventoryDumpResumePending = false;
                    stop();
                    status = "Crop farming could not resume after inventory dump.";
                    return;
                }
                status = "Crop farming resumed after inventory dump.";
            }
            inventoryDumpResumePending = false;
        } catch (RuntimeException exception) {
            inventoryDumpResumePending = false;
            stop();
            status = "Could not resume gathering after inventory dump: " + exception.getMessage();
        }
    }

    /** Starts a filtered sweep of nearby mining drops once inventory space is available. */
    private static boolean beginNearbyInventoryDropRecovery(Minecraft minecraft, IBaritone baritone) {
        if (inventoryDumpPickupAttempted || !hasNearbyEligibleDroppedItems(minecraft)) return false;

        try {
            BaritoneSettingsGuard.applyNavigationProfile();
            baritone.getFollowProcess().pickup(ItemPickupFilterController::shouldPickup);
            if (!baritone.getFollowProcess().isActive()) {
                throw new IllegalStateException("Baritone did not start the nearby-item pickup process.");
            }

            inventoryDumpPickupAttempted = true;
            inventoryDumpPickupTicks = 0;
            inventoryDumpPickupEmptyTicks = 0;
            inventoryDumpPickupPending = true;
            inventorySpacePausePending = false;
            inventoryDumpResumePending = true;
            status = "Collecting nearby mining drops before resuming the mine.";
            return true;
        } catch (RuntimeException exception) {
            status = "Nearby drop recovery could not start: " + exception.getMessage();
            return false;
        }
    }

    /** Collects eligible item entities left near the mining area after returning from storage. */
    private static void tickInventoryDumpDropRecovery() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            finishInventoryDumpDropRecovery();
            return;
        }
        if (minecraft.gui.screen() != null || minecraft.player.isPassenger()) {
            status = "Nearby mining drops are waiting until the screen closes and the player is on foot.";
            return;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            int nearbyItems = countNearbyEligibleDroppedItems(minecraft);
            inventoryDumpPickupTicks++;

            if (nearbyItems > 0) {
                inventoryDumpPickupEmptyTicks = 0;
                if (!baritone.getFollowProcess().isActive()) {
                    baritone.getFollowProcess().pickup(ItemPickupFilterController::shouldPickup);
                }
                status = "Collecting " + nearbyItems + " nearby dropped item stack(s) before resuming mining.";
            } else if (!baritone.getFollowProcess().isActive()) {
                finishInventoryDumpDropRecovery();
                return;
            } else if (++inventoryDumpPickupEmptyTicks >= INVENTORY_DUMP_PICKUP_EMPTY_TICKS) {
                finishInventoryDumpDropRecovery();
                return;
            }

            if (inventoryDumpPickupTicks >= INVENTORY_DUMP_PICKUP_MAX_TICKS) {
                status = "Nearby drop recovery timed out; resuming mining with remaining drops left untouched.";
                finishInventoryDumpDropRecovery();
            }
        } catch (RuntimeException exception) {
            status = "Nearby drop recovery failed safely: " + exception.getMessage();
            finishInventoryDumpDropRecovery();
        }
    }

    private static boolean hasNearbyEligibleDroppedItems(Minecraft minecraft) {
        return countNearbyEligibleDroppedItems(minecraft) > 0;
    }

    private static int countNearbyEligibleDroppedItems(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) return 0;
        AABB searchArea = minecraft.player.getBoundingBox().inflate(48.0D, 24.0D, 48.0D);
        return minecraft.level.getEntitiesOfClass(
            ItemEntity.class,
            searchArea,
            entity -> entity.isAlive()
                && !entity.getItem().isEmpty()
                && ItemPickupFilterController.shouldPickup(entity.getItem())
        ).size();
    }

    private static void finishInventoryDumpDropRecovery() {
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getFollowProcess().cancel();
        } catch (RuntimeException ignored) {
            // Baritone can be unavailable while a world is closing.
        }
        inventoryDumpPickupPending = false;
        inventoryDumpPickupTicks = 0;
        inventoryDumpPickupEmptyTicks = 0;
        inventoryDumpResumePending = true;
        status = "Nearby drop recovery complete; resuming mining.";
    }

    public static boolean isRunning() {
        return running || TreeHarvestController.isRunning();
    }

    /** Returns whether the standalone Baritone mining process is currently active. */
    public static boolean isMiningActive() {
        return running && activeProcess == ActiveProcess.MINE;
    }

    /** Returns whether mining is paused because the current drop cannot fit in inventory. */
    public static boolean isPausedForInventorySpace() {
        return running && activeProcess == ActiveProcess.MINE && inventorySpacePausePending;
    }

    /** Checks whether the paused mining objective can accept its next drop after junk cleanup. */
    public static boolean hasInventorySpaceForPausedMining(Minecraft minecraft) {
        return inventorySpacePausePending && hasInventorySpace(minecraft);
    }

    /** Returns whether the active mining task should own Baritone's break permission this tick. */
    public static boolean shouldEnforceMiningPermissions() {
        return isMiningActive() && !inventoryDumpResumePending && !inventorySpacePausePending;
    }

    /** Returns whether crop farming is currently active. */
    public static boolean isCropFarmingActive() {
        return running && activeProcess == ActiveProcess.FARM;
    }

    public static String getStatus() {
        return lastTaskWasTree ? TreeHarvestController.getStatus() : status;
    }

    public static String getActiveTarget() {
        if (lastTaskWasTree) {
            return TreeHarvestController.getActiveTarget();
        }
        if (activeProcess != ActiveProcess.MINE || !running) {
            return activeTarget;
        }

        try {
            int matchingItems = countMatchingItems(Minecraft.getInstance(), activeMiningLookup);
            if (matchingItems >= 0) {
                int gatheredItems = activeGatheredBeforeDump + Math.max(0, matchingItems - activeStartingCount);
                return activeQuantity > 0
                    ? activeTarget + " (" + gatheredItems + "/" + activeQuantity + " additional drops)"
                    : activeTarget + " (" + gatheredItems + " additional drops)";
            }
        } catch (RuntimeException ignored) {
            // Baritone can be unavailable while the client is shutting down.
        }

        return activeTarget;
    }

    public static List<Block> previewForestry(String selector) {
        String value = selector == null || selector.isBlank() || selector.trim().equals("*") || selector.trim().equalsIgnoreCase("any")
            ? "#minecraft:logs"
            : selector;
        return preview(value).stream().filter(block -> block.defaultBlockState().is(BlockTags.LOGS)).toList();
    }

    public static List<Block> preview(String selector) {
        if (selector == null || selector.isBlank()) {
            return List.of();
        }

        if (selector.trim().equals("*") || selector.trim().equalsIgnoreCase("any")) {
            return ResourceTargetSelector.resolveTag("minecraft:logs");
        }

        Minecraft minecraft = Minecraft.getInstance();
        return ResourceTargetSelector.resolveMining(selector, minecraft == null ? null : minecraft.level);
    }
}
