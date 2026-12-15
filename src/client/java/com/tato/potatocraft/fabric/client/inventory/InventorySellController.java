package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.ServerHomeCommandController;
import com.tato.potatocraft.fabric.client.gathering.GatheringInventoryCleanup;
import com.tato.potatocraft.fabric.client.sales.InventoryDeltaTracker;

import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/** Sells only configured gathering-trash stacks through the server's tracked /sellgui menu. */
public final class InventorySellController {
    private static final int FIRST_MAIN_INVENTORY_SLOT = 9;
    private static final int LAST_MAIN_INVENTORY_SLOT = 36;
    private static final int SELL_MENU_WAIT_TICKS = 100;
    private static final int TRANSFER_CONFIRM_TICKS = 12;
    private static final int SELL_MENU_SETTLE_TICKS = 20;
    private static final int SELL_MENU_CLOSE_TICKS = 20;
    private static final int RETRY_COOLDOWN_TICKS = 100;

    private enum State {
        IDLE,
        WAITING_FOR_MENU,
        TRANSFERRING,
        SETTLING,
        WAITING_FOR_CLOSE
    }

    private static State state = State.IDLE;
    private static AbstractContainerMenu sellMenu;
    private static String configuredItemIds = "";
    private static String taskName = "";
    private static int waitTicks;
    private static int nextInventorySlot = FIRST_MAIN_INVENTORY_SLOT;
    private static int pendingInventorySlot = -1;
    private static int pendingInventoryCount;
    private static ItemStack pendingInventoryStack = ItemStack.EMPTY;
    private static int transferredStacks;
    private static int retryCooldownTicks;
    private static String status = "Automatic trash selling idle";

    private InventorySellController() {
    }

    /** Starts /sellgui when a paused gathering task has configured trash to sell. */
    public static boolean start(Minecraft minecraft, String taskName, String configuredItemIds) {
        if (state != State.IDLE) return true;
        if (retryCooldownTicks > 0 || !canStart(minecraft, configuredItemIds)) return false;

        InventoryDeltaTracker.register();
        InventoryDeltaTracker.beginAutomatedSellSession();
        if (!ServerHomeCommandController.sendCommand(minecraft, "sellgui")) {
            InventoryDeltaTracker.cancelAutomatedSellSession();
            retryCooldownTicks = RETRY_COOLDOWN_TICKS;
            status = "Could not send /sellgui; configured trash was left in the inventory.";
            return false;
        }

        InventorySellController.taskName = taskName == null || taskName.isBlank() ? "Gathering" : taskName;
        InventorySellController.configuredItemIds = configuredItemIds;
        sellMenu = null;
        waitTicks = 0;
        nextInventorySlot = FIRST_MAIN_INVENTORY_SLOT;
        pendingInventorySlot = -1;
        pendingInventoryCount = 0;
        pendingInventoryStack = ItemStack.EMPTY;
        transferredStacks = 0;
        state = State.WAITING_FOR_MENU;
        status = InventorySellController.taskName + " paused; opening /sellgui to sell configured trash.";
        return true;
    }

    /** Advances the tracked sell menu without touching unconfigured or protected inventory items. */
    public static void tick(Minecraft minecraft) {
        if (state == State.IDLE) {
            if (retryCooldownTicks > 0) retryCooldownTicks--;
            return;
        }

        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            reset("Automatic selling stopped because the world is unavailable.");
            return;
        }

        if (minecraft.player.isPassenger()) {
            status = "Automatic selling is waiting until the player is on foot.";
            return;
        }

