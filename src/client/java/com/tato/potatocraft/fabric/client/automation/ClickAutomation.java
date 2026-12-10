package com.tato.potatocraft.fabric.client.automation;


import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.inventory.CobbleSellController;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public final class ClickAutomation {
    private static boolean leftEnabled;
    private static boolean rightEnabled;
    private static long nextLeftClickAt;
    private static long nextRightClickAt;
    private static boolean leftHoldApplied;

    private ClickAutomation() {
    }

    public static void toggleLeft() {
        leftEnabled = !leftEnabled;
        nextLeftClickAt = 0L;
        if (!leftEnabled) {
            releaseLeftHold(Minecraft.getInstance());
            clearQueuedClicks(Minecraft.getInstance().options.keyAttack);
        }
    }

    public static void toggleRight() {
        rightEnabled = !rightEnabled;
        nextRightClickAt = 0L;
        if (!rightEnabled) {
            clearQueuedClicks(Minecraft.getInstance().options.keyUse);
        }
    }

    public static void tick(Minecraft minecraft, long now) {
        if (minecraft == null) return;

        if (minecraft.player == null) {
            releaseLeftHold(minecraft);
            return;
        }

        if (minecraft.gui.screen() != null || minecraft.isPaused()
            || SurvivalController.isAutoEatingActive()
            || BaritoneFeatureController.isAutoEatingActive()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()
            || CobbleSellController.isRunning()) {
            releaseLeftHold(minecraft);
            clearQueuedClicks(minecraft.options.keyAttack);
            clearQueuedClicks(minecraft.options.keyUse);
            nextLeftClickAt = now + ClientConfig.leftClickIntervalMs;
            nextRightClickAt = now + ClientConfig.rightClickIntervalMs;
            return;
        }

        if (leftEnabled && ClientConfig.leftClickHoldMode) {
            if (!leftHoldApplied) {
                minecraft.options.keyAttack.setDown(true);
                leftHoldApplied = true;
            }
        } else {
            releaseLeftHold(minecraft);
            if (leftEnabled && now >= nextLeftClickAt) {
                KeyMapping.click(KeyMappingHelper.getBoundKeyOf(minecraft.options.keyAttack));
                nextLeftClickAt = now + ClientConfig.leftClickIntervalMs;
            }
        }

        if (rightEnabled && now >= nextRightClickAt) {
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(minecraft.options.keyUse));
            nextRightClickAt = now + ClientConfig.rightClickIntervalMs;
        }
    }

    /** Releases an automated hold before any mode change, safety interrupt, or disconnect. */
    public static void releaseLeftHold(Minecraft minecraft) {
        if (!leftHoldApplied) return;

        if (minecraft != null) {
            minecraft.options.keyAttack.setDown(false);
        }
        leftHoldApplied = false;
    }

    /** Releases the current hold when the user changes from hold mode back to repeated clicks. */
    public static void onLeftClickModeChanged() {
        releaseLeftHold(Minecraft.getInstance());
        clearQueuedClicks(Minecraft.getInstance().options.keyAttack);
        nextLeftClickAt = 0L;
    }

    public static void stopAll() {
        leftEnabled = false;
        rightEnabled = false;
        nextLeftClickAt = 0L;
        nextRightClickAt = 0L;

        Minecraft minecraft = Minecraft.getInstance();
        releaseLeftHold(minecraft);
        clearQueuedClicks(minecraft.options.keyAttack);
        clearQueuedClicks(minecraft.options.keyUse);
    }

    private static void clearQueuedClicks(KeyMapping mapping) {
        while (mapping.consumeClick()) {
            // Discard clicks queued by automation before it was disabled.
        }
    }

    public static boolean isLeftEnabled() {
        return leftEnabled;
    }

    public static boolean isRightEnabled() {
        return rightEnabled;
    }
}
