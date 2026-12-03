package com.tato.potatocraft.fabric.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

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

        var player = minecraft.player;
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
            + "  Sneak " + state(MovementController.isSneakEnabled());

        graphics.text(minecraft.font, firstLine, 8, 8, 0xFFFFFFFF, true);
        graphics.text(minecraft.font, secondLine, 8, 20, 0xFFFFFFFF, true);

        ItemStack heldItem = player.getMainHandItem();
        if (ClientConfig.warnLowDurability && heldItem.isDamageableItem() && heldItem.getMaxDamage() > 0) {
            int remaining = heldItem.getMaxDamage() - heldItem.getDamageValue();
            int threshold = Math.max(1, heldItem.getMaxDamage() * ClientConfig.durabilityWarningPercent / 100);
            if (remaining <= threshold) {
                String warning = "LOW DURABILITY: " + heldItem.getHoverName().getString() + " (" + remaining + " left)";
                graphics.text(minecraft.font, warning, 8, 32, 0xFFFF5555, true);
            }
        }
    }

    private static String state(boolean enabled) {
        return enabled ? "ON" : "OFF";
    }
}
