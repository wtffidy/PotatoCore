package com.tato.potatocraft.fabric.client.inventory;

/** Converts player inventory indices to their corresponding InventoryMenu slot ids. */
public final class InventoryMenuSlotMapper {
    private static final int HOTBAR_INVENTORY_START = 0;
    private static final int HOTBAR_INVENTORY_END = 9;
    private static final int MAIN_INVENTORY_START = 9;
    private static final int MAIN_INVENTORY_END = 36;
    private static final int HOTBAR_MENU_START = 36;
    private static final int ARMOR_INVENTORY_START = 36;
    private static final int ARMOR_INVENTORY_END = 40;
    private static final int OFFHAND_INVENTORY_SLOT = 40;
    private static final int OFFHAND_MENU_SLOT = 45;

    private InventoryMenuSlotMapper() {
    }

    /**
     * Converts an Inventory index into the slot id used by InventoryMenu clicks.
     *
     * @param inventorySlot Player inventory index from 0 through 40.
     * @return InventoryMenu slot id, or -1 when the index is invalid.
     */
    public static int toMenuSlotId(int inventorySlot) {
        if (inventorySlot >= HOTBAR_INVENTORY_START && inventorySlot < HOTBAR_INVENTORY_END) {
            return HOTBAR_MENU_START + inventorySlot;
        }
        if (inventorySlot >= MAIN_INVENTORY_START && inventorySlot < MAIN_INVENTORY_END) {
            return inventorySlot;
        }
        if (inventorySlot >= ARMOR_INVENTORY_START && inventorySlot < ARMOR_INVENTORY_END) {
            return 44 - inventorySlot;
        }
        if (inventorySlot == OFFHAND_INVENTORY_SLOT) {
            return OFFHAND_MENU_SLOT;
        }
        return -1;
    }
}
