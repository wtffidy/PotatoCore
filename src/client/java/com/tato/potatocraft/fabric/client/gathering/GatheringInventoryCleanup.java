package com.tato.potatocraft.fabric.client.gathering;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Drops only explicitly configured low-value block items when a gathering inventory has no room. */
public final class GatheringInventoryCleanup {
    private GatheringInventoryCleanup() {
    }

    /**
     * Drops configured BlockItems from the main inventory only.
     * Enchanted, named, damaged, food, and non-block items are never eligible.
     */
    public static int dropConfiguredTrash(Minecraft minecraft, boolean enabled, String configuredItemIds) {
        if (!enabled || minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || minecraft.gui.screen() != null
            || minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            return 0;
        }

        if (parseItemIds(configuredItemIds).isEmpty()) return 0;

        int droppedStacks = 0;
        int slotLimit = Math.min(36, minecraft.player.getInventory().getContainerSize());
        for (int slot = 9; slot < slotLimit; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (!isConfiguredTrashStack(stack, configuredItemIds)) continue;

            // InventoryMenu slots 9-35 map directly to the player's main inventory.
            minecraft.gameMode.handleContainerInput(
                minecraft.player.inventoryMenu.containerId,
                slot,
                1,
                ContainerInput.THROW,
                minecraft.player
            );
            droppedStacks++;
            if (droppedStacks >= 8) break;
        }

        return droppedStacks;
    }

    /** Returns true only for an explicitly configured, safe-to-discard block stack. */
    public static boolean isConfiguredTrashStack(ItemStack stack, String configuredItemIds) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem) || isProtected(stack)) {
            return false;
        }

        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT);
        return parseItemIds(configuredItemIds).contains(itemId);
    }

    private static Set<String> parseItemIds(String configuredItemIds) {
        if (configuredItemIds == null || configuredItemIds.isBlank()) return Set.of();

        Set<String> result = new HashSet<>();
        for (String entry : configuredItemIds.split(",")) {
            String itemId = entry.trim().toLowerCase(Locale.ROOT);
            if (itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) result.add(itemId);
        }
        return Set.copyOf(result);
    }

    private static boolean isProtected(ItemStack stack) {
        return stack.isDamageableItem()
            || stack.isEnchanted()
            || stack.has(DataComponents.CUSTOM_NAME)
            || stack.has(DataComponents.LORE)
            || stack.has(DataComponents.FOOD)
            || stack.has(DataComponents.CONSUMABLE);
    }
}
