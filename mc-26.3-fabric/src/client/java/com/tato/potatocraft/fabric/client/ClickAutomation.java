package com.tato.potatocraft.fabric.client;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public final class ClickAutomation {
    private static boolean leftEnabled;
    private static boolean rightEnabled;
    private static long nextLeftClickAt;
    private static long nextRightClickAt;

    private ClickAutomation() {
    }

    public static void toggleLeft() {
        leftEnabled = !leftEnabled;
        nextLeftClickAt = 0L;
    }

    public static void toggleRight() {
        rightEnabled = !rightEnabled;
        nextRightClickAt = 0L;
    }

    public static void tick(Minecraft minecraft, long now) {
        if ((!leftEnabled && !rightEnabled) || minecraft.player == null || minecraft.gui.screen() != null || minecraft.isPaused()) {
            return;
        }

        if (leftEnabled && now >= nextLeftClickAt) {
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(minecraft.options.keyAttack));
            nextLeftClickAt = now + ClientConfig.leftClickIntervalMs;
        }

        if (rightEnabled && now >= nextRightClickAt) {
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(minecraft.options.keyUse));
            nextRightClickAt = now + ClientConfig.rightClickIntervalMs;
        }
    }

    public static void stopAll() {
        leftEnabled = false;
        rightEnabled = false;
        nextLeftClickAt = 0L;
        nextRightClickAt = 0L;
    }

    public static boolean isLeftEnabled() {
        return leftEnabled;
    }

    public static boolean isRightEnabled() {
        return rightEnabled;
    }
}
