package com.tato.potatocraft.fabric.client.inventory;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.player.LocalPlayer;

/** Reserves empty hotbar slots for temporary automation actions without displacing player items. */
public final class HotbarSlotPolicy {
    private static final int HOTBAR_SIZE = 9;
    private static final Map<String, Integer> RESERVED_SLOTS = new HashMap<>();

    private HotbarSlotPolicy() {
    }

    /** Reserves an empty hotbar slot for one automation owner, reusing its active reservation. */
    public static synchronized int reserveEmptySlot(LocalPlayer player, String owner) {
        if (player == null || owner == null || owner.isBlank()) return -1;

        Integer existing = RESERVED_SLOTS.get(owner);
        if (existing != null) return existing;

        for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
            if (!player.getInventory().getItem(slot).isEmpty() || isReservedByAnotherOwner(slot, owner)) continue;
            RESERVED_SLOTS.put(owner, slot);
            return slot;
        }

        return -1;
    }

    /** Releases a temporary slot reservation after the item has been restored or safely retained. */
    public static synchronized void release(String owner) {
        if (owner != null && !owner.isBlank()) RESERVED_SLOTS.remove(owner);
    }

    private static boolean isReservedByAnotherOwner(int slot, String owner) {
        for (Map.Entry<String, Integer> reservation : RESERVED_SLOTS.entrySet()) {
            if (!reservation.getKey().equals(owner) && reservation.getValue() == slot) return true;
        }
        return false;
    }
}
