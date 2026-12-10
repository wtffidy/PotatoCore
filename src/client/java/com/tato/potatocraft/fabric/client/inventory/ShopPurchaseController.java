package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Purchases replacement copper pickaxes through the configured server shop menu.
 * Slot steps and their expected display names are configurable in PotatoCraft settings.
 */
public final class ShopPurchaseController {
    private static final int MENU_OPEN_TIMEOUT_TICKS = 80;
    private static final int STEP_DELAY_TICKS = 5;
    private static final int PURCHASE_VERIFY_TIMEOUT_TICKS = 80;

    private static boolean running;
    private static int waitTicks;
    private static int stepIndex;
    private static int inventoryPickaxeCountBefore;
    private static String status = "Shop restocking disabled";
    private static ShopState state = ShopState.IDLE;
    private static List<Integer> slotSequence = List.of();
    private static List<String> expectedNames = List.of();

    private ShopPurchaseController() {
    }

    private enum ShopState {
        IDLE,
        WAITING_FOR_MENU,
        CLICKING,
        VERIFYING_PURCHASE
    }

    /** Starts a shop visit when mining needs a replacement copper pickaxe. */
    public static void requestIfNeeded(Minecraft minecraft) {
        if (!ClientConfig.shopPurchaseEnabled || running
            || CobbleSellController.isRunning() || InventoryDumpController.isRunning()
            || minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || minecraft.gui.screen() != null
            || (!AutonomousGatheringController.isMiningActive()
                && !BaritoneFeatureController.isMiningFeatureActive())) {
            return;
        }

        if (!needsCopperPickaxe(minecraft)) {
            status = "Copper pickaxe durability is sufficient.";
            return;
        }

        start(minecraft);
    }

    /** Advances the configured shop command and menu-slot sequence. */
    public static void tick(Minecraft minecraft) {
        if (!running) return;
        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            finish("Shop purchase stopped because the player or world is unavailable.");
            return;
        }

        if (AutoClutchController.isClutchPending()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            failAndStop("Shop purchase stopped for survival protection.");
            return;
        }

