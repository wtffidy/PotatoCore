package com.tato.potatocraft.fabric.client.sales;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class InventoryDeltaTracker {
    private static final long TRACKING_WINDOW_MS = 2_500L;
    private static final Map<Item, Integer> PREVIOUS_PLAYER_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PREVIOUS_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> TRACKED_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PENDING_DIRECT_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> CURRENT_PLAYER_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> CURRENT_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PENDING_SOLD_ITEMS = new IdentityHashMap<>();

    private static int pendingSoldCount;
    private static long pendingSoldTimeMs;
    private static long pendingDirectTimeMs;
    private static boolean initialized;

    private InventoryDeltaTracker() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(InventoryDeltaTracker::tick);
    }

    private static void tick(Minecraft client) {
        if (client == null || client.player == null) {
            resetState();
            return;
        }

        long now = System.currentTimeMillis();
        if (pendingSoldCount > 0 && now - pendingSoldTimeMs > TRACKING_WINDOW_MS) {
            pendingSoldCount = 0;
            PENDING_SOLD_ITEMS.clear();
        }
        if (!PENDING_DIRECT_ITEMS.isEmpty() && now - pendingDirectTimeMs > TRACKING_WINDOW_MS) {
            PENDING_DIRECT_ITEMS.clear();
        }

        CURRENT_PLAYER_ITEMS.clear();
        for (ItemStack stack : client.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty()) {
                CURRENT_PLAYER_ITEMS.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        AbstractContainerMenu menu = client.player.containerMenu;
        boolean hasExternalMenu = menu != client.player.inventoryMenu;
        CURRENT_GUI_ITEMS.clear();
        if (hasExternalMenu) {
            int externalSlotCount = Math.max(0, menu.slots.size() - 36);
            for (int slotIndex = 0; slotIndex < externalSlotCount; slotIndex++) {
                ItemStack stack = menu.getSlot(slotIndex).getItem();
                if (!stack.isEmpty()) {
                    CURRENT_GUI_ITEMS.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }

            ItemStack carried = menu.getCarried();
            if (!carried.isEmpty()) {
                CURRENT_GUI_ITEMS.merge(carried.getItem(), carried.getCount(), Integer::sum);
            }
        }

        if (!initialized) {
            PREVIOUS_PLAYER_ITEMS.putAll(CURRENT_PLAYER_ITEMS);
            PREVIOUS_GUI_ITEMS.putAll(CURRENT_GUI_ITEMS);
            initialized = true;
            return;
        }

        Set<Item> observedItems = Collections.newSetFromMap(new IdentityHashMap<>());
        observedItems.addAll(PREVIOUS_PLAYER_ITEMS.keySet());
        observedItems.addAll(CURRENT_PLAYER_ITEMS.keySet());
        observedItems.addAll(PREVIOUS_GUI_ITEMS.keySet());
        observedItems.addAll(CURRENT_GUI_ITEMS.keySet());

        for (Item item : observedItems) {
            int previousPlayerCount = PREVIOUS_PLAYER_ITEMS.getOrDefault(item, 0);
            int currentPlayerCount = CURRENT_PLAYER_ITEMS.getOrDefault(item, 0);
            int previousGuiCount = PREVIOUS_GUI_ITEMS.getOrDefault(item, 0);
            int currentGuiCount = CURRENT_GUI_ITEMS.getOrDefault(item, 0);

            int playerDelta = currentPlayerCount - previousPlayerCount;
            int guiDelta = currentGuiCount - previousGuiCount;

            // A player-inventory decrease while a container is open may be an instant
            // sell or a transfer whose destination slot has not synced yet.
            if (hasExternalMenu && playerDelta < 0) {
                PENDING_DIRECT_ITEMS.merge(item, -playerDelta, Integer::sum);
                pendingDirectTimeMs = now;
            }

            // Match player-to-GUI transfers so moving items into /sellgui is not itself
            // counted as a sale. The items become tracked only after entering GUI slots.
            int guiIncrease = Math.max(0, guiDelta);
            int pendingDirect = PENDING_DIRECT_ITEMS.getOrDefault(item, 0);
            int transferredToGui = Math.min(guiIncrease, pendingDirect);
            if (transferredToGui > 0) {
                subtract(PENDING_DIRECT_ITEMS, item, transferredToGui);
                TRACKED_GUI_ITEMS.merge(item, transferredToGui, Integer::sum);
            }

            // If items move back from the GUI into the player inventory, remove that
            // quantity from the tracked GUI amount before treating any remainder as sold.
            int guiDecrease = Math.max(0, -guiDelta);
            int trackedGui = TRACKED_GUI_ITEMS.getOrDefault(item, 0);
            int playerIncrease = Math.max(0, playerDelta);
            int returnedToPlayer = Math.min(guiDecrease, Math.min(playerIncrease, trackedGui));
            if (returnedToPlayer > 0) {
                subtract(TRACKED_GUI_ITEMS, item, returnedToPlayer);
                guiDecrease -= returnedToPlayer;
                trackedGui -= returnedToPlayer;
            }

            int consumedFromGui = Math.min(guiDecrease, trackedGui);
            if (consumedFromGui > 0) {
                subtract(TRACKED_GUI_ITEMS, item, consumedFromGui);
                pendingSoldCount += consumedFromGui;
                PENDING_SOLD_ITEMS.merge(item, consumedFromGui, Integer::sum);
                pendingSoldTimeMs = now;
            }
        }

        PREVIOUS_PLAYER_ITEMS.clear();
        PREVIOUS_PLAYER_ITEMS.putAll(CURRENT_PLAYER_ITEMS);
        PREVIOUS_GUI_ITEMS.clear();
        PREVIOUS_GUI_ITEMS.putAll(CURRENT_GUI_ITEMS);
    }

    /** Returns the exact item identities and quantities removed by the most recent sale. */
    public static Map<Item, Integer> consumeRecentSoldItems() {
        long now = System.currentTimeMillis();
        Map<Item, Integer> soldItems = new IdentityHashMap<>();
        if (pendingSoldCount > 0 && now - pendingSoldTimeMs <= TRACKING_WINDOW_MS) {
            soldItems.putAll(PENDING_SOLD_ITEMS);
        }
        pendingSoldCount = 0;
        PENDING_SOLD_ITEMS.clear();
        if (!PENDING_DIRECT_ITEMS.isEmpty() && now - pendingDirectTimeMs <= TRACKING_WINDOW_MS) {
            PENDING_DIRECT_ITEMS.forEach((item, count) -> soldItems.merge(item, count, Integer::sum));
        }
        PENDING_DIRECT_ITEMS.clear();
        return soldItems;
    }

    public static int consumeRecentSoldCount() {
        return Math.max(1, consumeRecentSoldItems().values().stream().mapToInt(Integer::intValue).sum());
    }

    private static void subtract(Map<Item, Integer> values, Item item, int amount) {
        int remaining = values.getOrDefault(item, 0) - amount;
        if (remaining > 0) {
            values.put(item, remaining);
        } else {
            values.remove(item);
        }
    }

    private static void resetState() {
        PREVIOUS_PLAYER_ITEMS.clear();
        PREVIOUS_GUI_ITEMS.clear();
        TRACKED_GUI_ITEMS.clear();
        PENDING_DIRECT_ITEMS.clear();
        CURRENT_PLAYER_ITEMS.clear();
        CURRENT_GUI_ITEMS.clear();
        pendingSoldCount = 0;
        PENDING_SOLD_ITEMS.clear();
        pendingSoldTimeMs = 0L;
        pendingDirectTimeMs = 0L;
        initialized = false;
    }
}
