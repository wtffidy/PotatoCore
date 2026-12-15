package com.tato.potatocraft.fabric.client.ui;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.behavior.IPathingBehavior;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.MovementController;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.automation.MacroEngine;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.survival.AutoTotemController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class StatusHud {
    private record HudLine(String text, int color) {
    }

    public record HudDimensions(int width, int height) {
    }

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

        List<HudLine> lines = collectLines(minecraft.player);
        HudDimensions dimensions = measure(minecraft, lines);
        float scale = clamp(ClientConfig.hudScale, 0.5f, 2.0f);
        float scaledWidth = dimensions.width() * scale;
        float scaledHeight = dimensions.height() * scale;
        boolean rightAligned = ClientConfig.hudAnchor.endsWith("RIGHT");
        boolean bottomAligned = ClientConfig.hudAnchor.startsWith("BOTTOM");
        float x = rightAligned ? graphics.guiWidth() - scaledWidth - 8.0f : 8.0f;
        float y = bottomAligned ? graphics.guiHeight() - scaledHeight - 8.0f : 8.0f;

        renderHudLines(
            graphics,
            minecraft,
            lines,
            x + ClientConfig.hudOffsetX,
            y + ClientConfig.hudOffsetY,
            scale,
            rightAligned
        );
    }

    /** Draws the same live content used by the overlay, positioned for the HUD settings preview. */
    public static void renderPreview(GuiGraphicsExtractor graphics, Minecraft minecraft, float x, float y, float scale) {
        if (minecraft == null) {
            return;
        }
        renderHudLines(graphics, minecraft, getPreviewLines(minecraft), x, y, scale, ClientConfig.hudAnchor.endsWith("RIGHT"));
    }

    /** Returns the unscaled bounds used by the live HUD renderer and settings preview. */
    public static HudDimensions getDimensions(Minecraft minecraft) {
        if (minecraft == null) {
            return new HudDimensions(0, 0);
        }
        return measure(minecraft, getPreviewLines(minecraft));
    }

    private static List<HudLine> getPreviewLines(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            return List.of(
                new HudLine("PotatoCraft  |  XYZ 120 64 80  |  NORTH", 0xFFF5E6C8),
                new HudLine("LMB OFF  RMB OFF  Macro OFF  Tools ON  Zoom ON", 0xFFE5C484),
                new HudLine("Task: Idle", 0xFF73C9A5)
            );
        }
        return collectLines(minecraft.player);
    }

    private static HudDimensions measure(Minecraft minecraft, List<HudLine> lines) {
        int maxLineWidth = 0;
        for (HudLine line : lines) {
            maxLineWidth = Math.max(maxLineWidth, minecraft.font.width(line.text()));
        }
        return new HudDimensions(maxLineWidth + 12, lines.size() * 12 + 6);
    }

    private static void renderHudLines(
        GuiGraphicsExtractor graphics,
        Minecraft minecraft,
        List<HudLine> lines,
        float x,
        float y,
        float scale,
        boolean rightAligned
    ) {
        HudDimensions dimensions = measure(minecraft, lines);
        int paddingX = 5;
        int paddingY = 3;
        int boxWidth = dimensions.width();
        int boxHeight = dimensions.height();

        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y);
            graphics.pose().scale(scale, scale);
            graphics.fill(0, 0, boxWidth, boxHeight, 0x9918120E);
            graphics.outline(0, 0, boxWidth, boxHeight, 0x77594128);
            graphics.fill(0, 0, 2, boxHeight, 0xFFF3C669);

            int lineY = paddingY;
            for (HudLine line : lines) {
                int width = minecraft.font.width(line.text());
                int drawX = rightAligned ? boxWidth - paddingX - width : paddingX + 2;
                graphics.text(minecraft.font, line.text(), drawX, lineY, line.color(), true);
                lineY += 12;
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private static List<HudLine> collectLines(LocalPlayer player) {
        List<HudLine> lines = new ArrayList<>();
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

        lines.add(new HudLine(firstLine, 0xFFF5E6C8));
        lines.add(new HudLine(secondLine, 0xFFE5C484));

        boolean gatheringActive = AutonomousGatheringController.isRunning();
        String gatheringStatus = AutonomousGatheringController.getStatus();
        if (gatheringActive || (!gatheringStatus.equals("Idle") && !gatheringStatus.equals("Stopped"))) {
            String target = AutonomousGatheringController.getActiveTarget();
            String taskLine = "Task: " + gatheringStatus
                + (target == null || target.isBlank() ? "" : " | Target: " + target);
            int color = gatheringStatus.startsWith("Could not") || gatheringStatus.startsWith("No blocks match")
                ? 0xFFFF7777
                : 0xFF73C9A5;
            lines.add(new HudLine(taskLine, color));
            if (gatheringActive) {
                lines.add(new HudLine(getPathDetails(), 0xFFB8D7FF));
            }
        }

        if (ThreatHandlingController.isEnabledForHud()) {
            lines.add(new HudLine(
                ThreatHandlingController.getHudDetails(player),
                ThreatHandlingController.hasCurrentThreat() ? 0xFFFFC078 : 0xFF9CB8A8
            ));
        }

        String totemStatus = AutoTotemController.getStatus();
        if (!totemStatus.equals("Auto Totem idle") && !totemStatus.equals("Auto Totem disabled")) {
            lines.add(new HudLine(
                "Totem: " + totemStatus,
                totemStatus.startsWith("No spare") ? 0xFFFFC078 : 0xFF73C9A5
            ));
        }

        if (InventoryDumpController.isRunning()) {
            lines.add(new HudLine("Inventory: " + InventoryDumpController.getStatus(), 0xFFFFC078));
        }

        String activeFeature = BaritoneFeatureController.getActiveFeature();
        if (!activeFeature.isBlank()) {
            lines.add(new HudLine(
                "Automation: " + BaritoneFeatureController.getStatus() + " | " + activeFeature,
                0xFF73C9A5
            ));
            lines.add(new HudLine(getPathDetails(), 0xFFB8D7FF));
        }

        if (SurvivalController.isCriticalHealthMode()
            || SurvivalController.getStatus().startsWith("Eating")
            || SurvivalController.getStatus().startsWith("Hungry")) {
            lines.add(new HudLine(
                "Survival: " + SurvivalController.getStatus(),
                SurvivalController.isCriticalHealthMode() ? 0xFFFF7777 : 0xFF73C9A5
            ));
        }

        ItemStack heldItem = player.getMainHandItem();
        if (ClientConfig.warnLowDurability && heldItem.isDamageableItem() && heldItem.getMaxDamage() > 0) {
            int remaining = heldItem.getMaxDamage() - heldItem.getDamageValue();
            int threshold = Math.max(1, heldItem.getMaxDamage() * ClientConfig.durabilityWarningPercent / 100);
            if (remaining <= threshold) {
                String warning = "LOW DURABILITY: " + heldItem.getHoverName().getString() + " (" + remaining + " left)";
                lines.add(new HudLine(warning, 0xFFFF5555));
            }
        }
        return lines;
    }

    private static String getPathDetails() {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            IPathingBehavior pathing = baritone.getPathingBehavior();
            IPath path = pathing.getPath().orElse(null);
            if (path != null) {
                BlockPos destination = path.getDest();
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

    private static float clamp(float value, float minimum, float maximum) {
        return Float.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : minimum;
    }
}