        try {
            switch (state) {
                case WAITING_FOR_MENU -> tickWaitingForMenu(minecraft);
                case CLICKING -> tickClicking(minecraft);
                case VERIFYING_PURCHASE -> tickVerifyingPurchase(minecraft);
                case IDLE -> finish("Shop purchase lost its active state.");
            }
        } catch (RuntimeException exception) {
            failAndStop("Shop purchase failed safely: " + exception.getMessage());
        }
    }

    /** Stops the active shop visit and restores temporary navigation settings. */
    public static void stop() {
        if (running) finish("Shop purchase stopped by user.");
    }

    public static boolean isRunning() {
        return running;
    }

    public static String getStatus() {
        return status;
    }

    private static void start(Minecraft minecraft) {
        List<Integer> parsedSlots = parseSlots(ClientConfig.shopPurchaseSlots);
        List<String> parsedNames = parseExpectedNames(ClientConfig.shopPurchaseExpectedNames);
        if (parsedSlots.isEmpty() || parsedSlots.size() != parsedNames.size()) {
            status = "Shop sequence is invalid. Check slots and expected menu names in PotatoCraft settings.";
            return;
        }

        String command = normalizeCommand(ClientConfig.shopPurchaseCommand);
        if (command.isBlank()) {
            status = "Shop command is invalid. Check PotatoCraft settings.";
            return;
        }

        if (minecraft.getSingleplayerServer() != null) {
            status = "Shop restocking requires a multiplayer server.";
            return;
        }

        slotSequence = parsedSlots;
        expectedNames = parsedNames;
        stepIndex = 0;
        waitTicks = 0;
        inventoryPickaxeCountBefore = countCopperPickaxes(minecraft);
        running = true;
        state = ShopState.WAITING_FOR_MENU;

        ClickAutomation.stopAll();
        AutonomousGatheringController.pauseForInventoryDump(minecraft);
        BaritoneFeatureController.pauseForInventoryDump(minecraft);
        BaritoneSettingsGuard.applyTemporaryNavigationProfile();

        try {
            minecraft.player.closeContainer();
            minecraft.player.connection.sendCommand(command);
            status = "Opening " + command + " to restock a copper pickaxe.";
        } catch (RuntimeException exception) {
            finish("Could not open the shop: " + exception.getMessage());
        }
    }

    private static void tickWaitingForMenu(Minecraft minecraft) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            state = ShopState.CLICKING;
            waitTicks = 0;
            status = "Shop opened. Checking menu sequence.";
            tickClicking(minecraft);
            return;
        }

        if (++waitTicks >= MENU_OPEN_TIMEOUT_TICKS) {
            failAndStop("The server did not open the configured shop menu.");
        }
    }

    private static void tickClicking(Minecraft minecraft) {
        if (minecraft.player.containerMenu == minecraft.player.inventoryMenu) {
            if (++waitTicks >= MENU_OPEN_TIMEOUT_TICKS) {
                failAndStop("The shop menu closed before the purchase sequence completed.");
            }
            return;
        }

        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        AbstractContainerMenu menu = minecraft.player.containerMenu;
        int slotIndex = slotSequence.get(stepIndex);
        if (slotIndex < 0 || slotIndex >= menu.slots.size()) {
            failAndStop("Shop slot " + slotIndex + " does not exist in the current menu.");
            return;
        }

        ItemStack menuItem = menu.getSlot(slotIndex).getItem();
        String expectedName = expectedNames.get(stepIndex);
        String actualName = menuItem.isEmpty() ? "" : menuItem.getHoverName().getString().toLowerCase(Locale.ROOT);
        if (menuItem.isEmpty() || !actualName.contains(expectedName.toLowerCase(Locale.ROOT))) {
            failAndStop("Shop safety check failed at slot " + slotIndex + ". Expected '" + expectedName
                + "', found '" + (actualName.isBlank() ? "empty slot" : actualName) + "'. No further clicks were made.");
            return;
        }

        minecraft.gameMode.handleContainerInput(
            menu.containerId,
            slotIndex,
            0,
            ContainerInput.PICKUP,
            minecraft.player
        );

        stepIndex++;
        waitTicks = STEP_DELAY_TICKS;
        if (stepIndex >= slotSequence.size()) {
            state = ShopState.VERIFYING_PURCHASE;
            waitTicks = PURCHASE_VERIFY_TIMEOUT_TICKS;
            status = "Purchase sequence submitted. Verifying copper pickaxe delivery.";
        } else {
            status = "Shop step " + stepIndex + "/" + slotSequence.size()
                + " clicked. Waiting for the next menu state.";
        }
    }

    private static void tickVerifyingPurchase(Minecraft minecraft) {
        if (countCopperPickaxes(minecraft) > inventoryPickaxeCountBefore) {
            if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
                minecraft.player.closeContainer();
            }
            finish("Copper pickaxe purchased and verified. Resuming mining.");
            return;
        }

        if (--waitTicks <= 0) {
            failAndStop("Copper pickaxe purchase could not be verified. Check the shop sequence and available balance.");
        }
    }

    private static boolean needsCopperPickaxe(Minecraft minecraft) {
        int threshold = Math.max(1, Math.min(100, ClientConfig.shopPurchaseDurabilityPercent));
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (!isCopperPickaxe(stack)) continue;
            if (stack.getMaxDamage() <= 0) return false;
            int remainingPercent = (stack.getMaxDamage() - stack.getDamageValue()) * 100 / stack.getMaxDamage();
            if (remainingPercent > threshold) return false;
        }
        return true;
    }

    private static int countCopperPickaxes(Minecraft minecraft) {
        int count = 0;
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (isCopperPickaxe(stack)) count += stack.getCount();
        }
        return count;
    }

    private static boolean isCopperPickaxe(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains("copper pick");
    }

    private static List<Integer> parseSlots(String value) {
        List<Integer> slots = new ArrayList<>();
        if (value == null || value.isBlank() || value.length() > 128) return slots;
        for (String token : value.split(",")) {
            try {
                int slot = Integer.parseInt(token.trim());
                if (slot < 0 || slot > 255) return List.of();
                slots.add(slot);
            } catch (NumberFormatException exception) {
                return List.of();
            }
        }
        return List.copyOf(slots);
    }

    private static List<String> parseExpectedNames(String value) {
        List<String> names = new ArrayList<>();
        if (value == null || value.isBlank() || value.length() > 512) return names;
        for (String token : value.split("\\|", -1)) {
            String name = token.trim();
            if (name.isBlank() || name.length() > 64) return List.of();
            names.add(name);
        }
        return List.copyOf(names);
    }

    private static String normalizeCommand(String value) {
        if (value == null) return "";
        String command = value.trim();
        if (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isBlank() || command.length() > 128 || command.contains("\n") || command.contains("\r")) return "";
        return command;
    }

    private static void failAndStop(String message) {
        finish(message);
        ClickAutomation.stopAll();
        AutonomousGatheringController.stop();
        BaritoneFeatureController.stop();
    }

    private static void finish(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null
            && minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            minecraft.player.closeContainer();
        }
        BaritoneSettingsGuard.restoreTemporaryNavigationProfile();
        running = false;
        state = ShopState.IDLE;
        waitTicks = 0;
        stepIndex = 0;
        inventoryPickaxeCountBefore = 0;
        slotSequence = List.of();
        expectedNames = List.of();
        status = message;
    }
}
