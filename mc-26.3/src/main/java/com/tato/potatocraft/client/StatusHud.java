package com.tato.potatocraft.client;

import com.tato.potatocraft.PotatoCraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;

import java.util.Locale;

public final class StatusHud {
    private static final Identifier LAYER_ID = Identifier.fromNamespaceAndPath(PotatoCraft.MOD_ID, "status_hud");

    private StatusHud() {
    }

    public static void register(AddGuiOverlayLayersEvent event) {
        event.getLayeredDraw().add(LAYER_ID, StatusHud::extract);
    }

    private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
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
            "PotatoCraft  |  XYZ %d %d %d  |  %s",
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
