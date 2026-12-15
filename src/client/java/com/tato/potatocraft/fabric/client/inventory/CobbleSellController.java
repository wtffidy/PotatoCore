package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.ServerHomeCommandController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Collects cobblestone from explicitly marked stockpile chests, sells it through the
 * configured server sell GUI, then resumes, returns home, or stops the owning mining task.
 */
public final class CobbleSellController {
    private static final int INVENTORY_SYNC_TICKS = 4;
    private static final int GUI_OPEN_TIMEOUT_TICKS = 80;
    private static final int HOME_TIMEOUT_TICKS = 100;
    private static final int PATH_STALL_LIMIT_TICKS = 240;
    private static final int INTERACTION_DISTANCE_SQUARED = 16;

    private static final SellProcess PROCESS = new SellProcess();
    private static IBaritone registeredBaritone;
    private static boolean running;
    private static SellState state = SellState.IDLE;
    private static String status = "Cobble selling disabled";
    private static List<BlockPos> sourcePoints = List.of();
    private static int sourceIndex;
    private static BlockPos target;
    private static int waitTicks;
    private static int menuSlot;
    private static int chestSlotCount;
    private static int transferSlot = -1;
    private static int transferStackCount;
    private static int inventoryCountBeforeTransfer;
    private static int transferRetries;
    private static int inventoryCountBeforeSell;
    private static int sellGuiTopSlotCount;
    private static int sellSourceSlot = -1;
    private static int sellTargetSlot = -1;
    private static int sellTransferStage;
    private static int sellSourceCountBeforeTransfer;
    private static int sellTargetCountBeforeTransfer;
    private static int pathStallTicks;
    private static Vec3 lastPathPosition;
    private static double lastTargetDistanceSquared = Double.MAX_VALUE;
    private static Vec3 homeStartPosition;
    private static String homeStartDimension = "";
    private static int totalSold;
    private static double totalEstimatedValue;
    private static boolean collectionTrackingActive;
    private static int previousObservedCobbleCount;
    private static int cobbleCollectedSinceAutomationStart;

    private CobbleSellController() {
    }

    private enum SellState {
        IDLE,
        PATHING,
        OPENING,
        WITHDRAWING,
        SELL_GUI_WAIT,
        SELL_GUI,
        SELL_CONFIRM,
        HOME_WAIT
    }

    private static void resetCollectionTracking() {
        collectionTrackingActive = false;
        previousObservedCobbleCount = 0;
        cobbleCollectedSinceAutomationStart = 0;
    }

    /** Checks marked stockpiles and sells only after the active task gathers a new configured amount. */
    public static void requestIfNeeded(Minecraft minecraft) {
        if (!ClientConfig.cobbleSellEnabled) {
            resetCollectionTracking();
            return;
        }

        boolean collectionOwnerActive = ClickAutomation.isLeftEnabled()
            || AutonomousGatheringController.isMiningActive()
            || BaritoneFeatureController.isMiningFeatureActive();
        if (!collectionOwnerActive) {
            resetCollectionTracking();
            return;
        }

        if (running || InventoryDumpController.isRunning() || ShopPurchaseController.isRunning()
            || NearbyLootController.isRunning() || minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gui.screen() != null || minecraft.player.isPassenger()
            || AutoClutchController.isClutchPending()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            return;
        }

        if (ClientConfig.cobbleSellTriggerCount <= 0 && ClientConfig.cobbleSellTriggerValue <= 0.0D) {
            return;
        }

        List<BlockPos> points = InventoryDumpController.getCobbleSalePoints(minecraft);
        if (points.isEmpty()) {
            status = "Cobble selling is enabled. Mark one or more chests as Cobble sale stockpile.";
            return;
        }

        int cobbleCount = countAvailableCobble(minecraft, points);
        if (!collectionTrackingActive) {
            collectionTrackingActive = true;
            previousObservedCobbleCount = cobbleCount;
            cobbleCollectedSinceAutomationStart = 0;
            status = "Monitoring newly gathered cobblestone.";
            return;
        }

        if (cobbleCount > previousObservedCobbleCount) {
            cobbleCollectedSinceAutomationStart += cobbleCount - previousObservedCobbleCount;
        }
        previousObservedCobbleCount = cobbleCount;

        int newlyCollectedCobble = cobbleCollectedSinceAutomationStart;
        double estimatedValue = newlyCollectedCobble * ClientConfig.cobbleSellUnitPrice;
        boolean countReached = ClientConfig.cobbleSellTriggerCount > 0
            && newlyCollectedCobble >= ClientConfig.cobbleSellTriggerCount;
        boolean valueReached = ClientConfig.cobbleSellTriggerValue > 0.0D
            && ClientConfig.cobbleSellUnitPrice > 0.0D
            && estimatedValue >= ClientConfig.cobbleSellTriggerValue;
        if (!countReached && !valueReached) return;

        start(minecraft, points, newlyCollectedCobble, estimatedValue);
    }

