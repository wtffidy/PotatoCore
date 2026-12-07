package com.tato.potatocraft.fabric.client;

import net.minecraft.client.Minecraft;

/** Sends the user's optional server-side home command for storage travel and critical-health returns. */
public final class ServerHomeCommandController {
    private ServerHomeCommandController() {
    }

    /** Sends the configured command when enabled and connected to a multiplayer server. */
    public static boolean sendConfiguredHomeCommand(Minecraft minecraft) {
        if (!ClientConfig.serverHomeCommandEnabled
            || minecraft == null
            || minecraft.player == null
            || minecraft.getSingleplayerServer() != null) {
            return false;
        }

        String command = ClientConfig.serverHomeCommand == null
            ? ""
            : ClientConfig.serverHomeCommand.trim();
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
