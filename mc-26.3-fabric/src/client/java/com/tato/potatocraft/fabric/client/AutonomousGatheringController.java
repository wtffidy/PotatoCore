package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Runs autonomous resource gathering through the embedded Baritone pathing engine. */
public final class AutonomousGatheringController {
    private static String status = "Idle";
    private static String activeTarget = "";
    private static boolean running;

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

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            BaritoneAPI.getSettings().exploreForBlocks.value = true;
            BaritoneAPI.getSettings().allowParkour.value = false;
            baritone.getMineProcess().mine(
                Math.max(0, quantity),
                new BlockOptionalMetaLookup(targets.toArray(Block[]::new))
            );

            activeTarget = selector;
            status = taskName + " running";
            running = true;
            return true;
        } catch (RuntimeException exception) {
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
            if (!BaritoneAPI.getProvider().getPrimaryBaritone().getMineProcess().isActive()) {
                running = false;
                activeTarget = "";
                status = "Task finished";
            }
        } catch (RuntimeException exception) {
            running = false;
            activeTarget = "";
            status = "Gathering stopped: " + exception.getMessage();
        }
    }

    public static void stop() {
        if (!running) {
            return;
        }

        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getMineProcess().cancel();
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized yet, for example before entering a world.
        }

        running = false;
        activeTarget = "";
        status = "Stopped";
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
