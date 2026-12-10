package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.ClientConfig;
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
    private static final int SELL_ACTION_TIMEOUT_TICKS = 300;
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
    private static int sellButtonSlot = -1;
    private static int pathStallTicks;
    private static Vec3 lastPathPosition;
    private static double lastTargetDistanceSquared = Double.MAX_VALUE;
    private static Vec3 homeStartPosition;
    private static String homeStartDimension = "";
    private static int totalSold;
    private static double totalEstimatedValue;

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

    /** Checks the marked stockpiles and begins selling when either configured threshold is met. */
    public static void requestIfNeeded(Minecraft minecraft) {
        if (!ClientConfig.cobbleSellEnabled || running || InventoryDumpController.isRunning()
            || minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gui.screen() != null || minecraft.player.isPassenger()
            || AutoClutchController.isClutchPending()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()
            || (!AutonomousGatheringController.isMiningActive() && !BaritoneFeatureController.isMiningFeatureActive())) {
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
        double estimatedValue = cobbleCount * ClientConfig.cobbleSellUnitPrice;
        boolean countReached = ClientConfig.cobbleSellTriggerCount > 0
            && cobbleCount >= ClientConfig.cobbleSellTriggerCount;
        boolean valueReached = ClientConfig.cobbleSellTriggerValue > 0.0D
            && ClientConfig.cobbleSellUnitPrice > 0.0D
            && estimatedValue >= ClientConfig.cobbleSellTriggerValue;
        if (!countReached && !valueReached) return;

        start(minecraft, points, cobbleCount, estimatedValue);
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
            state = SellState.OPENING;
            waitTicks = 0;
            minecraft.gameMode.useItemOn(
                minecraft.player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false)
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
            sellButtonSlot = -1;
            status = "Opening " + command + " for " + inventoryCountBeforeSell + " cobblestone (~"
                + formatMoney(inventoryCountBeforeSell * ClientConfig.cobbleSellUnitPrice) + ").";
        } catch (RuntimeException exception) {
            failAndStop("Could not open the cobble sell GUI: " + message(exception));
        }
    }

    private static void tickSellGuiWait(Minecraft minecraft) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            state = SellState.SELL_GUI;
            waitTicks = 0;
            status = "Sell GUI opened. Looking for the configured sell button.";
            return;
        }

        if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
            failAndStop("The server did not open the configured cobble sell GUI. No items were sold.");
        }
    }

    private static void tickSellGui(Minecraft minecraft) {
        if (countInventoryCobble(minecraft) < inventoryCountBeforeSell) {
            confirmSale(minecraft);
            return;
        }

        AbstractContainerMenu menu = minecraft.player.containerMenu;
        if (menu == minecraft.player.inventoryMenu) {
            if (++waitTicks >= SELL_ACTION_TIMEOUT_TICKS) {
                failAndStop("The sell GUI closed without a confirmed cobblestone sale.");
            }
            return;
        }

        String buttonName = ClientConfig.cobbleSellGuiButtonText == null
            ? ""
            : ClientConfig.cobbleSellGuiButtonText.trim().toLowerCase(Locale.ROOT);
        if (!buttonName.isEmpty()) {
            int containerSlotCount = Math.max(0, menu.slots.size() - 36);
            for (int slotIndex = 0; slotIndex < containerSlotCount; slotIndex++) {
                ItemStack icon = menu.getSlot(slotIndex).getItem();
                if (icon.isEmpty()) continue;

                String label = icon.getHoverName().getString().toLowerCase(Locale.ROOT);
                if (!label.contains(buttonName)) continue;

                sellButtonSlot = slotIndex;
                minecraft.gameMode.handleContainerInput(
                    menu.containerId,
                    sellButtonSlot,
                    0,
                    ContainerInput.PICKUP,
                    minecraft.player
                );
                state = SellState.SELL_CONFIRM;
                waitTicks = 0;
                status = "Clicked sell action. Waiting for the server to confirm the sale.";
                return;
            }
        }

        if (++waitTicks >= SELL_ACTION_TIMEOUT_TICKS) {
            failAndStop("Sell GUI opened, but no button named '" + ClientConfig.cobbleSellGuiButtonText
                + "' was found. Set the exact button name in PotatoCraft settings.");
        } else {
            status = "Sell GUI open. Waiting for button '" + ClientConfig.cobbleSellGuiButtonText + "'.";
        }
    }

    private static void tickSellConfirm(Minecraft minecraft) {
        if (countInventoryCobble(minecraft) < inventoryCountBeforeSell) {
            confirmSale(minecraft);
            return;
        }

        if (++waitTicks >= GUI_OPEN_TIMEOUT_TICKS) {
            failAndStop("The sell button did not remove any cobblestone. Sale was not confirmed.");
        }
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
        resetPathProgress();
        waitTicks = 0;
        homeStartPosition = null;
        homeStartDimension = "";
        status = message;
    }

    private static void failAndStop(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }
        finish(message);
        AutonomousGatheringController.stop();
        BaritoneFeatureController.stop();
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
