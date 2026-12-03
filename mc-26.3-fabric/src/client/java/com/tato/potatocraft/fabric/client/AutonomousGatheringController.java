package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IFarmProcess;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;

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
    private static boolean farmSettingsCaptured;
    private static boolean previousAllowInventory;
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

        stop();

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IFarmProcess farmProcess = baritone.getFarmProcess();

            previousAllowInventory = BaritoneAPI.getSettings().allowInventory.value;
            previousReplantCrops = BaritoneAPI.getSettings().replantCrops.value;
            previousReplantNetherWart = BaritoneAPI.getSettings().replantNetherWart.value;
            farmSettingsCaptured = true;

            BaritoneAPI.getSettings().allowInventory.value = ClientConfig.farmAutoRefillEnabled;
            BaritoneAPI.getSettings().replantCrops.value = ClientConfig.farmReplantCrops;
            BaritoneAPI.getSettings().replantNetherWart.value = ClientConfig.farmReplantNetherWart;

            farmProcess.farm(ClientConfig.farmRange);
            activeProcess = ActiveProcess.FARM;
            activeTarget = "Mature crops";
            status = "Crop farming running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
            restoreFarmSettings();
            activeProcess = ActiveProcess.NONE;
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
            status = "No blocks match: " + selector;
            running = false;
            return false;
        }

        stop();

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            BaritoneAPI.getSettings().exploreForBlocks.value = true;
            BaritoneAPI.getSettings().allowParkour.value = false;
            baritone.getMineProcess().mine(
                Math.max(0, quantity),
                new BlockOptionalMetaLookup(targets.toArray(Block[]::new))
            );

            activeProcess = ActiveProcess.MINE;
            activeTarget = selector;
            status = taskName + " running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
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
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            boolean active = switch (activeProcess) {
                case MINE -> baritone.getMineProcess().isActive();
                case FARM -> baritone.getFarmProcess().isActive();
                case NONE -> false;
            };

            if (!active) {
                running = false;
                activeProcess = ActiveProcess.NONE;
                activeTarget = "";
                status = "Task finished";
                restoreFarmSettings();
            }
        } catch (RuntimeException exception) {
            running = false;
            activeProcess = ActiveProcess.NONE;
            activeTarget = "";
            status = "Gathering stopped: " + exception.getMessage();
            restoreFarmSettings();
        }
    }

    public static void stop() {
        if (!running) {
            restoreFarmSettings();
            return;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (activeProcess == ActiveProcess.FARM) {
                baritone.getFarmProcess().onLostControl();
            } else if (activeProcess == ActiveProcess.MINE) {
                baritone.getMineProcess().cancel();
            }
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized yet, for example before entering a world.
        }

        running = false;
        activeProcess = ActiveProcess.NONE;
        activeTarget = "";
        status = "Stopped";
        restoreFarmSettings();
    }

    private static void restoreFarmSettings() {
        if (!farmSettingsCaptured) {
            return;
        }

        try {
            BaritoneAPI.getSettings().allowInventory.value = previousAllowInventory;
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

        if (selector.trim().startsWith("c:") || selector.trim().startsWith("#")) {
            String tag = selector.trim().startsWith("#") ? selector.trim().substring(1) : selector.trim();
            return ResourceTargetSelector.resolveTag(tag);
        }

        return ResourceTargetSelector.resolve(selector);
    }
}
