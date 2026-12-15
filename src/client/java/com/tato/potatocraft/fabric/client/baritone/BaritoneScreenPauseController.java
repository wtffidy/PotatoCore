package com.tato.potatocraft.fabric.client.baritone;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import com.tato.potatocraft.fabric.client.gui.PotatoCraftSettingsScreen;

/** Temporarily pauses Baritone while another GUI is open, preserving the active task. */
public final class BaritoneScreenPauseController {
    private static IBaritone registeredBaritone;
    private static ScreenPauseProcess process;

    private BaritoneScreenPauseController() {
    }

    /** Pauses pathing during inventory/container screens, but allows chat to remain open. */
    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            if (process != null) {
                process.setActive(false);
            }
            return;
        }

        try {
            ensureProcess();
            boolean potatoCraftTaskActive = AutonomousGatheringController.isRunning()
                || !BaritoneFeatureController.getActiveFeature().isBlank()
                || BaritoneCommandController.isRunning();
            boolean settingsScreenOpen = minecraft.gui.screen() instanceof PotatoCraftSettingsScreen;
            // Closing PotatoCraft settings opened from Minecraft Options returns to the
            // parent OptionsScreen. Treat that one handoff as part of the settings flow:
            // pausing Baritone here invokes MineProcess.onLostControl(), which cancels mining.
            // The settings screen is also where users start gathering. Exempt it even
            // before the task's running flag is set, otherwise this tick's pause request
            // can take Baritone control immediately before the mining button starts MineProcess.
            boolean potatoCraftSettingsFlowOpen = settingsScreenOpen
                || (potatoCraftTaskActive && minecraft.gui.screen() instanceof OptionsScreen);
            boolean screenOpen = minecraft.gui.screen() != null
                && !(minecraft.gui.screen() instanceof ChatScreen)
                && !potatoCraftSettingsFlowOpen;
            process.setActive(screenOpen);
        } catch (RuntimeException ignored) {
            if (process != null) {
                process.setActive(false);
            }
        }
    }

    private static void ensureProcess() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (registeredBaritone == baritone && process != null) {
            return;
        }

        registeredBaritone = baritone;
        process = new ScreenPauseProcess();
        baritone.getPathingControlManager().registerProcess(process);
    }

    private static final class ScreenPauseProcess implements IBaritoneProcess {
        private volatile boolean active;

        private void setActive(boolean active) {
            this.active = active;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // Screen pauses preserve the process that was active before the GUI opened.
        }

        @Override
        public double priority() {
            return 97.0D;
        }

        @Override
        public String displayName0() {
            return "Paused for screen";
        }
    }
}
