package com.tato.potatocraft.fabric.client.ui;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.ClientKeyMappings;

import net.minecraft.client.Minecraft;

public final class ZoomController {
    private static final float TRANSITION_SPEED = 0.35f;
    private static final float SETTLE_THRESHOLD = 0.001f;
    private static float currentMultiplier = 1.0f;

    private ZoomController() {
    }

    public static void tick(Minecraft minecraft) {
        boolean zoomHeld = ClientConfig.zoomEnabled
            && minecraft.player != null
            && minecraft.level != null
            && minecraft.gui.screen() == null
            && !minecraft.isPaused()
            && ClientKeyMappings.ZOOM.isDown();

        float targetMultiplier = zoomHeld ? ClientConfig.zoomMultiplier : 1.0f;
        currentMultiplier += (targetMultiplier - currentMultiplier) * TRANSITION_SPEED;

        if (Math.abs(targetMultiplier - currentMultiplier) < SETTLE_THRESHOLD) {
            currentMultiplier = targetMultiplier;
        }
    }

    public static float getMultiplier() {
        return currentMultiplier;
    }

    public static boolean isZoomed() {
        return currentMultiplier < 0.999f;
    }

    public static void reset() {
        currentMultiplier = 1.0f;
    }
}
