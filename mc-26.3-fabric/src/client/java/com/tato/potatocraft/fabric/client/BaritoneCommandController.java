package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import net.minecraft.client.Minecraft;

import java.util.Locale;
import java.util.Set;

/** Provides guarded access to the complete command set exposed by the bundled Baritone build. */
public final class BaritoneCommandController {
    private static final int MAX_COMMAND_LENGTH = 256;
    private static final Set<String> SAFE_COMMANDS = Set.of(
        "help", "eta", "version", "modified", "waypoints", "wp", "list", "sel", "this",
        "proc", "blacklist", "cancel", "pause", "resume"
    );
    private static final Set<String> PROTECTED_SETTINGS = Set.of(
        "allowbreak", "allowbreakanyway", "allowplace", "allowdownward", "allowwaterbucketfall",
        "allowparkour", "allowparkourascend", "allowparkourplace", "allowdiagonaldescend",
        "allowovershootdiagonaldescend", "assumewalkonlava", "allowplaceinfluidssource",
        "allowplaceinfluidsflow", "strictliquidcheck", "blocksavoid", "blockstodisallowbreaking"
    );

    private static String status = "Ready";
    private static String pendingCommand = "";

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
        if (name.equals("set") && parts.length > 1
            && PROTECTED_SETTINGS.contains(parts[1].toLowerCase(Locale.ROOT))) {
            status = "Protected safety setting: " + parts[1] + ". Use PotatoCraft's guarded profiles instead.";
            pendingCommand = "";
            return false;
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
        try {
            AutonomousGatheringController.stop();
            BaritoneFeatureController.stop();
            BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
            status = "Emergency stop sent to Baritone.";
        } catch (RuntimeException exception) {
            status = "Emergency stop: " + message(exception);
        }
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
                AutonomousGatheringController.stop();
                BaritoneFeatureController.stop();
                baritone.getPathingBehavior().cancelEverything();
            } else if (!isInformational(command)) {
                // Avoid competing PotatoCraft and raw Baritone processes.
                AutonomousGatheringController.stop();
                BaritoneFeatureController.stop();
            }

            boolean accepted = baritone.getCommandManager().execute(command);
            status = accepted ? "Baritone accepted: " + command : "Baritone rejected: " + command;
            return accepted;
        } catch (RuntimeException exception) {
            status = "Baritone command failed: " + message(exception);
            return false;
        }
    }

    private static boolean isInformational(String command) {
        String name = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return name.equals("help") || name.equals("eta") || name.equals("version")
            || name.equals("modified") || name.equals("waypoints") || name.equals("wp")
            || name.equals("list") || name.equals("sel") || name.equals("this")
            || name.equals("proc") || name.equals("blacklist");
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
