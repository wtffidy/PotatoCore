package com.tato.potatocraft.fabric.client.baritone;


import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.automation.MacroEngine;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.MovementController;

import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;

import com.tato.potatocraft.fabric.client.gathering.TreeHarvestController;
import com.tato.potatocraft.fabric.client.inventory.CobbleSellController;

import com.tato.potatocraft.fabric.client.ui.ZoomController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.Set;

/** Provides guarded access to the complete command set exposed by the bundled Baritone build. */
public final class BaritoneCommandController {
    private static final int MAX_COMMAND_LENGTH = 256;
    private static final Set<String> SAFE_COMMANDS = Set.of(
        "help", "eta", "version", "modified", "proc", "pause", "resume", "cancel"
    );
    private static final Set<String> PROTECTED_SETTINGS = Set.of(
        "allowbreak", "allowbreakanyway", "allowplace", "allowdownward", "allowwaterbucketfall",
        "allowparkour", "allowparkourascend", "allowparkourplace", "allowdiagonaldescend",
        "allowovershootdiagonaldescend", "assumewalkonlava", "allowplaceinfluidssource",
        "allowplaceinfluidsflow", "strictliquidcheck", "blockstoavoid", "blockstodisallowbreaking",
        "maxfallheightnowater", "maxfallheightbucket", "costverificationlookahead"
    );
    private static final Set<String> UNBOUNDED_COMMANDS = Set.of("cleararea", "tunnel", "explore", "mine", "farm");

    private static String status = "Ready";
    private static String pendingCommand = "";
    private static String activeCommand = "";
    private static boolean commandGuardActive;
    private static int startupGraceTicks;

    private BaritoneCommandController() {
    }

    /** Validates a command and executes it immediately only when it is informational or a stop action. */
    public static boolean request(Minecraft minecraft, String input) {
        if (!hasWorld(minecraft)) {
            status = "Join a world before using Baritone commands.";
            pendingCommand = "";
            return false;
        }

        String command = normalize(input);
        if (command.isEmpty()) {
            status = "Enter a Baritone command.";
            pendingCommand = "";
            return false;
        }
        if (command.length() > MAX_COMMAND_LENGTH || command.indexOf(';') >= 0
            || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            status = "Command rejected: use one command of at most 256 characters.";
            pendingCommand = "";
            return false;
        }

        String[] parts = command.split("\\s+", 3);
        String name = parts[0].toLowerCase(Locale.ROOT);
        if (name.equals("reset") || name.equals("reload")) {
            status = "Global Baritone reset/reload is disabled to protect your saved settings.";
            pendingCommand = "";
            return false;
        }
        if (UNBOUNDED_COMMANDS.contains(name)) {
            status = "Use PotatoCraft's bounded Excavation, Tunnel, or Exploration controls for this task.";
            pendingCommand = "";
            return false;
        }
        if (name.equals("set") && parts.length > 1) {
            String setting = parts[1].split("=", 2)[0].toLowerCase(Locale.ROOT);
            if (PROTECTED_SETTINGS.contains(setting)) {
                status = "Protected safety setting: " + setting + ". Use PotatoCraft's guarded profiles instead.";
                pendingCommand = "";
                return false;
            }
        }

        if (isProcessCommand(name)) {
            if (!minecraft.player.isAlive() || minecraft.player.isInLava() || minecraft.player.isOnFire()) {
                status = "Clear the current survival hazard before starting a Baritone task.";
                pendingCommand = "";
                return false;
            }
            if (minecraft.player.isPassenger()) {
                status = "Exit your vehicle before starting a Baritone movement task.";
                pendingCommand = "";
                return false;
            }
            if (requiresInventorySpace(command) && !hasEmptyInventorySlot(minecraft)) {
                status = "Clear an inventory slot before starting a collection task.";
                pendingCommand = "";
                return false;
            }
        }

        if (SAFE_COMMANDS.contains(name)) {
            pendingCommand = "";
            return executeNow(minecraft, command, name.equals("cancel"));
        }

        pendingCommand = command;
        status = "Review the command, then confirm to execute: " + command;
        return true;
    }

    /** Executes the pending movement or world-modifying command after explicit confirmation. */
    public static boolean confirm(Minecraft minecraft) {
        if (pendingCommand.isBlank()) {
            status = "There is no pending command to confirm.";
            return false;
        }
        if (!hasWorld(minecraft)) {
            pendingCommand = "";
            status = "Command discarded because the world is unavailable.";
            return false;
        }

        String command = pendingCommand;
        String name = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (UNBOUNDED_COMMANDS.contains(name)) {
            pendingCommand = "";
            status = "Unbounded command discarded. Use PotatoCraft's bounded task controls.";
            return false;
        }
        if (isProcessCommand(name)) {
            if (!minecraft.player.isAlive() || minecraft.player.isInLava() || minecraft.player.isOnFire()) {
                pendingCommand = "";
                status = "Command discarded: clear the current survival hazard first.";
                return false;
            }
            if (minecraft.player.isPassenger()) {
                pendingCommand = "";
                status = "Command discarded: exit your vehicle first.";
                return false;
            }
            if (requiresInventorySpace(command) && !hasEmptyInventorySlot(minecraft)) {
                pendingCommand = "";
                status = "Command discarded: clear an inventory slot first.";
                return false;
            }
        }

        pendingCommand = "";
        return executeNow(minecraft, command, false);
    }

