package com.tato.potatocraft.fabric.client;


import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;

import net.minecraft.client.Minecraft;

public final class MovementController {
    private static boolean sprintEnabled;
    private static boolean sneakEnabled;
    private static boolean macroSprint;
    private static boolean macroSneak;

    private MovementController() {
    }

    public static void toggleSprint() {
        sprintEnabled = !sprintEnabled;
    }

    public static void toggleSneak() {
        sneakEnabled = !sneakEnabled;
    }

    public static void setMacroSprint(boolean enabled) {
        macroSprint = enabled;
    }

    public static void setMacroSneak(boolean enabled) {
        macroSneak = enabled;
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }

        if (AutoClutchController.isClutchPending()) {
            minecraft.player.setSprinting(false);
            minecraft.player.setShiftKeyDown(false);
            return;
        }

        if (SurvivalController.isAutoEatingActive() || BaritoneFeatureController.isAutoEatingActive()) {
            minecraft.player.setSprinting(minecraft.options.keySprint.isDown());
            minecraft.player.setShiftKeyDown(minecraft.options.keyShift.isDown());
            return;
        }

        if (BaritoneFeatureController.isAutomationActive()
            || AutonomousGatheringController.isRunning()
            || InventoryDumpController.isRunning()
            || DeathRecoveryController.isRunning()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            return;
        }

        minecraft.player.setSprinting(sprintEnabled || macroSprint || minecraft.options.keySprint.isDown());
        minecraft.player.setShiftKeyDown(sneakEnabled || macroSneak || minecraft.options.keyShift.isDown());
    }

    public static void reset() {
        sprintEnabled = false;
        sneakEnabled = false;
        macroSprint = false;
        macroSneak = false;
    }

    public static boolean isSprintEnabled() {
        return sprintEnabled || macroSprint;
    }

    public static boolean isSneakEnabled() {
        return sneakEnabled || macroSneak;
    }
}
