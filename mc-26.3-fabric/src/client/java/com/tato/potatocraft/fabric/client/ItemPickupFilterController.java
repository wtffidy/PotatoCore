package com.tato.potatocraft.fabric.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/** Applies the user's allowlist to general Baritone dropped-item collection. */
public final class ItemPickupFilterController {
    private ItemPickupFilterController() {
    }

    /** Returns true for all items by default, or only explicitly configured item IDs. */
    public static boolean shouldPickup(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }

        String configured = ClientConfig.itemPickupFilter;
        if (configured == null || configured.isBlank()
            || configured.equalsIgnoreCase("DEFAULT")
            || configured.trim().equals("*")) {
            return true;
        }

        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT);
        for (String entry : configured.split("[,;\\s]+")) {
            String filter = entry.trim().toLowerCase(Locale.ROOT);
            if (filter.equals(itemId) || (filter.endsWith(":*") && itemId.startsWith(filter.substring(0, filter.length() - 1)))) {
                return true;
            }
        }

        return false;
    }
}
