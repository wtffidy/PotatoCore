package com.tato.potatocraft.fabric.client;

import net.minecraft.client.DeltaTracker;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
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
        String gatheringStatus = AutonomousGatheringController.getStatus();
        if (AutonomousGatheringController.isRunning()) {
            graphics.text(
                minecraft.font,
                "Gathering: " + gatheringStatus + " | " + AutonomousGatheringController.getActiveTarget(),
                8,
                nextStatusLineY,
                0xFF73C9A5,
                true
            );
            nextStatusLineY += 12;
        } else if (!gatheringStatus.equals("Idle") && !gatheringStatus.equals("Stopped")) {
            graphics.text(
                minecraft.font,
                "Gathering: " + gatheringStatus,
                8,
                nextStatusLineY,
                gatheringStatus.startsWith("Could not") || gatheringStatus.startsWith("No blocks match")
                    ? 0xFFFF7777
                    : 0xFF73C9A5,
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

        if (!BaritoneFeatureController.getActiveFeature().isBlank()) {
            graphics.text(
                minecraft.font,
                "Baritone: " + BaritoneFeatureController.getActiveFeature(),
                8,
                nextStatusLineY,
                0xFF73C9A5,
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

    private static String state(boolean enabled) {
        return enabled ? "ON" : "OFF";
    }
}
