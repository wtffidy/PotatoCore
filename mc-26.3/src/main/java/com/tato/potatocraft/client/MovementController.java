package com.tato.potatocraft.client;

import net.minecraft.client.Minecraft;

public final class MovementController {
    private static boolean sprintEnabled;
    private static boolean sneakEnabled;

    private MovementController() {
    }

    public static void toggleSprint() {
        sprintEnabled = !sprintEnabled;
    }

    public static void toggleSneak() {
        sneakEnabled = !sneakEnabled;
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }

        minecraft.player.setSprinting(sprintEnabled || minecraft.options.keySprint.isDown());
        minecraft.player.setShiftKeyDown(sneakEnabled || minecraft.options.keyShift.isDown());
    }

    public static void reset() {
        sprintEnabled = false;
        sneakEnabled = false;
    }

    public static boolean isSprintEnabled() {
        return sprintEnabled;
    }

    public static boolean isSneakEnabled() {
        return sneakEnabled;
    }
}
