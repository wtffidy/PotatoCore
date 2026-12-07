package com.tato.potatocraft.fabric.client.gathering;

import com.tato.potatocraft.fabric.client.ClientConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;

import java.util.List;
import java.util.Locale;

/** Applies the configured item allowlist to Baritone's crop-farm pickup goals. */
public final class FarmPickupFilterController {
    private FarmPickupFilterController() {
    }

    /** Returns whether an eligible crop drop can fit in the player's non-equipment inventory. */
    public static boolean hasInventorySpaceForFarmDrops(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null) {
            return false;
        }

        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()
                || (shouldPickupCropItem(stack.getItem()) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }

        return false;
    }

    /** Checks the built-in crop loot set without depending on Baritone's private list. */
    public static boolean shouldPickupCropItem(Item item) {
        if (item == null) {
            return false;
        }

        String configured = ClientConfig.farmPickupFilter;
        if (configured != null && !configured.isBlank() && !configured.equalsIgnoreCase("DEFAULT")) {
            return shouldPickup(item, List.of());
        }

        String itemId = BuiltInRegistries.ITEM.getKey(item).toString().toLowerCase(Locale.ROOT);
        return switch (itemId) {
            case "minecraft:beetroot_seeds", "minecraft:beetroot",
                "minecraft:melon_seeds", "minecraft:melon_slice", "minecraft:melon",
                "minecraft:wheat_seeds", "minecraft:wheat",
                "minecraft:pumpkin_seeds", "minecraft:pumpkin",
                "minecraft:potato", "minecraft:carrot", "minecraft:nether_wart",
                "minecraft:cocoa_beans", "minecraft:sugar_cane", "minecraft:bamboo",
                "minecraft:cactus" -> true;
            default -> false;
        };
    }

    /** Keeps Baritone's built-in crop list by default, or applies an explicit item-ID allowlist. */
    public static boolean shouldPickup(Object candidate, List<?> defaultPickupItems) {
        if (!(candidate instanceof Item item)) {
            return false;
        }

        String configured = ClientConfig.farmPickupFilter;
        if (configured == null || configured.isBlank() || configured.equalsIgnoreCase("DEFAULT")) {
            return defaultPickupItems != null && defaultPickupItems.contains(item);
        }
        if (configured.trim().equals("*")) {
            return true;
        }

        String itemId = BuiltInRegistries.ITEM.getKey(item).toString().toLowerCase(Locale.ROOT);
        for (String entry : configured.split("[,;\\s]+")) {
            if (entry.trim().equalsIgnoreCase(itemId)) {
                return true;
            }
        }
        return false;
    }
}
