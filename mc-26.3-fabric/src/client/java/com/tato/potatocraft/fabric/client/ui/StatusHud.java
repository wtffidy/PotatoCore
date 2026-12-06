package com.tato.potatocraft.fabric.client.ui;


import com.tato.potatocraft.fabric.client.survival.AutoTotemController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.AutoTotemController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.automation.MacroEngine;
import com.tato.potatocraft.fabric.client.MovementController;
import com.tato.potatocraft.fabric.client.SurvivalController;
import com.tato.potatocraft.fabric.client.ThreatHandlingController;


import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.behavior.IPathingBehavior;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

public final class StatusHud {
    private StatusHud() {
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!ClientConfig.showHud) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        LocalPlayer player = minecraft.player;
        String firstLine = String.format(
            Locale.ROOT,
            "PotatoCraft Fabric  |  XYZ %d %d %d  |  %s",
            player.getBlockX(),
            player.getBlockY(),
            player.getBlockZ(),
            player.getDirection().getName().toUpperCase(Locale.ROOT)
        );
        String secondLine = "LMB " + state(ClickAutomation.isLeftEnabled())
            + "  RMB " + state(ClickAutomation.isRightEnabled())
            + "  Macro " + state(MacroEngine.isRunning())
            + "  Sprint " + state(MovementController.isSprintEnabled())
            + "  Sneak " + state(MovementController.isSneakEnabled())
            + "  Tools " + state(ClientConfig.autoToolSwitchEnabled)
            + "  Zoom " + state(ZoomController.isZoomed());

        graphics.text(minecraft.font, firstLine, 8, 8, 0xFFFFFFFF, true);
        graphics.text(minecraft.font, secondLine, 8, 20, 0xFFFFFFFF, true);

        int nextStatusLineY = 32;
        boolean gatheringActive = AutonomousGatheringController.isRunning();
        String gatheringStatus = AutonomousGatheringController.getStatus();
        if (gatheringActive || (!gatheringStatus.equals("Idle") && !gatheringStatus.equals("Stopped"))) {
            String target = AutonomousGatheringController.getActiveTarget();
            String taskLine = "Task: " + gatheringStatus
                + (target == null || target.isBlank() ? "" : " | Target: " + target);
            graphics.text(
                minecraft.font,
                taskLine,
                8,
                nextStatusLineY,
                gatheringStatus.startsWith("Could not") || gatheringStatus.startsWith("No blocks match")
                    ? 0xFFFF7777
                    : 0xFF73C9A5,
                true
            );
            nextStatusLineY += 12;

            if (gatheringActive) {
                String pathDetails = getPathDetails();
                graphics.text(minecraft.font, pathDetails, 8, nextStatusLineY, 0xFFB8D7FF, true);
                nextStatusLineY += 12;
            }
        }

        if (ThreatHandlingController.isEnabledForHud()) {
            graphics.text(
                minecraft.font,
                ThreatHandlingController.getHudDetails(player),
                8,
                nextStatusLineY,
                ThreatHandlingController.hasCurrentThreat() ? 0xFFFFC078 : 0xFF9CB8A8,
                true
            );
            nextStatusLineY += 12;
        }

        String totemStatus = AutoTotemController.getStatus();
        if (!totemStatus.equals("Auto Totem idle") && !totemStatus.equals("Auto Totem disabled")) {
            graphics.text(
                minecraft.font,
                "Totem: " + totemStatus,
                8,
                nextStatusLineY,
                totemStatus.startsWith("No spare") ? 0xFFFFC078 : 0xFF73C9A5,
                true
            );
            nextStatusLineY += 12;
        }

        if (InventoryDumpController.isRunning()) {
            graphics.text(
                minecraft.font,
                "Inventory: " + InventoryDumpController.getStatus(),
                8,
                nextStatusLineY,
                0xFFFFC078,
                true
            );
            nextStatusLineY += 12;
        }

        String activeFeature = BaritoneFeatureController.getActiveFeature();
        if (!activeFeature.isBlank()) {
            graphics.text(
                minecraft.font,
                "Automation: " + BaritoneFeatureController.getStatus() + " | " + activeFeature,
                8,
                nextStatusLineY,
                0xFF73C9A5,
                true
            );
            nextStatusLineY += 12;
            graphics.text(
                minecraft.font,
                getPathDetails(),
                8,
                nextStatusLineY,
                0xFFB8D7FF,
                true
            );
            nextStatusLineY += 12;
        }

        if (SurvivalController.isCriticalHealthMode()
            || SurvivalController.getStatus().startsWith("Eating")
            || SurvivalController.getStatus().startsWith("Hungry")) {
            graphics.text(
                minecraft.font,
                "Survival: " + SurvivalController.getStatus(),
                8,
                nextStatusLineY,
                SurvivalController.isCriticalHealthMode() ? 0xFFFF7777 : 0xFF73C9A5,
                true
            );
            nextStatusLineY += 12;
        }

        ItemStack heldItem = player.getMainHandItem();
        if (ClientConfig.warnLowDurability && heldItem.isDamageableItem() && heldItem.getMaxDamage() > 0) {
            int remaining = heldItem.getMaxDamage() - heldItem.getDamageValue();
            int threshold = Math.max(1, heldItem.getMaxDamage() * ClientConfig.durabilityWarningPercent / 100);
            if (remaining <= threshold) {
                String warning = "LOW DURABILITY: " + heldItem.getHoverName().getString() + " (" + remaining + " left)";
                graphics.text(minecraft.font, warning, 8, nextStatusLineY, 0xFFFF5555, true);
            }
        }
    }

    private static String getPathDetails() {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IPathingBehavior pathing = baritone.getPathingBehavior();
            IPath path = pathing.getPath().orElse(null);
            if (path != null) {
                net.minecraft.core.BlockPos destination = path.getDest();
                return String.format(
                    Locale.ROOT,
                    "Path: travelling to X %d Y %d Z %d | path length %d nodes",
                    destination.getX(),
                    destination.getY(),
                    destination.getZ(),
                    path.length()
                );
            }

            Goal goal = pathing.getGoal();
            if (pathing.getInProgress().isPresent()) {
                return "Path: calculating route to " + (goal == null ? "an active goal" : goal);
            }

            return goal == null
                ? "Path: no active route; scanning, harvesting, or waiting"
                : "Path: goal set to " + goal + " | waiting for route execution";
        } catch (RuntimeException exception) {
            return "Path: destination details unavailable (" + exception.getClass().getSimpleName() + ")";
        }
    }

    private static String state(boolean enabled) {
        return enabled ? "ON" : "OFF";
    }
}
