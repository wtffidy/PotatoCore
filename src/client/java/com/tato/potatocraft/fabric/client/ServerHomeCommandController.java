package com.tato.potatocraft.fabric.client;

import net.minecraft.client.Minecraft;

/** Sends validated, user-configured server commands for storage and task returns. */
public final class ServerHomeCommandController {
    private ServerHomeCommandController() {
    }

    /** Sends the configured storage/home command when enabled on a multiplayer server. */
    public static boolean sendConfiguredHomeCommand(Minecraft minecraft) {
        return ClientConfig.serverHomeCommandEnabled
            && sendCommand(minecraft, ClientConfig.serverHomeCommand);
    }

    /** Sends a specific configured command without coupling it to the general Home toggle. */
    public static boolean sendCommand(Minecraft minecraft, String configuredCommand) {
        if (minecraft == null
            || minecraft.player == null
            || minecraft.getSingleplayerServer() != null
            || configuredCommand == null) {
            return false;
        }

        String command = configuredCommand.trim();
        if (command.startsWith("/")) {
            command = command.substring(1).trim();
        }

        if (command.isBlank()
            || command.length() > 128
            || command.startsWith("/")
            || command.contains("\n")
            || command.contains("\r")) {
            return false;
        }

        try {
            minecraft.player.connection.sendCommand(command);
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
