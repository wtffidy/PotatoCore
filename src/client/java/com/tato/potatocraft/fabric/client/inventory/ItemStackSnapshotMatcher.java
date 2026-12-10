package com.tato.potatocraft.fabric.client.inventory;

import net.minecraft.world.item.ItemStack;

/** Compares an inventory slot against a saved item-and-count snapshot before swapping it. */
public final class ItemStackSnapshotMatcher {
    private ItemStackSnapshotMatcher() {
    }

    public static boolean matches(ItemStack current, ItemStack snapshot) {
        if (current.isEmpty() || snapshot.isEmpty()) {
            return current.isEmpty() && snapshot.isEmpty();
        }

        return ItemStack.isSameItemSameComponents(current, snapshot)
            && current.getCount() == snapshot.getCount();
    }
}