        switch (state) {
            case WAITING_FOR_MENU -> tickWaitingForMenu(minecraft);
            case TRANSFERRING -> tickTransferring(minecraft);
            case SETTLING -> tickSettling(minecraft);
            case WAITING_FOR_CLOSE -> tickWaitingForClose(minecraft);
            case IDLE -> {
                // The idle state is handled before the switch.
            }
        }
    }

    private static boolean canStart(Minecraft minecraft, String configuredItemIds) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.getSingleplayerServer() != null
            || minecraft.gameMode == null
            || minecraft.gui.screen() != null
            || !(minecraft.player.containerMenu instanceof InventoryMenu)
            || configuredItemIds == null || configuredItemIds.isBlank()) {
            return false;
        }

        for (int slot = FIRST_MAIN_INVENTORY_SLOT; slot < Math.min(LAST_MAIN_INVENTORY_SLOT,
            minecraft.player.getInventory().getContainerSize()); slot++) {
            if (GatheringInventoryCleanup.isConfiguredTrashStack(
                minecraft.player.getInventory().getItem(slot),
                configuredItemIds
            )) {
                return true;
            }
        }

        return false;
    }

    private static void tickWaitingForMenu(Minecraft minecraft) {
        AbstractContainerMenu currentMenu = minecraft.player.containerMenu;
        if (currentMenu != minecraft.player.inventoryMenu && InventoryDeltaTracker.isCurrentSellMenu(currentMenu)) {
            sellMenu = currentMenu;
            int externalSlotCount = getExternalSlotCount(sellMenu);
            if (externalSlotCount <= 0) {
                finish(minecraft, "The /sellgui menu had no sell slots; configured trash was left untouched.");
                return;
            }

            state = State.TRANSFERRING;
            waitTicks = 0;
            status = taskName + " opened /sellgui; moving only configured trash stacks into the sell menu.";
            return;
        }

        if (++waitTicks >= SELL_MENU_WAIT_TICKS) {
            InventoryDeltaTracker.cancelAutomatedSellSession();
            retryCooldownTicks = RETRY_COOLDOWN_TICKS;
            finish(minecraft, "The server did not open /sellgui; configured trash was left in the inventory.");
        }
    }

    private static void tickTransferring(Minecraft minecraft) {
        if (minecraft.player.containerMenu != sellMenu) {
            finish(minecraft, transferredStacks > 0
                ? "The sell menu closed after accepting " + transferredStacks + " configured trash stack(s)."
                : "The sell menu closed without accepting configured trash.");
            return;
        }

        if (pendingInventorySlot >= 0) {
            ItemStack current = minecraft.player.getInventory().getItem(pendingInventorySlot);
            boolean moved = current.isEmpty()
                || !ItemStack.isSameItemSameComponents(current, pendingInventoryStack)
                || current.getCount() < pendingInventoryCount;
            if (moved) {
                transferredStacks++;
                pendingInventorySlot = -1;
                pendingInventoryStack = ItemStack.EMPTY;
                waitTicks = 0;
                return;
            }

            if (++waitTicks < TRANSFER_CONFIRM_TICKS) return;
            pendingInventorySlot = -1;
            pendingInventoryStack = ItemStack.EMPTY;
            waitTicks = 0;
        }

        int slotLimit = Math.min(LAST_MAIN_INVENTORY_SLOT, minecraft.player.getInventory().getContainerSize());
        while (nextInventorySlot < slotLimit) {
            int inventorySlot = nextInventorySlot++;
            ItemStack stack = minecraft.player.getInventory().getItem(inventorySlot);
            if (!GatheringInventoryCleanup.isConfiguredTrashStack(stack, configuredItemIds)) continue;

            int menuSlot = getMenuSlotForMainInventory(sellMenu, inventorySlot);
            if (menuSlot < 0 || menuSlot >= sellMenu.slots.size()) continue;

            pendingInventorySlot = inventorySlot;
            pendingInventoryCount = stack.getCount();
            pendingInventoryStack = stack.copy();
            minecraft.gameMode.handleContainerInput(
                sellMenu.containerId,
                menuSlot,
                0,
                ContainerInput.QUICK_MOVE,
                minecraft.player
            );
            waitTicks = 0;
            status = "Submitting " + stack.getHoverName().getString() + " to /sellgui.";
            return;
        }

        state = State.SETTLING;
        waitTicks = 0;
        status = transferredStacks > 0
            ? "Waiting for the server to process " + transferredStacks + " configured trash stack(s)."
            : "No configured trash stack was accepted by /sellgui.";
    }

    private static void tickSettling(Minecraft minecraft) {
        if (minecraft.player.containerMenu != sellMenu) {
            finish(minecraft, transferredStacks > 0
                ? "The server completed the sell menu; checking inventory space before resuming."
                : "The sell menu closed without accepting configured trash.");
            return;
        }

        if (++waitTicks < SELL_MENU_SETTLE_TICKS) return;
        minecraft.player.closeContainer();
        state = State.WAITING_FOR_CLOSE;
        waitTicks = 0;
        status = "Closing /sellgui and handing control back to gathering.";
    }

    private static void tickWaitingForClose(Minecraft minecraft) {
        if (minecraft.player.containerMenu == minecraft.player.inventoryMenu) {
            finish(minecraft, transferredStacks > 0
                ? "Submitted " + transferredStacks + " configured trash stack(s) to /sellgui; checking inventory space and resuming."
                : "No configured trash was accepted by /sellgui; gathering remains paused until space is available.");
            return;
        }

        if (++waitTicks >= SELL_MENU_CLOSE_TICKS) {
            minecraft.player.closeContainer();
            finish(minecraft, "Closed the sell menu after its server response timed out.");
        }
    }

    private static int getExternalSlotCount(AbstractContainerMenu menu) {
        return menu == null ? 0 : Math.max(0, menu.slots.size() - 36);
    }

    private static int getMenuSlotForMainInventory(AbstractContainerMenu menu, int inventorySlot) {
        int externalSlotCount = getExternalSlotCount(menu);
        if (inventorySlot < FIRST_MAIN_INVENTORY_SLOT || inventorySlot >= LAST_MAIN_INVENTORY_SLOT) return -1;
        return externalSlotCount + inventorySlot - FIRST_MAIN_INVENTORY_SLOT;
    }

    private static void finish(Minecraft minecraft, String finalStatus) {
        sellMenu = null;
        configuredItemIds = "";
        taskName = "";
        waitTicks = 0;
        nextInventorySlot = FIRST_MAIN_INVENTORY_SLOT;
        pendingInventorySlot = -1;
        pendingInventoryCount = 0;
        pendingInventoryStack = ItemStack.EMPTY;
        transferredStacks = 0;
        state = State.IDLE;
        status = finalStatus;
        retryCooldownTicks = RETRY_COOLDOWN_TICKS;
    }

    private static void reset(String finalStatus) {
        Minecraft minecraft = Minecraft.getInstance();
        if (sellMenu != null && minecraft.player != null && minecraft.player.containerMenu == sellMenu) {
            minecraft.player.closeContainer();
        }
        InventoryDeltaTracker.cancelAutomatedSellSession();
        finish(minecraft, finalStatus);
    }

    /** Closes an active automated sell menu when its owning gathering task is explicitly stopped. */
    public static void stop(Minecraft minecraft) {
        if (state == State.IDLE) return;
        reset("Automatic trash selling stopped.");
        retryCooldownTicks = 0;
    }

    /** Returns whether an automated sell transaction currently owns the inventory menu. */
    public static boolean isRunning() {
        return state != State.IDLE;
    }

    /** Returns the latest automatic sell status for the activity monitor. */
    public static String getStatus() {
        return status;
    }
}
