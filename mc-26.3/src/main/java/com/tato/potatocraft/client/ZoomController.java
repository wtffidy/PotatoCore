package com.tato.potatocraft.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ViewportEvent;

public final class ZoomController {
    private static final double ZOOM_TRANSITION_MS = 160.0D;
    private static double progress;
    private static long previousTickAt;

    private ZoomController() {
    }

    public static void tick(Minecraft minecraft, long now) {
        if (previousTickAt == 0L) {
            previousTickAt = now;
        }

        long elapsed = Math.max(0L, Math.min(100L, now - previousTickAt));
        previousTickAt = now;

        boolean zoomHeld = minecraft.player != null
            && minecraft.gui.screen() == null
            && !minecraft.isPaused()
            && ClientKeyMappings.HOLD_TO_ZOOM.isDown();

        double step = elapsed / ZOOM_TRANSITION_MS;
        progress = zoomHeld ? Math.min(1.0D, progress + step) : Math.max(0.0D, progress - step);
    }

    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (progress <= 0.0D) {
            return;
        }

        double eased = progress * progress * (3.0D - 2.0D * progress);
        double factor = 1.0D + (ClientConfig.zoomFactor - 1.0D) * eased;
        event.setFOV((float)(event.getFOV() / factor));
    }

    public static void reset() {
        progress = 0.0D;
        previousTickAt = 0L;
    }
}
