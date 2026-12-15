package com.tato.potatocraft.fabric.client.baritone;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import com.tato.potatocraft.fabric.client.gui.PotatoCraftSettingsScreen;

/** Temporarily pauses Baritone while another GUI is open, preserving the active task. */
public final class BaritoneScreenPauseController {
    private static IBaritone registeredBaritone;
    private static ScreenPauseProcess process;
    private static Screen settingsParentScreen;
    private static int settingsParentHandoffTicks;

    private BaritoneScreenPauseController() {
    }

    /** Pauses pathing during inventory/container screens, but allows chat to remain open. */
    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            if (process != null) {
                process.setActive(false);
            }
            settingsParentScreen = null;
            settingsParentHandoffTicks = 0;
            return;
        }

        try {
            ensureProcess();
            Screen currentScreen = minecraft.gui.screen();
            boolean settingsScreenOpen = currentScreen instanceof PotatoCraftSettingsScreen;
            boolean settingsParentHandoffOpen = false;
            if (currentScreen instanceof PotatoCraftSettingsScreen settingsScreen) {
                settingsParentScreen = settingsScreen.getParentScreen();
                settingsParentHandoffTicks = settingsParentScreen == null ? 0 : 2;
            } else if (settingsParentScreen != null && currentScreen == settingsParentScreen
                && settingsParentHandoffTicks > 0) {
                settingsParentHandoffTicks--;
                settingsParentHandoffOpen = true;
            } else {
                settingsParentScreen = null;
                settingsParentHandoffTicks = 0;
            }

            boolean potatoCraftTaskActive = AutonomousGatheringController.isRunning();
            boolean potatoCraftSettingsFlowOpen = settingsScreenOpen;
            boolean screenOpen = currentScreen != null
                && !(currentScreen instanceof ChatScreen)
                && !(potatoCraftTaskActive && minecraft.gui.screen() instanceof OptionsScreen)
                && !settingsParentHandoffOpen
                && !potatoCraftSettingsFlowOpen;
            process.setActive(screenOpen);
        } catch (RuntimeException ignored) {
            settingsParentScreen = null;
            settingsParentHandoffTicks = 0;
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
