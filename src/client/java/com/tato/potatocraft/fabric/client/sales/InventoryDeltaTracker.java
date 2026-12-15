package com.tato.potatocraft.fabric.client.sales;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class InventoryDeltaTracker {
    private static final long TRACKING_WINDOW_MS = 5_000L;
    private static final long SELL_MENU_WAIT_TIMEOUT_MS = 4_000L;
    private static final long SELL_RECEIPT_SESSION_WINDOW_MS = 10_000L;

    private static final Map<Item, Integer> PREVIOUS_PLAYER_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PREVIOUS_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> TRACKED_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PENDING_DIRECT_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> CURRENT_PLAYER_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> CURRENT_GUI_ITEMS = new IdentityHashMap<>();
    private static final Map<Item, Integer> PENDING_SOLD_ITEMS = new IdentityHashMap<>();
    private static final Set<Item> SESSION_TOOLTIP_ITEMS = Collections.newSetFromMap(new IdentityHashMap<>());

    private static AbstractContainerMenu trackedSellMenu;
    private static int pendingSoldCount;
    private static long pendingSoldTimeMs;
    private static long pendingDirectTimeMs;
    private static long sellCommandSentMs;
    private static long lastSellMenuClosedMs;
    private static boolean awaitingSellMenu;
    private static boolean registered;
    private static boolean initialized;

    private InventoryDeltaTracker() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;

        ClientSendMessageEvents.COMMAND.register(InventoryDeltaTracker::onCommand);
        ClientTickEvents.END_CLIENT_TICK.register(InventoryDeltaTracker::tick);
    }

    private static void onCommand(String command) {
        if (command == null || command.isBlank()) {
            return;
        }

        String normalized = command.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        int separator = normalized.indexOf(' ');
        String rootCommand = separator >= 0 ? normalized.substring(0, separator) : normalized;
        if (!rootCommand.equals("sellgui")) {
            return;
        }

        // A new command may only bind one future menu. Previously confirmed pending
        // deltas are retained so a delayed server popup can still complete that sale.
        trackedSellMenu = null;
        awaitingSellMenu = true;
        sellCommandSentMs = System.currentTimeMillis();
        clearActiveSession();
        initialized = false;
    }

    private static void tick(Minecraft client) {
        if (client == null || client.player == null) {
            resetState();
            return;
        }

        long now = System.currentTimeMillis();
        expirePendingItems(now);

        CURRENT_PLAYER_ITEMS.clear();
        for (ItemStack stack : client.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty()) {
                CURRENT_PLAYER_ITEMS.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        AbstractContainerMenu currentMenu = client.player.containerMenu;
        boolean hasExternalMenu = currentMenu != client.player.inventoryMenu;

        if (awaitingSellMenu && trackedSellMenu == null) {
            if (now - sellCommandSentMs > SELL_MENU_WAIT_TIMEOUT_MS) {
                awaitingSellMenu = false;
            } else if (hasExternalMenu) {
                // Bind to this exact menu instance. Replacing or closing it ends the
                // session; a chest opened afterward is never treated as a sell GUI.
                trackedSellMenu = currentMenu;
                awaitingSellMenu = false;
                snapshotInitialSession(client, trackedSellMenu);
                return;
            }
        }

        boolean inTrackedSellMenu = trackedSellMenu != null && currentMenu == trackedSellMenu;
        CURRENT_GUI_ITEMS.clear();
        if (inTrackedSellMenu) {
            snapshotGuiItems(trackedSellMenu, CURRENT_GUI_ITEMS);
            captureTooltipPrices(client, trackedSellMenu);
        }

        if (!initialized) {
            PREVIOUS_PLAYER_ITEMS.clear();
            PREVIOUS_PLAYER_ITEMS.putAll(CURRENT_PLAYER_ITEMS);
            PREVIOUS_GUI_ITEMS.clear();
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

            // Direct inventory removals only count while the bound sell menu is open.
            if (inTrackedSellMenu && playerDelta < 0) {
                PENDING_DIRECT_ITEMS.merge(item, -playerDelta, Integer::sum);
                pendingDirectTimeMs = now;
            }

            int guiIncrease = Math.max(0, guiDelta);
            int pendingDirect = PENDING_DIRECT_ITEMS.getOrDefault(item, 0);
            int transferredToGui = Math.min(guiIncrease, pendingDirect);
            if (transferredToGui > 0) {
                subtract(PENDING_DIRECT_ITEMS, item, transferredToGui);
                TRACKED_GUI_ITEMS.merge(item, transferredToGui, Integer::sum);
            }

            // Removing an item from the sell menu and returning it to player inventory
            // is not a sale. Only unmatched removals become sale candidates.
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
                PENDING_SOLD_ITEMS.merge(item, consumedFromGui, Integer::sum);
                pendingSoldCount += consumedFromGui;
                pendingSoldTimeMs = now;
            }
        }

        PREVIOUS_PLAYER_ITEMS.clear();
        PREVIOUS_PLAYER_ITEMS.putAll(CURRENT_PLAYER_ITEMS);
        PREVIOUS_GUI_ITEMS.clear();
        PREVIOUS_GUI_ITEMS.putAll(CURRENT_GUI_ITEMS);

        if (trackedSellMenu != null && !inTrackedSellMenu) {
            // The tracked menu was closed or replaced. Its final slot delta has already
            // been processed above; disarm before any later chest/container can appear.
            trackedSellMenu = null;
            lastSellMenuClosedMs = now;
            clearActiveSession();
        }
    }

    private static void snapshotInitialSession(Minecraft client, AbstractContainerMenu menu) {
        PREVIOUS_PLAYER_ITEMS.clear();
        for (ItemStack stack : client.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty()) {
                PREVIOUS_PLAYER_ITEMS.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        PREVIOUS_GUI_ITEMS.clear();
        snapshotGuiItems(menu, PREVIOUS_GUI_ITEMS);
        TRACKED_GUI_ITEMS.clear();
        SESSION_TOOLTIP_ITEMS.clear();
        initialized = true;
        captureTooltipPrices(client, menu);
    }

    private static void snapshotGuiItems(AbstractContainerMenu menu, Map<Item, Integer> destination) {
        int externalSlotCount = Math.max(0, menu.slots.size() - 36);
        for (int slotIndex = 0; slotIndex < externalSlotCount; slotIndex++) {
            ItemStack stack = menu.getSlot(slotIndex).getItem();
            if (!stack.isEmpty()) {
                destination.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            destination.merge(carried.getItem(), carried.getCount(), Integer::sum);
        }
    }

    private static void captureTooltipPrices(Minecraft client, AbstractContainerMenu menu) {
        int externalSlotCount = Math.max(0, menu.slots.size() - 36);
        for (int slotIndex = 0; slotIndex < externalSlotCount; slotIndex++) {
            ItemStack stack = menu.getSlot(slotIndex).getItem();
            if (stack.isEmpty() || !SESSION_TOOLTIP_ITEMS.add(stack.getItem())) {
                continue;
            }

            Double unitPrice = SalePriceCache.readTooltipUnitPrice(stack, client.player);
            if (unitPrice != null) {
                SalePriceCache.rememberTooltipPrice(stack.getItem(), unitPrice);
            }
        }
    }

    private static void expirePendingItems(long now) {
        if (pendingSoldCount > 0 && now - pendingSoldTimeMs > TRACKING_WINDOW_MS) {
            pendingSoldCount = 0;
            PENDING_SOLD_ITEMS.clear();
        }
        if (!PENDING_DIRECT_ITEMS.isEmpty() && now - pendingDirectTimeMs > TRACKING_WINDOW_MS) {
            PENDING_DIRECT_ITEMS.clear();
        }
    }

    /** Starts tracking the next sell GUI opened by an automated /sellgui command. */
    public static void beginAutomatedSellSession() {
        onCommand("sellgui");
    }

    /** Cancels a pending automated sell request when the command could not be sent. */
    public static void cancelAutomatedSellSession() {
        if (trackedSellMenu == null) {
            awaitingSellMenu = false;
            sellCommandSentMs = 0L;
            initialized = true;
        }
    }

    /** Returns true only for the exact external menu opened by the tracked /sellgui command. */
    public static boolean isCurrentSellMenu(AbstractContainerMenu menu) {
        return menu != null && trackedSellMenu == menu;
    }

    /** True only while a /sellgui session is open or immediately after its completion. */
    public static boolean isSellSessionActive() {
        long now = System.currentTimeMillis();
        return awaitingSellMenu
            || trackedSellMenu != null
            || (lastSellMenuClosedMs > 0L && now - lastSellMenuClosedMs <= SELL_RECEIPT_SESSION_WINDOW_MS);
    }

    /** Returns item identities and quantities observed leaving the bound sell menu. */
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

    private static void clearActiveSession() {
        PREVIOUS_GUI_ITEMS.clear();
        TRACKED_GUI_ITEMS.clear();
        CURRENT_GUI_ITEMS.clear();
        SESSION_TOOLTIP_ITEMS.clear();
    }

    private static void resetState() {
        PREVIOUS_PLAYER_ITEMS.clear();
        PREVIOUS_GUI_ITEMS.clear();
        TRACKED_GUI_ITEMS.clear();
        PENDING_DIRECT_ITEMS.clear();
        CURRENT_PLAYER_ITEMS.clear();
        CURRENT_GUI_ITEMS.clear();
        PENDING_SOLD_ITEMS.clear();
        SESSION_TOOLTIP_ITEMS.clear();
        trackedSellMenu = null;
        pendingSoldCount = 0;
        pendingSoldTimeMs = 0L;
        pendingDirectTimeMs = 0L;
        sellCommandSentMs = 0L;
        lastSellMenuClosedMs = 0L;
        awaitingSellMenu = false;
        initialized = false;
    }
}