    /** Advances chest collection, the sell GUI, and the configured post-sale action. */
    public static void tick(Minecraft minecraft) {
        if (!running) return;
        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            failAndStop("Cobble selling stopped because the player or world is unavailable.");
            return;
        }

        if (AutoClutchController.isClutchPending()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            status = "Cobble selling paused while survival protection is active.";
            return;
        }

        try {
            switch (state) {
                case PATHING -> tickPathing(minecraft);
                case OPENING -> tickOpening(minecraft);
                case WITHDRAWING -> tickWithdrawing(minecraft);
                case SELL_GUI_WAIT -> tickSellGuiWait(minecraft);
                case SELL_GUI -> tickSellGui(minecraft);
                case SELL_CONFIRM -> tickSellConfirm(minecraft);
                case HOME_WAIT -> tickHomeWait(minecraft);
                case IDLE -> failAndStop("Cobble selling lost its active state.");
            }
        } catch (RuntimeException exception) {
            failAndStop("Cobble selling failed safely: " + message(exception));
        }
    }

    /** Stops the active sell trip and releases its temporary Baritone ownership. */
    public static void stop() {
        if (running) finish("Cobble selling stopped by user.");
    }

    /** Releases pathing and the open chest menu when emergency survival controls take priority. */
    public static void stopForSafety() {
        if (running) failAndStop("Cobble selling stopped for emergency survival protection.");
    }

    /** Returns whether this controller currently owns the storage/selling trip. */
    public static boolean isRunning() {
        return running;
    }

    /** Returns a short, live status for the PotatoCraft settings screen and HUD. */
    public static String getStatus() {
        return status;
    }

    /** Returns the current number of cobblestone items in the player's loaded marked stockpiles. */
    public static int getAvailableCobbleCount(Minecraft minecraft) {
        return minecraft == null || minecraft.player == null || minecraft.level == null
            ? 0
            : countAvailableCobble(minecraft, InventoryDumpController.getCobbleSalePoints(minecraft));
    }

    /** Returns the estimated value of cobblestone held in inventory and marked stockpiles. */
    public static double getEstimatedAvailableValue(Minecraft minecraft) {
        return getAvailableCobbleCount(minecraft) * ClientConfig.cobbleSellUnitPrice;
    }

    private static void start(Minecraft minecraft, List<BlockPos> points, int cobbleCount, double estimatedValue) {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (registeredBaritone != baritone) {
                baritone.getPathingControlManager().registerProcess(PROCESS);
                registeredBaritone = baritone;
            }

            AutonomousGatheringController.pauseForInventoryDump(minecraft);
            BaritoneFeatureController.pauseForInventoryDump(minecraft);
            BaritoneSettingsGuard.applyTemporaryNavigationProfile();

            sourcePoints = new ArrayList<>(points);
            sourcePoints.sort(Comparator.comparingDouble(position ->
                minecraft.player.distanceToSqr(Vec3.atCenterOf(position))));
            sourcePoints = List.copyOf(sourcePoints);
            sourceIndex = 0;
            target = sourcePoints.get(0);
            totalSold = 0;
            totalEstimatedValue = 0.0D;
            resetChestTransfer();
            resetPathProgress();
            waitTicks = 0;
            running = true;
            state = SellState.PATHING;
            PROCESS.setTarget(target);
            PROCESS.activate();

            status = "Cobble threshold reached: " + cobbleCount + " items (~"
                + formatMoney(estimatedValue) + "). Travelling to marked stockpiles.";
        } catch (RuntimeException exception) {
            finish("Could not start cobble selling: " + message(exception));
        }
    }

    private static void tickPathing(Minecraft minecraft) {
        if (minecraft.gui.screen() != null) {
            status = "Cobble selling waiting for the open screen to close.";
            return;
        }
        if (target == null || (minecraft.level.hasChunkAt(target)
            && !(minecraft.level.getBlockState(target).getBlock() instanceof ChestBlock))) {
            advanceSource(minecraft);
            return;
        }

        if (minecraft.player.blockPosition().distSqr(target) <= INTERACTION_DISTANCE_SQUARED) {
            BlockInteractionGuard.TargetHit chestHit = BlockInteractionGuard.findVisibleHit(minecraft, target);
            if (chestHit == null) {
                if (++pathStallTicks > PATH_STALL_LIMIT_TICKS) {
                    status = "Cobble stockpile at " + format(target) + " has no visible reachable face. Trying the next stockpile.";
                    advanceSource(minecraft);
                } else {
                    status = "At cobble stockpile range; checking for a clear, reachable face ("
                        + pathStallTicks + "/" + PATH_STALL_LIMIT_TICKS + ").";
                }
                return;
            }

            pathStallTicks = 0;
            state = SellState.OPENING;
            waitTicks = 0;
            minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, chestHit.aimPoint());
            minecraft.gameMode.useItemOn(
                minecraft.player,
                InteractionHand.MAIN_HAND,
                chestHit.hit()
            );
            status = "Opening cobble stockpile at " + format(target) + ".";
            return;
        }

        double distanceSquared = minecraft.player.distanceToSqr(Vec3.atCenterOf(target));
        Vec3 position = minecraft.player.position();
        boolean progressed = lastPathPosition == null
            || position.distanceToSqr(lastPathPosition) >= 0.04D
            || distanceSquared + 0.04D < lastTargetDistanceSquared;
        if (progressed) {
            lastPathPosition = position;
            lastTargetDistanceSquared = distanceSquared;
            pathStallTicks = 0;
        } else {
            pathStallTicks++;
        }

        if (pathStallTicks > PATH_STALL_LIMIT_TICKS) {
            status = "Path to cobble stockpile stalled. Trying the next marked chest.";
            advanceSource(minecraft);
            return;
        }

        status = "Travelling to cobble stockpile " + (sourceIndex + 1) + "/" + sourcePoints.size()
            + " at " + format(target) + ".";
    }

    private static void tickOpening(Minecraft minecraft) {
        if (minecraft.player.containerMenu instanceof ChestMenu chestMenu) {
            chestSlotCount = chestMenu.getContainer().getContainerSize();
            menuSlot = 0;
            state = SellState.WITHDRAWING;
            waitTicks = 0;
            status = "Collecting cobblestone from " + format(target) + ".";
            return;
        }

        if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
            status = "Could not open cobble stockpile at " + format(target) + ".";
            advanceSource(minecraft);
        }
    }

    private static void tickWithdrawing(Minecraft minecraft) {
        if (!(minecraft.player.containerMenu instanceof ChestMenu chestMenu)) {
            status = "Cobble stockpile closed unexpectedly.";
            if (countInventoryCobble(minecraft) > 0) {
                startSellGui(minecraft);
            } else {
                advanceSource(minecraft);
            }
            return;
        }

        if (transferSlot >= 0) {
            if (waitTicks > 0 && --waitTicks > 0) return;

            ItemStack current = chestMenu.getSlot(transferSlot).getItem();
            int currentInventoryCount = countInventoryCobble(minecraft);
            boolean sourceReduced = current.isEmpty() || current.getCount() < transferStackCount;
            boolean inventoryIncreased = currentInventoryCount > inventoryCountBeforeTransfer;
            int completedSlot = transferSlot;
            transferSlot = -1;

            if (sourceReduced || inventoryIncreased) {
                transferRetries = 0;
                menuSlot = current.isEmpty() ? completedSlot + 1 : completedSlot;
            } else if (++transferRetries >= 2) {
                transferRetries = 0;
                menuSlot = completedSlot + 1;
            } else {
                menuSlot = completedSlot;
            }
            return;
        }

        if (!hasInventoryRoomForCobble(minecraft)) {
            minecraft.player.closeContainer();
            startSellGui(minecraft);
            return;
        }

        while (menuSlot < chestSlotCount) {
            ItemStack stack = chestMenu.getSlot(menuSlot).getItem();
            if (stack.isEmpty() || !stack.is(Items.COBBLESTONE)) {
                menuSlot++;
                continue;
            }

            transferSlot = menuSlot;
            transferStackCount = stack.getCount();
            inventoryCountBeforeTransfer = countInventoryCobble(minecraft);
            minecraft.gameMode.handleContainerInput(
                chestMenu.containerId,
                menuSlot,
                0,
                ContainerInput.QUICK_MOVE,
                minecraft.player
            );
            waitTicks = INVENTORY_SYNC_TICKS;
            status = "Taking " + stack.getCount() + " cobblestone from " + format(target) + ".";
            return;
        }

        minecraft.player.closeContainer();
        resetChestTransfer();
        if (countInventoryCobble(minecraft) > 0) {
            startSellGui(minecraft);
        } else {
            advanceSource(minecraft);
        }
    }

    private static void startSellGui(Minecraft minecraft) {
        inventoryCountBeforeSell = countInventoryCobble(minecraft);
        if (inventoryCountBeforeSell <= 0) {
            state = SellState.PATHING;
            return;
        }
        if (minecraft.getSingleplayerServer() != null) {
            failAndStop("The /sellgui command is server-only. Cobble was collected but not sold.");
            return;
        }

        minecraft.player.closeContainer();
        String command = ClientConfig.cobbleSellCommand == null ? "" : ClientConfig.cobbleSellCommand.trim();
        if (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isBlank() || command.length() > 128 || command.contains("\n") || command.contains("\r")) {
            failAndStop("The cobble sell command is invalid. Check PotatoCraft settings.");
            return;
        }

        try {
            minecraft.player.connection.sendCommand(command);
            state = SellState.SELL_GUI_WAIT;
            waitTicks = 0;
            resetSellGuiTransfer();
            status = "Opening " + command + " for " + inventoryCountBeforeSell + " cobblestone (~"
                + formatMoney(inventoryCountBeforeSell * ClientConfig.cobbleSellUnitPrice) + ").";
        } catch (RuntimeException exception) {
            failAndStop("Could not open the cobble sell GUI: " + message(exception));
        }
    }

    private static void tickSellGuiWait(Minecraft minecraft) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            sellGuiTopSlotCount = Math.max(0, minecraft.player.containerMenu.slots.size() - 36);
            resetSellGuiTransfer();
            if (sellGuiTopSlotCount <= 0) {
                failAndStop("The sell GUI has no item input slots. Cobblestone was not moved.");
                return;
            }
            state = SellState.SELL_GUI;
            waitTicks = 0;
            status = "Sell GUI opened. Moving all cobblestone into its input slots.";
            return;
        }

        if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
            failAndStop("The server did not open the configured cobble sell GUI. No items were sold.");
        }
    }

    /**
     * Places each cobblestone stack into an accepting sell-GUI slot.
     * Closing the menu triggers the server-side sale; no GUI button is clicked.
     */
    private static void tickSellGui(Minecraft minecraft) {
        AbstractContainerMenu menu = minecraft.player.containerMenu;
        if (menu == minecraft.player.inventoryMenu) {
            state = SellState.SELL_CONFIRM;
            waitTicks = 0;
            status = "Sell GUI closed. Waiting for the server to process the submitted cobblestone.";
            return;
        }

        if (sellTransferStage == 1) {
            ItemStack carried = menu.getCarried();
            if (carried.is(Items.COBBLESTONE)) {
                int destination = findSellInputSlot(menu, carried, -1);
                if (destination < 0) {
                    returnCarriedCobble(menu, minecraft);
                    if (countInventoryCobble(minecraft) < inventoryCountBeforeSell) {
                        closeSellGuiForBatch(minecraft, "Sell GUI input slots filled; selling this batch before continuing.");
                    } else {
                        failAndStop("The sell GUI has no accepting slot for cobblestone.");
                    }
                    return;
                }

                sellTargetSlot = destination;
                sellTargetCountBeforeTransfer = menu.getSlot(destination).getItem().getCount();
                clickMenuSlot(minecraft, menu, destination);
                sellTransferStage = 2;
                waitTicks = 0;
                status = "Placing cobblestone into the sell GUI.";
                return;
            }

            if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
                failAndStop("Could not pick up a cobblestone stack for the sell GUI.");
            }
            return;
        }

        if (sellTransferStage == 2) {
            ItemStack source = menu.getSlot(sellSourceSlot).getItem();
            ItemStack destination = menu.getSlot(sellTargetSlot).getItem();
            ItemStack carried = menu.getCarried();
            boolean sourceReduced = source.getCount() < sellSourceCountBeforeTransfer;
            boolean destinationReceived = destination.is(Items.COBBLESTONE)
                && destination.getCount() > sellTargetCountBeforeTransfer;

            if (sourceReduced && (destinationReceived || carried.isEmpty())) {
                if (carried.isEmpty()) {
                    resetSellGuiTransfer();
                    waitTicks = 0;
                    return;
                }

                int nextDestination = findSellInputSlot(menu, carried, sellTargetSlot);
                if (nextDestination < 0) {
                    returnCarriedCobble(menu, minecraft);
                    closeSellGuiForBatch(minecraft, "Sell GUI input slots filled; closing to sell the current batch.");
                    return;
                }

                sellTargetSlot = nextDestination;
                sellTargetCountBeforeTransfer = menu.getSlot(nextDestination).getItem().getCount();
                clickMenuSlot(minecraft, menu, nextDestination);
                waitTicks = 0;
                return;
            }

            if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
                if (!carried.isEmpty()) returnCarriedCobble(menu, minecraft);
                failAndStop("The server did not accept the cobblestone stack in the sell GUI.");
            }
            return;
        }

        int sourceSlot = findInventoryCobbleSlot(menu);
        if (sourceSlot < 0) {
            if (!menu.getCarried().isEmpty()) {
                failAndStop("A cobblestone stack is still on the cursor. It was not submitted.");
                return;
            }

            minecraft.player.closeContainer();
            state = SellState.SELL_CONFIRM;
            waitTicks = 0;
            status = "All cobblestone submitted. Closing the sell GUI to trigger the sale.";
            return;
        }

        ItemStack source = menu.getSlot(sourceSlot).getItem();
        int destination = findSellInputSlot(menu, source, -1);
        if (destination < 0) {
            if (countInventoryCobble(minecraft) < inventoryCountBeforeSell) {
                closeSellGuiForBatch(minecraft, "Sell GUI input slots filled; selling the current batch.");
            } else {
                failAndStop("The sell GUI has no empty or accepting slots for cobblestone.");
            }
            return;
        }

        sellSourceSlot = sourceSlot;
        sellSourceCountBeforeTransfer = source.getCount();
        sellTargetSlot = destination;
        sellTargetCountBeforeTransfer = menu.getSlot(destination).getItem().getCount();
        clickMenuSlot(minecraft, menu, sourceSlot);
        sellTransferStage = 1;
        waitTicks = 0;
    }

    private static void tickSellConfirm(Minecraft minecraft) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
                failAndStop("The sell GUI did not close after submitting the cobblestone.");
            }
            return;
        }

        int remaining = countInventoryCobble(minecraft);
        if (remaining >= inventoryCountBeforeSell) {
            failAndStop("The server returned the cobblestone instead of accepting the sale. Check the sell GUI behavior.");
            return;
        }

        confirmSale(minecraft);
    }

    private static void closeSellGuiForBatch(Minecraft minecraft, String message) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            minecraft.player.closeContainer();
        }
        resetSellGuiTransfer();
        state = SellState.SELL_CONFIRM;
        waitTicks = 0;
        status = message;
    }

    private static int findInventoryCobbleSlot(AbstractContainerMenu menu) {
        for (int slot = sellGuiTopSlotCount; slot < menu.slots.size(); slot++) {
            if (menu.getSlot(slot).getItem().is(Items.COBBLESTONE)) return slot;
        }
        return -1;
    }

    private static int findSellInputSlot(AbstractContainerMenu menu, ItemStack stack, int excludedSlot) {
        int emptySlot = -1;
        for (int slot = 0; slot < sellGuiTopSlotCount; slot++) {
            if (slot == excludedSlot) continue;
            Slot menuSlot = menu.getSlot(slot);
            if (!menuSlot.mayPlace(stack)) continue;

            ItemStack existing = menuSlot.getItem();
            if (existing.is(Items.COBBLESTONE) && existing.getCount() < existing.getMaxStackSize()) {
                return slot;
            }
            if (existing.isEmpty() && emptySlot < 0) emptySlot = slot;
        }
        return emptySlot;
    }

    private static void clickMenuSlot(Minecraft minecraft, AbstractContainerMenu menu, int slot) {
        minecraft.gameMode.handleContainerInput(
            menu.containerId,
            slot,
            0,
            ContainerInput.PICKUP,
            minecraft.player
        );
    }

    private static void returnCarriedCobble(AbstractContainerMenu menu, Minecraft minecraft) {
        if (menu.getCarried().isEmpty() || sellSourceSlot < 0 || sellSourceSlot >= menu.slots.size()) return;
        clickMenuSlot(minecraft, menu, sellSourceSlot);
    }

    private static void confirmSale(Minecraft minecraft) {
        int remaining = countInventoryCobble(minecraft);
        int sold = Math.max(0, inventoryCountBeforeSell - remaining);
        totalSold += sold;
        totalEstimatedValue += sold * ClientConfig.cobbleSellUnitPrice;
        playNotification(minecraft);
        status = "Sold " + sold + " cobblestone (~" + formatMoney(sold * ClientConfig.cobbleSellUnitPrice)
            + "). Total: " + totalSold + " (~" + formatMoney(totalEstimatedValue) + ").";

        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            minecraft.player.closeContainer();
        }
        resetSellGuiTransfer();

        if (remaining > 0) {
            startSellGui(minecraft);
            return;
        }

        state = SellState.PATHING;
        waitTicks = 0;
        resetChestTransfer();
        resetPathProgress();
        PROCESS.setTarget(target);
    }

    private static void advanceSource(Minecraft minecraft) {
        if (minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }

        sourceIndex++;
        resetChestTransfer();
        resetPathProgress();
        if (sourceIndex >= sourcePoints.size()) {
            completeRun(minecraft);
            return;
        }

        target = sourcePoints.get(sourceIndex);
        state = SellState.PATHING;
        PROCESS.setTarget(target);
        status = "Moving to cobble stockpile " + (sourceIndex + 1) + "/" + sourcePoints.size() + ".";
    }

    private static void completeRun(Minecraft minecraft) {
        if (totalSold <= 0) {
            finish("Cobble stockpiles checked. No cobblestone was sold.");
            return;
        }

        String action = ClientConfig.cobbleSellAfterAction;
        if (action.equals("STOP")) {
            finish("Cobble sale complete: " + totalSold + " items (~" + formatMoney(totalEstimatedValue) + ").");
            ClickAutomation.stopAll();
            AutonomousGatheringController.stop();
            BaritoneFeatureController.stop();
            return;
        }

        if (action.equals("HOME")) {
            if (!ServerHomeCommandController.sendConfiguredHomeCommand(minecraft)) {
                failAndStop("Cobble sold, but /home could not be sent. Enable the server home command and check its setting.");
                return;
            }
            homeStartPosition = minecraft.player.position();
            homeStartDimension = minecraft.level.dimension().toString();
            state = SellState.HOME_WAIT;
            waitTicks = 0;
            status = "Cobble sale complete. Returning home before resuming mining.";
            return;
        }

        finish("Cobble sale complete: " + totalSold + " items (~" + formatMoney(totalEstimatedValue)
            + "). Resuming the mining task.");
    }

    private static void tickHomeWait(Minecraft minecraft) {
        boolean dimensionChanged = !homeStartDimension.equals(minecraft.level.dimension().toString());
        boolean teleported = minecraft.player.position().distanceToSqr(homeStartPosition) >= 16.0D;
        if (dimensionChanged || teleported) {
            finish("Cobble sale complete. Returned home; resuming the mining task.");
            return;
        }
        if (++waitTicks >= HOME_TIMEOUT_TICKS) {
            failAndStop("Cobble was sold, but the configured home command did not teleport the player.");
            return;
        }
        status = "Waiting for /home after cobble sale.";
    }

    private static void finish(String message) {
        resetCollectionTracking();
        PROCESS.deactivate();
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone.getPathingBehavior().hasPath() || baritone.getPathingBehavior().getInProgress().isPresent()) {
                baritone.getPathingBehavior().cancelEverything();
            }
        } catch (RuntimeException ignored) {
            // Baritone may be unavailable during disconnect or client shutdown.
        }
        BaritoneSettingsGuard.restoreTemporaryNavigationProfile();
        running = false;
        state = SellState.IDLE;
        sourcePoints = List.of();
        sourceIndex = 0;
        target = null;
        resetChestTransfer();
        resetSellGuiTransfer();
        sellGuiTopSlotCount = 0;
        resetPathProgress();
        waitTicks = 0;
        homeStartPosition = null;
        homeStartDimension = "";
        status = message;
    }

    private static void failAndStop(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null
            && minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            minecraft.player.closeContainer();
        }
        finish(message);
        ClickAutomation.stopAll();
        AutonomousGatheringController.stop();
        BaritoneFeatureController.stop();
    }

    private static void resetSellGuiTransfer() {
        sellSourceSlot = -1;
        sellTargetSlot = -1;
        sellTransferStage = 0;
        sellSourceCountBeforeTransfer = 0;
        sellTargetCountBeforeTransfer = 0;
    }

    private static void resetChestTransfer() {
        menuSlot = 0;
        chestSlotCount = 0;
        transferSlot = -1;
        transferStackCount = 0;
        inventoryCountBeforeTransfer = 0;
        transferRetries = 0;
    }

    private static void resetPathProgress() {
        pathStallTicks = 0;
        lastPathPosition = null;
        lastTargetDistanceSquared = Double.MAX_VALUE;
    }

    private static boolean hasInventoryRoomForCobble(Minecraft minecraft) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (stack.isEmpty() || (stack.is(Items.COBBLESTONE) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    private static int countInventoryCobble(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null) return 0;
        int total = 0;
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (stack.is(Items.COBBLESTONE)) total += stack.getCount();
        }
        return total;
    }

    private static int countAvailableCobble(Minecraft minecraft, List<BlockPos> positions) {
        int total = countInventoryCobble(minecraft);
        if (minecraft == null || minecraft.level == null) return total;

        for (BlockPos position : positions) {
            if (!minecraft.level.hasChunkAt(position)
                || !(minecraft.level.getBlockState(position).getBlock() instanceof ChestBlock)
                || !(minecraft.level.getBlockEntity(position) instanceof Container container)) {
                continue;
            }

            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.is(Items.COBBLESTONE)) total += stack.getCount();
            }
        }
        return total;
    }

    private static void playNotification(Minecraft minecraft) {
        if (minecraft != null && minecraft.getSoundManager() != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.3F));
        }
    }

    private static String formatMoney(double amount) {
        return String.format(Locale.ROOT, "$%,.2f", amount);
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static String message(RuntimeException exception) {
        String value = exception.getMessage();
        return value == null || value.isBlank() ? exception.getClass().getSimpleName() : value;
    }

    private static final class SellProcess implements IBaritoneProcess {
        private BlockPos goal;
        private boolean active;

        private void activate() {
            active = true;
        }

        private void deactivate() {
            active = false;
            goal = null;
        }

        private void setTarget(BlockPos target) {
            goal = target;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            if (!active || state != SellState.PATHING || goal == null || Minecraft.getInstance().gui.screen() != null) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            if (calcFailed) {
                return new PathingCommand(new GoalGetToBlock(goal), PathingCommandType.SET_GOAL_AND_PATH);
            }
            return new PathingCommand(new GoalGetToBlock(goal), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // The active sell stage is retained while safety processes take priority.
        }

        @Override
        public double priority() {
            return 99.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft cobble selling";
        }
    }
}