    /** Discards a command awaiting confirmation. */
    public static void discardPending() {
        pendingCommand = "";
        status = "Pending command discarded.";
    }

    /** Stops PotatoCraft-managed tasks and cancels Baritone pathing immediately. */
    public static void emergencyStop() {
        pendingCommand = "";
        commandGuardActive = false;
        startupGraceTicks = 0;
        activeCommand = "";
        safeStop(ClickAutomation::stopAll);
        safeStop(CobbleSellController::stopForSafety);
        safeStop(MacroEngine::stop);
        safeStop(MovementController::reset);
        safeStop(ZoomController::reset);
        safeStop(DeathRecoveryController::reset);
        safeStop(TreeHarvestController::stop);
        safeStop(AutonomousGatheringController::stop);
        safeStop(BaritoneFeatureController::stop);
        safeStop(() -> BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything());
        BaritoneSettingsGuard.restore();
        status = "Emergency stop: active movement, macros, gathering, and Baritone tasks stopped. Configured background helpers and survival protections remain active.";
    }

    /** Cancels only the command-deck task so survival safeguards can stop it without disabling emergency survival tools. */
    public static void stopCommandOwnedTask() {
        pendingCommand = "";
        commandGuardActive = false;
        startupGraceTicks = 0;
        activeCommand = "";
        BaritoneFeatureController.stopAutoEating(Minecraft.getInstance());
        BaritoneSettingsGuard.restore();
        status = "Command task stopped by survival safeguard.";
    }

    /** Applies survival safeguards to commands started from the command deck. */
    public static void tick(Minecraft minecraft) {
        if (!commandGuardActive) {
            return;
        }

        if (!hasWorld(minecraft) || !minecraft.player.isAlive()) {
            stopTrackedTask("Baritone task stopped because the player or world is unavailable.");
            return;
        }

        if (minecraft.player.isPassenger()) {
            stopTrackedTask("Baritone task stopped while riding a vehicle. Exit the vehicle before restarting.");
            return;
        }

        if (requiresInventorySpace(activeCommand) && !hasEmptyInventorySlot(minecraft)) {
            stopTrackedTask("Baritone task stopped: inventory is full. Clear a slot before restarting.");
            return;
        }

        try {
            // A different guarded controller can temporarily apply navigation-only settings.
            // Restore the command's task permissions before Baritone advances its process.
            ensureCommandPermissions(activeCommand);
            BaritoneFeatureController.tickAutoEatingForGathering(minecraft);
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (!hasActiveProcess(baritone)) {
                if (startupGraceTicks > 0) {
                    startupGraceTicks--;
                    return;
                }

                String finishedCommand = activeCommand;
                commandGuardActive = false;
                startupGraceTicks = 0;
                activeCommand = "";
                BaritoneFeatureController.stopAutoEating(minecraft);
                BaritoneSettingsGuard.restore();
                status = "Baritone task finished: " + finishedCommand;
            } else {
                startupGraceTicks = 0;
            }
        } catch (RuntimeException exception) {
            stopTrackedTask("Baritone task stopped after an error: " + message(exception));
        }
    }

    /** Returns whether a command-owned Baritone process is active, including paused paths. */
    public static boolean isRunning() {
        return commandGuardActive;
    }

    /** Returns whether a command is waiting for the user's explicit confirmation. */
    public static boolean hasPendingCommand() {
        return !pendingCommand.isBlank();
    }

    /** Returns the command currently waiting for confirmation. */
    public static String getPendingCommand() {
        return pendingCommand;
    }

    /** Returns the latest command validation or execution status. */
    public static String getStatus() {
        return status;
    }

