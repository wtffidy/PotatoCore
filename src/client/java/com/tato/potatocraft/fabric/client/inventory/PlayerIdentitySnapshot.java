package com.tato.potatocraft.fabric.client.inventory;

import java.util.UUID;

import net.minecraft.client.player.LocalPlayer;

/**
 * Identifies one LocalPlayer instance without retaining the player or its world.
 *
 * <p>The UUID survives respawns, so the instance identity is also captured to ensure
 * inventory restoration revalidates its saved item snapshots after Minecraft replaces
 * the local player object.</p>
 */
public record PlayerIdentitySnapshot(UUID playerId, int instanceIdentity) {
    public static PlayerIdentitySnapshot capture(LocalPlayer player) {
        return new PlayerIdentitySnapshot(player.getUUID(), System.identityHashCode(player));
    }

    public boolean matches(LocalPlayer player) {
        return player != null
            && this.playerId.equals(player.getUUID())
            && this.instanceIdentity == System.identityHashCode(player);
    }
}
