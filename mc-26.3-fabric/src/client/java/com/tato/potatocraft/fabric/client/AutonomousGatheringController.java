package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IFarmProcess;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.Item;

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
    private static List<Item> activeTargetItems = List.of();
    private static int activeQuantity;
    private static String activeTaskName = "";
    private static boolean farmSettingsCaptured;
    private static boolean previousReplantCrops;
    private static boolean previousReplantNetherWart;

    private AutonomousGatheringController() {
    }

    public static boolean startMining(Minecraft minecraft) {
        return start(minecraft, ClientConfig.miningSelector, ClientConfig.miningQuantity, "Mining");
    }

    public static boolean startForestry(Minecraft minecraft) {
        String selector = ClientConfig.forestrySelector;
        if (selector.equals("*") || selector.equalsIgnoreCase("any")) {
            selector = "#minecraft:logs";
        }

        List<Block> logs = ResourceTargetSelector.resolve(selector).stream()
            .filter(block -> block.defaultBlockState().is(BlockTags.LOGS))
            .toList();
        return start(minecraft, selector, ClientConfig.forestryQuantity, "Forestry", logs);
    }

    public static boolean startCropFarming(Minecraft minecraft) {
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

            farmProcess.farm(ClientConfig.farmRange);
            activeProcess = ActiveProcess.FARM;
            activeTargetItems = List.of();
            activeQuantity = 0;
            activeTaskName = "Crop farming";
            activeTarget = "Mature crops";
            status = "Crop farming running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            restoreFarmSettings();
            BaritoneSettingsGuard.restore();
            activeProcess = ActiveProcess.NONE;
            activeTargetItems = List.of();
            activeTarget = "";
            status = "Could not start crop farming: " + exception.getMessage();
            running = false;
            return false;
        }
    }

    private static boolean start(Minecraft minecraft, String selector, int quantity, String taskName) {
        return start(minecraft, selector, quantity, taskName, ResourceTargetSelector.resolve(selector));
    }

    private static boolean start(Minecraft minecraft, String selector, int quantity, String taskName, List<Block> targets) {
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
            BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
            baritone.api.process.IMineProcess mineProcess = baritone.getMineProcess();
            mineProcess.mine(
                Math.max(0, quantity),
                new BlockOptionalMetaLookup(targets.toArray(Block[]::new))
            );

            if (!mineProcess.isActive()) {
                releaseBaritoneInputs();
                BaritoneSettingsGuard.restore();
                activeProcess = ActiveProcess.NONE;
                activeTarget = "";
                activeTargetItems = List.of();
                status = "Baritone rejected " + taskName + " startup. Check allowBreak and the selected block targets.";
                running = false;
                return false;
            }

            activeProcess = ActiveProcess.MINE;
            activeQuantity = Math.max(0, quantity);
            activeTaskName = taskName;
            activeTargetItems = targets.stream()
                .map(Block::asItem)
                .filter(item -> item != net.minecraft.world.item.Items.AIR)
                .distinct()
                .toList();
            activeTarget = selector;
            status = taskName + " running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            BaritoneSettingsGuard.restore();
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
            activeTargetItems = List.of();
            status = "Could not start " + taskName + ": " + exception.getMessage();
            running = false;
            return false;
        }
    }

    public static void tick() {
        if (!running) {
            return;
        }

        try {
            if (Minecraft.getInstance().player == null || Minecraft.getInstance().level == null) {
                stop();
                status = "Gathering stopped because the world is unavailable.";
                return;
            }

            BaritoneFeatureController.tickAutoEatingForGathering(Minecraft.getInstance());
            if (Minecraft.getInstance().player.isInLava()) {
                stop();
                status = "Emergency stop: lava contact detected.";
                return;
            }

            if (activeProcess == ActiveProcess.MINE && !hasInventorySpace(Minecraft.getInstance())) {
                stop();
                status = "Inventory full. Clear space and restart gathering.";
                return;
            }

            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            boolean active = switch (activeProcess) {
                case MINE -> baritone.getMineProcess().isActive();
                case FARM -> baritone.getFarmProcess().isActive();
                case NONE -> false;
            };

            if (activeProcess == ActiveProcess.MINE) {
                int minedBlocks = BaritoneMiningTelemetry.getCurrentMinedBlocks(baritone);
                if (minedBlocks >= 0) {
                    status = activeQuantity > 0
                        ? activeTaskName + ": " + minedBlocks + "/" + activeQuantity + " blocks"
                        : activeTaskName + ": " + minedBlocks + " blocks mined";
                }
            }

            if (!active) {
                ActiveProcess finishedProcess = activeProcess;
                String finishedTaskName = activeTaskName;
                int finishedQuantity = activeQuantity;
                int minedBlocks = finishedProcess == ActiveProcess.MINE
                    ? BaritoneMiningTelemetry.getLastCompletedMinedBlocks(baritone)
                    : -1;
                releaseBaritoneInputs();
                running = false;
                activeProcess = ActiveProcess.NONE;
                activeTarget = "";
                activeTargetItems = List.of();
                if (minedBlocks >= 0 && finishedQuantity > 0 && minedBlocks < finishedQuantity) {
                    status = finishedTaskName + " stopped early: " + minedBlocks + "/" + finishedQuantity
                        + " blocks mined. No reachable targets may remain.";
                } else if (minedBlocks >= 0 && finishedQuantity > 0) {
                    status = finishedTaskName + " finished: " + minedBlocks + "/" + finishedQuantity + " blocks";
                } else if (minedBlocks >= 0) {
                    status = finishedTaskName + " finished: " + minedBlocks + " blocks mined";
                } else {
                    status = finishedProcess == ActiveProcess.FARM ? "Crop farming finished" : "Task finished";
                }
                activeQuantity = 0;
                activeTaskName = "";
                restoreFarmSettings();
                BaritoneSettingsGuard.restore();
            }
        } catch (RuntimeException exception) {
            releaseBaritoneInputs();
            running = false;
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
            activeTargetItems = List.of();
            activeQuantity = 0;
            activeTaskName = "";
            status = "Gathering stopped: " + exception.getMessage();
            restoreFarmSettings();
            BaritoneSettingsGuard.restore();
        }
    }

    public static void stop() {
        BaritoneFeatureController.stopAutoEating(Minecraft.getInstance());
        releaseBaritoneInputs();
        running = false;
        activeProcess = ActiveProcess.NONE;
        activeTarget = "";
        activeTargetItems = List.of();
        activeQuantity = 0;
        activeTaskName = "";
        restoreFarmSettings();
        BaritoneSettingsGuard.restore();
        status = "Stopped";
    }

    private static boolean hasInventorySpace(Minecraft minecraft) {
        if (minecraft.player == null) {
            return false;
        }

        net.minecraft.world.entity.player.Inventory inventory = minecraft.player.getInventory();
        int inventorySlots = Math.min(36, inventory.getContainerSize());
        for (int slot = 0; slot < inventorySlots; slot++) {
            net.minecraft.world.item.ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()
                || (activeTargetItems.contains(stack.getItem()) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }

        return false;
    }

    private static void releaseBaritoneInputs() {
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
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

    public static boolean isRunning() {
        return running;
    }

    public static String getStatus() {
        return status;
    }

    public static String getActiveTarget() {
        if (activeProcess != ActiveProcess.MINE || !running) {
            return activeTarget;
        }

        try {
            int minedBlocks = BaritoneMiningTelemetry.getCurrentMinedBlocks(BaritoneAPI.getProvider().getPrimaryBaritone());
            if (minedBlocks >= 0) {
                return activeQuantity > 0
                    ? activeTarget + " (" + minedBlocks + "/" + activeQuantity + ")"
                    : activeTarget + " (" + minedBlocks + " blocks)";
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

        return ResourceTargetSelector.resolve(selector);
    }
}
