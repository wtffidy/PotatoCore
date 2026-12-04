package com.tato.potatocraft.fabric.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Applies a cached user allowlist to general Baritone dropped-item collection. */
public final class ItemPickupFilterController {
    private static String cachedConfiguration;
    private static Set<String> exactItemIds = Set.of();
    private static List<String> namespacePrefixes = List.of();
    private static boolean allowAll = true;

    private ItemPickupFilterController() {
    }

    /** Returns true for all items by default, or only explicitly configured item IDs. */
    public static boolean shouldPickup(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;

        String configured = ClientConfig.itemPickupFilter;
        if (configured == null || configured.isBlank()
            || configured.equalsIgnoreCase("DEFAULT") || configured.trim().equals("*")) {
            return true;
        }

        refreshCache(configured);
        if (allowAll) return true;

        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT);
        if (exactItemIds.contains(itemId)) return true;
        for (String prefix : namespacePrefixes) {
            if (itemId.startsWith(prefix)) return true;
        }
        return false;
    }

    private static void refreshCache(String configured) {
        if (configured.equals(cachedConfiguration)) return;

        Set<String> exact = new HashSet<>();
        List<String> prefixes = new ArrayList<>();
        for (String entry : configured.split("[,;\\s]+")) {
            String filter = entry.trim().toLowerCase(Locale.ROOT);
            if (filter.isEmpty()) continue;
            if (filter.endsWith(":*")) prefixes.add(filter.substring(0, filter.length() - 1));
            else if (filter.contains(":")) exact.add(filter);
        }

        cachedConfiguration = configured;
        exactItemIds = Set.copyOf(exact);
        namespacePrefixes = List.copyOf(prefixes);
        allowAll = exactItemIds.isEmpty() && namespacePrefixes.isEmpty();
    }
}
