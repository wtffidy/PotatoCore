package com.tato.potatocraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.TickEvent;

import java.util.Locale;

public final class ClientRuntime {
    private ClientRuntime() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();

        if (minecraft.player == null || minecraft.level == null) {
            ClickAutomation.stopAll();
            MacroEngine.stop();
            MovementController.reset();
            ZoomController.reset();
            return;
        }

        if (ClientKeyMappings.TOGGLE_LEFT_CLICK.consumeClick()) {
            ClickAutomation.toggleLeft();
            notify(minecraft, "Left click automation " + stateText(ClickAutomation.isLeftEnabled()));
        }

        if (ClientKeyMappings.TOGGLE_RIGHT_CLICK.consumeClick()) {
            ClickAutomation.toggleRight();
            notify(minecraft, "Right click automation " + stateText(ClickAutomation.isRightEnabled()));
        }

        if (ClientKeyMappings.TOGGLE_MACRO.consumeClick()) {
            if (MacroEngine.isRunning()) {
                MacroEngine.stop();
                notify(minecraft, "Macro stopped");
            } else if (MacroEngine.start()) {
                notify(minecraft, "Macro started");
            } else {
                notify(minecraft, "Macro sequence is empty or invalid");
            }
        }

        if (ClientKeyMappings.EMERGENCY_STOP.consumeClick()) {
            ClickAutomation.stopAll();
            MacroEngine.stop();
            MovementController.reset();
            notify(minecraft, "Emergency stop: all automation disabled");
        }

        if (ClientKeyMappings.TOGGLE_SPRINT.consumeClick()) {
            MovementController.toggleSprint();
            notify(minecraft, "Toggle sprint " + stateText(MovementController.isSprintEnabled()));
        }

        if (ClientKeyMappings.TOGGLE_SNEAK.consumeClick()) {
            MovementController.toggleSneak();
            notify(minecraft, "Toggle sneak " + stateText(MovementController.isSneakEnabled()));
        }

        if (ClientKeyMappings.TOGGLE_HUD.consumeClick()) {
            ClientConfig.showHud = !ClientConfig.showHud;
            ClientConfig.save();
            notify(minecraft, "PotatoCraft HUD " + stateText(ClientConfig.showHud));
        }

        if (ClientKeyMappings.COPY_COORDINATES.consumeClick()) {
            String coordinates = String.format(
                Locale.ROOT,
                "%d %d %d",
                minecraft.player.getBlockX(),
                minecraft.player.getBlockY(),
                minecraft.player.getBlockZ()
            );
            minecraft.keyboardHandler.setClipboard(coordinates);
            notify(minecraft, "Coordinates copied: " + coordinates);
        }

        long now = System.currentTimeMillis();
        ClickAutomation.tick(minecraft, now);
        MacroEngine.tick(minecraft, now);
        MovementController.tick(minecraft);
        ZoomController.tick(minecraft, now);
    }

    private static void notify(Minecraft minecraft, String message) {
        minecraft.player.displayClientMessage(Component.literal("[PotatoCraft] " + message), true);
    }

    private static String stateText(boolean enabled) {
        return enabled ? "enabled" : "disabled";
    }
}