    private static boolean executeNow(Minecraft minecraft, String command, boolean stopOnly) {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (stopOnly) {
                emergencyStop();
                return true;
            }

            String name = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            if (name.equals("farm") && command.equalsIgnoreCase("farm")) {
                commandGuardActive = false;
                startupGraceTicks = 0;
                activeCommand = "";
                boolean started = AutonomousGatheringController.startCropFarming(minecraft);
                status = AutonomousGatheringController.getStatus();
                return started;
            }
            if (isInformational(name)) {
                boolean accepted = baritone.getCommandManager().execute(command);
                status = accepted ? "Baritone accepted: " + command : "Baritone rejected: " + command;
                return accepted;
            }

            AutonomousGatheringController.stop();
            BaritoneFeatureController.stop();
            boolean guardedProcessCommand = isProcessCommand(name);
            if (guardedProcessCommand) {
                applyCommandSafetyProfile(name);
            }

            boolean accepted = baritone.getCommandManager().execute(command);
            if (accepted && guardedProcessCommand) {
                activeCommand = command;
                commandGuardActive = true;
                startupGraceTicks = 40;
                status = "Baritone started: " + command;
            } else {
                commandGuardActive = false;
                startupGraceTicks = 0;
                activeCommand = "";
                if (guardedProcessCommand) {
                    BaritoneSettingsGuard.restore();
                }
                status = accepted ? "Baritone accepted: " + command : "Baritone rejected: " + command;
            }
            return accepted;
        } catch (RuntimeException exception) {
            commandGuardActive = false;
            startupGraceTicks = 0;
            activeCommand = "";
            safeStop(() -> {
                IBaritone failedBaritone = BaritoneAPI.getProvider().getPrimaryBaritone();
                failedBaritone.getMineProcess().cancel();
                failedBaritone.getFarmProcess().onLostControl();
                failedBaritone.getPathingBehavior().cancelEverything();
            });
            BaritoneSettingsGuard.restore();
            status = "Baritone command failed: " + message(exception);
            return false;
        }
    }

    private static void applyCommandSafetyProfile(String name) {
        if (name.equals("mine") || name.equals("tunnel") || name.equals("cleararea")) {
            BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
        } else if (name.equals("farm")) {
            BaritoneSettingsGuard.applyFarmProfile(!ClientConfig.miningPrecisionMode, ClientConfig.farmAutoRefillEnabled);
        } else if (name.equals("build") || name.equals("buildinlayers") || name.equals("schematica") || name.equals("litematica")) {
            BaritoneSettingsGuard.applyBuilderProfile();
        } else {
            BaritoneSettingsGuard.applyNavigationProfile();
        }
    }

    private static void ensureCommandPermissions(String command) {
        String name = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        switch (name) {
            case "mine", "tunnel", "cleararea" -> BaritoneSettingsGuard.ensureMiningPermissions();
            case "farm" -> BaritoneSettingsGuard.ensureFarmingPermissions();
            case "build", "buildinlayers", "schematica", "litematica" ->
                BaritoneSettingsGuard.ensureBuilderPermissions();
            default -> {
            }
        }
    }

    private static boolean isInformational(String name) {
        return name.equals("help") || name.equals("eta") || name.equals("version")
            || name.equals("modified") || name.equals("proc") || name.equals("pause")
            || name.equals("resume") || name.equals("cancel");
    }

    private static boolean isProcessCommand(String name) {
        return !isInformational(name) && !name.equals("set");
    }

    private static boolean requiresInventorySpace(String command) {
        String name = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return name.equals("mine") || name.equals("tunnel") || name.equals("cleararea")
            || name.equals("farm") || name.equals("pickup");
    }

    private static boolean hasEmptyInventorySlot(Minecraft minecraft) {
        for (int slot = 0; slot < Math.min(36, minecraft.player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasActiveProcess(IBaritone baritone) {
        return baritone.getMineProcess().isActive()
            || baritone.getFarmProcess().isActive()
            || baritone.getExploreProcess().isActive()
            || baritone.getFollowProcess().isActive()
            || baritone.getBuilderProcess().isActive()
            || baritone.getCustomGoalProcess().isActive()
            || baritone.getGetToBlockProcess().isActive()
            || baritone.getElytraProcess().isActive()
            || baritone.getPathingBehavior().hasPath()
            || baritone.getPathingBehavior().getInProgress().isPresent();
    }

    private static void safeStop(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // One failed cleanup must not prevent the remaining emergency-stop actions.
        }
    }

    private static void stopTrackedTask(String reason) {
        commandGuardActive = false;
        startupGraceTicks = 0;
        activeCommand = "";
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            baritone.getMineProcess().cancel();
            baritone.getFarmProcess().onLostControl();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // Baritone may already be shutting down.
        }
        BaritoneFeatureController.stopAutoEating(Minecraft.getInstance());
        BaritoneSettingsGuard.restore();
        status = reason;
    }

    private static String normalize(String input) {
        if (input == null) {
            return "";
        }

        String command = input.trim();
        while (command.startsWith("#") || command.startsWith("/")) {
            command = command.substring(1).trim();
        }
        return command;
    }

    private static boolean hasWorld(Minecraft minecraft) {
        return minecraft != null && minecraft.player != null && minecraft.level != null;
    }

    private static String message(Exception exception) {
        String value = exception.getMessage();
        return value == null || value.isBlank() ? exception.getClass().getSimpleName() : value;
    }
}
