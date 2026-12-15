package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.ServerHomeCommandController;
import com.tato.potatocraft.fabric.client.MovementController;

import com.tato.potatocraft.fabric.client.automation.MacroEngine;

import com.tato.potatocraft.fabric.client.automation.ClickAutomation;

import com.tato.potatocraft.fabric.client.baritone.BaritoneCommandController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.cache.IWaypoint;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.food.FoodProperties;

import java.util.Comparator;
import java.util.Set;
import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;

/** Keeps the player fed and stops risky automation when health becomes critical. */
public final class SurvivalController {
    private static final float CRITICAL_HEALTH_RATIO = 0.25F;
    private static final float RECOVERY_RESET_HEALTH_RATIO = 0.50F;
    // Keep enough hunger for natural health regeneration without filling the bar unnecessarily.
    private static final int HEALING_FOOD_THRESHOLD = 18;
    private static final int NORMAL_FOOD_THRESHOLD = 14;
    private static final Set<String> UNSAFE_FOOD_IDS = Set.of(
        "rotten_flesh",
        "spider_eye",
        "poisonous_potato",
        "pufferfish",
        "raw_chicken",
        "chorus_fruit",
        "suspicious_stew",
        "golden_apple",
        "enchanted_golden_apple"
    );
    private static final int FOOD_RETRY_TICKS = 30;
    private static final int NO_FOOD_RETRY_TICKS = 100;
    private static final double NEARBY_HOSTILE_RADIUS = 10.0D;
    private static final double NEARBY_HOSTILE_RADIUS_SQUARED = NEARBY_HOSTILE_RADIUS * NEARBY_HOSTILE_RADIUS;
    private static final double CLOSE_HOSTILE_RADIUS_SQUARED = 8.0D * 8.0D;

    private static boolean homeReturnTriggered;
    private static boolean returningHome;
    private static boolean homeReached;
    private static boolean homeCommandPending;
    private static boolean homeCommandRouteActive;
    private static Vec3 homeCommandStartPosition;
    private static String homeCommandStartDimension = "";
    private static int homeCommandWaitTicks;
    private static final int HOME_COMMAND_WAIT_TICKS = 60;
    private static final double HOME_COMMAND_TELEPORT_DISTANCE_SQUARED = 16.0D;
    private static int homeRouteRetryTicks;
    private static BlockPos homeTarget;
    private static int foodCooldownTicks;
    private static boolean eatingFood;
    private static boolean foodSessionActive;
    private static int foodUseStartCount = -1;
    private static int foodItemsConsumed;
    private static InteractionHand foodHand = InteractionHand.MAIN_HAND;
    private static int originalSelectedSlot = -1;
    private static int foodInventorySlot = -1;
    private static int foodHotbarSlot = -1;
    private static ItemStack displacedHotbarItem = ItemStack.EMPTY;
    private static ItemStack selectedFoodSnapshot = ItemStack.EMPTY;
    private static PlayerIdentitySnapshot foodSwapOwner;
    private static IBaritone registeredBaritone;
    private static EatingPauseProcess eatingPauseProcess;
    private static String status = "Survival checks idle";

    private SurvivalController() {
    }

    /** Runs general survival checks once per client tick. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            reset();
            return;
        }

        LocalPlayer player = minecraft.player;
        rebindFoodSwap(player);
        if (homeCommandPending) {
            boolean dimensionChanged = !homeCommandStartDimension.equals(minecraft.level.dimension().toString());
            boolean teleported = player.position().distanceToSqr(homeCommandStartPosition)
                >= HOME_COMMAND_TELEPORT_DISTANCE_SQUARED;
            if (dimensionChanged || teleported) {
                homeCommandPending = false;
                homeCommandStartPosition = null;
                homeCommandStartDimension = "";
                homeCommandWaitTicks = 0;
                homeReached = true;
                homeTarget = player.blockPosition().immutable();
                homeRouteRetryTicks = 0;
                status = "Server Home command completed. Staying safe until health recovers.";
                showStatus(minecraft, status);
            } else if (++homeCommandWaitTicks >= HOME_COMMAND_WAIT_TICKS) {
                homeCommandPending = false;
                homeCommandStartPosition = null;
                homeCommandStartDimension = "";
                homeCommandWaitTicks = 0;
                if (homeTarget != null) {
                    homeCommandRouteActive = false;
                    returningHome = BaritoneFeatureController.travelToWaypoint("Home");
                    if (!returningHome) homeRouteRetryTicks = 100;
                    status = returningHome
                        ? "No teleport detected. Falling back to the saved Home waypoint."
                        : "Home command did not teleport and the Home waypoint route failed.";
                } else {
                    status = "No teleport confirmed and no Home waypoint is saved. Automation remains stopped.";
                }
                showStatus(minecraft, status);
            }

            if (homeCommandPending) {
                stopEating(minecraft);
                return;
            }
        }

        if (returningHome && homeTarget != null
            && player.blockPosition().distSqr(homeTarget) <= 9.0D) {
            BaritoneFeatureController.stop();
            returningHome = false;
            homeReached = true;
            homeRouteRetryTicks = 0;
            status = "Home reached. Staying safe until health recovers.";
            showStatus(minecraft, status);
        }

        if (returningHome && !BaritoneFeatureController.isAutomationActive()) {
            returningHome = false;
            homeRouteRetryTicks = 100;
            status = "Home route stopped before arrival. Retrying shortly.";
            showStatus(minecraft, status);
        }

        if (homeReached && homeTarget != null
            && player.blockPosition().distSqr(homeTarget) > 64.0D
            && !hasNearbyHostile(minecraft, player)) {
            homeReached = false;
            homeRouteRetryTicks = 20;
            status = "Moved away from Home while recovering. Returning when safe.";
        }

        if (homeReturnTriggered && !returningHome && !homeReached && !homeCommandPending && homeTarget != null) {
            if (homeRouteRetryTicks > 0) {
                homeRouteRetryTicks--;
            } else if (homeCommandRouteActive
                && ServerHomeCommandController.sendConfiguredHomeCommand(minecraft)) {
                beginHomeCommandWait(minecraft);
                status = "Retrying the configured server Home command.";
                showStatus(minecraft, status);
                stopEating(minecraft);
                return;
            } else {
                homeCommandRouteActive = false;
                returningHome = BaritoneFeatureController.travelToWaypoint("Home");
                if (!returningHome) {
                    homeRouteRetryTicks = 100;
                    status = "Home route could not start. Retrying shortly.";
                } else {
                    status = "Retrying the saved Home route.";
                }
            }
        }

        if (homeReturnTriggered && !returningHome
            && player.getHealth() >= player.getMaxHealth() * RECOVERY_RESET_HEALTH_RATIO) {
            homeReturnTriggered = false;
            homeReached = false;
            homeCommandPending = false;
            homeCommandRouteActive = false;
            homeCommandStartPosition = null;
            homeCommandStartDimension = "";
            homeCommandWaitTicks = 0;
            homeTarget = null;
            homeRouteRetryTicks = 0;
            status = "Health recovered. Survival automation resumed.";
        }

        if (ClientConfig.survivalAutoReturnHomeEnabled
            && !homeReturnTriggered
            && player.getMaxHealth() > 0.0F
            && player.getHealth() < player.getMaxHealth() * CRITICAL_HEALTH_RATIO) {
            beginCriticalReturn(minecraft);
        }

        if (returningHome) {
            if (player.isPassenger()) player.stopRiding();
            if (minecraft.gui.screen() != null) minecraft.gui.setScreen(null);
            stopEating(minecraft);
            return;
        }

        if (homeReturnTriggered && minecraft.gui.screen() != null && hasNearbyHostile(minecraft, player)) {
            minecraft.gui.setScreen(null);
        }

        tickAutoEating(minecraft, player);
    }

    /** Returns whether the critical-health safety lockout is active. */
    public static boolean isCriticalHealthMode() {
        return homeReturnTriggered;
    }

    /** Returns whether Baritone is currently routing to the saved Home waypoint. */
    public static boolean isReturningHome() {
        return returningHome;
    }

    /** Returns the current saved Home destination, if one was found. */
    public static BlockPos getHomeTarget() {
        return homeTarget;
    }

    /** Returns the latest survival status for the HUD and settings screen. */
    public static String getStatus() {
        return status;
    }

    /** Clears transient survival state when the client world is unavailable. */
    public static void reset() {
        setEatingPaused(false);
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyUse.setDown(false);
        returningHome = false;
        homeReached = false;
        homeCommandPending = false;
        homeCommandRouteActive = false;
        homeCommandStartPosition = null;
        homeCommandStartDimension = "";
        homeCommandWaitTicks = 0;
        homeRouteRetryTicks = 0;
        homeReturnTriggered = false;
        homeTarget = null;
        foodCooldownTicks = 0;
        eatingFood = false;
        foodSessionActive = false;
        foodUseStartCount = -1;
        LocalPlayer player = minecraft.player;
        if (player != null && player.isUsingItem()) player.stopUsingItem();
        restoreFoodSelection(minecraft);
        status = "Survival checks idle";
    }

    private static void beginCriticalReturn(Minecraft minecraft) {
        homeReturnTriggered = true;
        homeReached = false;
        homeRouteRetryTicks = 0;
        stopAllAutomation(minecraft);
        if (minecraft.player.isPassenger()) minecraft.player.stopRiding();
        if (minecraft.gui.screen() != null) minecraft.gui.setScreen(null);

        IWaypoint home = BaritoneFeatureController.getWaypoints().stream()
            .filter(waypoint -> waypoint.getName().equalsIgnoreCase("Home"))
            .max(Comparator.comparingLong(IWaypoint::getCreationTimestamp))
            .orElse(null);

        homeTarget = home == null ? null : home.getLocation().immutable();
        if (ServerHomeCommandController.sendConfiguredHomeCommand(minecraft)) {
            homeCommandRouteActive = true;
            beginHomeCommandWait(minecraft);
            returningHome = false;
            status = "CRITICAL HEALTH: sent configured server Home command. Waiting for teleport.";
            showStatus(minecraft, status);
            return;
        }

        homeCommandRouteActive = false;
        if (home == null) {
            returningHome = false;
            homeTarget = null;
            status = "CRITICAL HEALTH: automation stopped, but no server Home command or Home waypoint is available.";
            showStatus(minecraft, status);
            return;
        }

        returningHome = BaritoneFeatureController.travelToWaypoint(home.getName());
        if (!returningHome) homeRouteRetryTicks = 100;
        status = returningHome
            ? "CRITICAL HEALTH: returning to Home (" + format(homeTarget) + ")."
            : "CRITICAL HEALTH: Home route failed. Retrying shortly: " + BaritoneFeatureController.getStatus();
        showStatus(minecraft, status);
    }

    private static void beginHomeCommandWait(Minecraft minecraft) {
        homeCommandPending = true;
        homeCommandStartPosition = minecraft.player.position();
        homeCommandStartDimension = minecraft.level.dimension().toString();
        homeCommandWaitTicks = 0;
    }

    private static void stopAllAutomation(Minecraft minecraft) {
        stopEating(minecraft);
        BaritoneCommandController.stopCommandOwnedTask();
        ClickAutomation.stopAll();
        MacroEngine.stop();
        MovementController.reset();
        AutonomousGatheringController.stop();
        BaritoneFeatureController.stop();
    }

    private static void tickAutoEating(Minecraft minecraft, LocalPlayer player) {
        if (AutoClutchController.isClutchPending()) {
            stopEating(minecraft);
            return;
        }

        if (!ClientConfig.survivalAutoEatEnabled) {
            stopEating(minecraft);
            return;
        }

        if (BaritoneFeatureController.managesAutoEatingForActiveFeature()) {
            // Let the current serving finish, but don't start another one from this
            // controller. Record consumption before restoring any temporary inventory swap.
            if (foodSessionActive) {
                if (!matchesSelectedFoodSnapshot(getCurrentFood(player))) {
                    stopEating(minecraft);
                    foodCooldownTicks = FOOD_RETRY_TICKS;
                    status = "Food selection changed during auto-eat handoff; current inventory was preserved.";
                    return;
                }

                if (player.isUsingItem()) {
                    if (!isFood(player.getUseItem())) {
                        stopEating(minecraft);
                        return;
                    }

                    if (!eatingFood) {
                        eatingFood = true;
                        foodUseStartCount = getCurrentFood(player).getCount();
                    } else {
                        recordFoodConsumption(player);
                    }
                    return;
                }

                if (eatingFood) recordFoodConsumption(player);
                stopEating(minecraft);
            } else if (originalSelectedSlot >= 0 || foodInventorySlot >= 9) {
                // Retry a deferred restore after the use-item action or screen has finished unwinding.
                restoreFoodSelection(minecraft);
            }
            return;
        }

        if (BaritoneFeatureController.isAutoEatingActive()) {
            if (foodSessionActive) stopEating(minecraft);
            return;
        }

        if (foodSessionActive) {
            if (!matchesSelectedFoodSnapshot(getCurrentFood(player))) {
                stopEating(minecraft);
                foodCooldownTicks = FOOD_RETRY_TICKS;
                status = "Food selection changed manually; auto-eating stopped.";
                return;
            }

            if (player.isUsingItem()) {
                if (!isFood(player.getUseItem())) {
                    stopEating(minecraft);
                    return;
                }

                if (!eatingFood) {
                    eatingFood = true;
                    foodUseStartCount = getCurrentFood(player).getCount();
                } else {
                    recordFoodConsumption(player);
                }
            } else if (eatingFood) {
                recordFoodConsumption(player);
                eatingFood = false;
            }

            if (!shouldContinueEating(minecraft, player)) {
                boolean ranOutOfFood = !isFood(getCurrentFood(player));
                stopEating(minecraft);
                foodCooldownTicks = ranOutOfFood ? 0 : FOOD_RETRY_TICKS;
                status = "Finished eating";
                return;
            }

            // Keep use held, and explicitly submit another use action once the previous
            // serving has completed. setDown alone does not enqueue a click in 26.3.
            minecraft.options.keyUse.setDown(true);
            setEatingPaused(true);
            if (!player.isUsingItem()) startCurrentFoodUse(minecraft, player);
            return;
        }

        if (originalSelectedSlot >= 0 || foodInventorySlot >= 9) {
            restoreFoodSelection(minecraft);
        }

        if (foodCooldownTicks > 0) {
            foodCooldownTicks--;
            return;
        }

        if (!shouldStartEating(minecraft, player)) return;

        if (!startEating(minecraft, player)) {
            foodCooldownTicks = NO_FOOD_RETRY_TICKS;
            status = "Hungry, but no usable food is available in the inventory.";
        }
    }

    private static boolean shouldStartEating(Minecraft minecraft, LocalPlayer player) {
        return !player.isUsingItem()
            && !player.isPassenger()
            && !player.isInLava()
            && !player.isOnFire()
            && minecraft.gui.screen() == null
            && minecraft.gameMode != null
            && player.canEat(false)
            && !minecraft.options.keyAttack.isDown()
            && !ThreatHandlingController.hasCurrentThreat()
            && !ThreatHandlingController.isRetreating()
            && !hasNearbyHostile(minecraft, player)
            && needsFood(player);
    }

    private static boolean shouldContinueEating(Minecraft minecraft, LocalPlayer player) {
        return ClientConfig.survivalAutoEatEnabled
            && !AutoClutchController.isClutchPending()
            && !player.isPassenger()
            && !player.isInLava()
            && !player.isOnFire()
            && minecraft.gui.screen() == null
            && minecraft.gameMode != null
            && player.canEat(false)
            && !ThreatHandlingController.hasCurrentThreat()
            && !ThreatHandlingController.isRetreating()
            && !hasNearbyHostile(minecraft, player)
            && needsFood(player)
            && isFood(getCurrentFood(player));
    }

    private static int getFoodTarget(LocalPlayer player) {
        return player.getHealth() < player.getMaxHealth()
            ? HEALING_FOOD_THRESHOLD
            : NORMAL_FOOD_THRESHOLD;
    }

    private static boolean needsFood(LocalPlayer player) {
        return player.getFoodData().getFoodLevel() < getFoodTarget(player);
    }

    private static boolean startEating(Minecraft minecraft, LocalPlayer player) {
        Inventory inventory = player.getInventory();
        int foodDeficit = getFoodTarget(player) - player.getFoodData().getFoodLevel();
        int offhandScore = getFoodScore(player.getOffhandItem(), foodDeficit);
        int hotbarFoodSlot = findFoodSlot(inventory, 0, 9, foodDeficit);
        int inventoryFoodSlot = findFoodSlot(inventory, 9, 36, foodDeficit);
        int hotbarScore = hotbarFoodSlot >= 0 ? getFoodScore(inventory.getItem(hotbarFoodSlot), foodDeficit) : -1;
        int inventoryScore = inventoryFoodSlot >= 9 ? getFoodScore(inventory.getItem(inventoryFoodSlot), foodDeficit) : -1;

        foodItemsConsumed = 0;
        if (offhandScore >= hotbarScore && offhandScore >= inventoryScore) {
            if (offhandScore < 0) return false;
            foodHand = InteractionHand.OFF_HAND;
        } else if (hotbarScore >= inventoryScore) {
            if (hotbarFoodSlot < 0) return false;
            originalSelectedSlot = inventory.getSelectedSlot();
            foodHotbarSlot = hotbarFoodSlot;
            inventory.setSelectedSlot(hotbarFoodSlot);
            foodHand = InteractionHand.MAIN_HAND;
        } else {
            if (!(player.containerMenu instanceof InventoryMenu) || minecraft.gui.screen() != null) return false;

            int selectedSlot = inventory.getSelectedSlot();
            int temporaryHotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "survival-auto-eat");
            if (temporaryHotbarSlot < 0) {
                status = "Auto-eat skipped: no empty hotbar slot is available; existing hotbar items were preserved.";
                return false;
            }

            originalSelectedSlot = selectedSlot;
            foodInventorySlot = inventoryFoodSlot;
            foodHotbarSlot = temporaryHotbarSlot;
            displacedHotbarItem = inventory.getItem(foodHotbarSlot).copy();
            foodSwapOwner = PlayerIdentitySnapshot.capture(player);
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                foodInventorySlot,
                foodHotbarSlot,
                ContainerInput.SWAP,
                player
            );
            inventory.setSelectedSlot(foodHotbarSlot);

            if (!isFood(inventory.getItem(foodHotbarSlot))) {
                restoreFoodSelection(minecraft);
                return false;
            }
            foodHand = InteractionHand.MAIN_HAND;
        }

        selectedFoodSnapshot = getCurrentFood(player).copy();
        if (!isFood(selectedFoodSnapshot)) {
            restoreFoodSelection(minecraft);
            return false;
        }

        // Release any Baritone block-break input before the food-use packet is sent.
        // The pause process then owns Baritone until the eating session finishes.
        BaritoneFeatureController.releaseMiningBreakInput(minecraft);
        setEatingPaused(true);
        foodSessionActive = true;
        eatingFood = false;
        foodUseStartCount = -1;
        minecraft.options.keyUse.setDown(true);
        status = "Eating to restore health and maintain regeneration";
        if (startCurrentFoodUse(minecraft, player)) return true;

        stopEating(minecraft);
        return false;
    }

    private static boolean startCurrentFoodUse(Minecraft minecraft, LocalPlayer player) {
        ItemStack food = getCurrentFood(player);
        if (minecraft.gameMode == null || !isFood(food) || player.isUsingItem()) return false;

        int startingCount = food.getCount();
        InteractionResult result = minecraft.gameMode.useItem(player, foodHand);
        if (!result.consumesAction()) return false;

        foodUseStartCount = startingCount;
        eatingFood = true;
        return true;
    }

    private static ItemStack getCurrentFood(LocalPlayer player) {
        return foodHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : player.getMainHandItem();
    }

    private static void recordFoodConsumption(LocalPlayer player) {
        if (foodUseStartCount < 0) return;

        ItemStack currentFood = getCurrentFood(player);
        int remainingCount = currentFood.isEmpty() ? 0 : currentFood.getCount();
        if (remainingCount < foodUseStartCount) {
            foodItemsConsumed += foodUseStartCount - remainingCount;
            foodUseStartCount = remainingCount;
        }
    }

    private static void restoreFoodSelection(Minecraft minecraft) {
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player == null) {
            if (foodInventorySlot >= 9) return;
            clearFoodSelectionState();
            return;
        }

        if (player.isUsingItem() || minecraft.gui.screen() != null) return;

        if (foodInventorySlot >= 9) {
            if (minecraft.gameMode == null || !(player.containerMenu instanceof InventoryMenu)) return;
            ItemStack currentSource = player.getInventory().getItem(foodInventorySlot);
            ItemStack currentHotbar = player.getInventory().getItem(foodHotbarSlot);
            if (ItemStackSnapshotMatcher.matches(currentSource, displacedHotbarItem)
                && matchesSelectedFoodSnapshot(currentHotbar)) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    foodInventorySlot,
                    foodHotbarSlot,
                    ContainerInput.SWAP,
                    player
                );
            } else {
                status = "Food inventory slot changed; preserving the current inventory layout.";
            }
        }

        if (originalSelectedSlot >= 0 && foodHotbarSlot >= 0
            && player.getInventory().getSelectedSlot() == foodHotbarSlot) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
        }

        clearFoodSelectionState();
    }

    private static void rebindFoodSwap(LocalPlayer player) {
        if (player == null || foodInventorySlot < 9 || foodSwapOwner != null && foodSwapOwner.matches(player)) return;

        boolean slotsValid = foodInventorySlot < player.getInventory().getContainerSize()
            && foodHotbarSlot >= 0
            && foodHotbarSlot < 9
            && ItemStackSnapshotMatcher.matches(
                player.getInventory().getItem(foodInventorySlot),
                displacedHotbarItem
            );
        ItemStack hotbarFood = slotsValid
            ? player.getInventory().getItem(foodHotbarSlot)
            : ItemStack.EMPTY;
        if (slotsValid && matchesSelectedFoodSnapshot(hotbarFood)) {
            foodSwapOwner = PlayerIdentitySnapshot.capture(player);
        } else {
            status = "Food swap could not be safely restored after reconnect; inventory was left untouched.";
            clearFoodSelectionState();
        }
    }

    private static boolean matchesSelectedFoodSnapshot(ItemStack current) {
        if (selectedFoodSnapshot.isEmpty()) return false;
        if (current.isEmpty()) return foodItemsConsumed >= selectedFoodSnapshot.getCount();
        if (!ItemStack.isSameItemSameComponents(current, selectedFoodSnapshot)) return false;

        int expectedCount = Math.max(0, selectedFoodSnapshot.getCount() - foodItemsConsumed);
        return current.getCount() == expectedCount
            || current.getCount() == expectedCount - 1;
    }

    private static void clearFoodSelectionState() {
        HotbarSlotPolicy.release("survival-auto-eat");
        originalSelectedSlot = -1;
        foodInventorySlot = -1;
        foodHotbarSlot = -1;
        displacedHotbarItem = ItemStack.EMPTY;
        selectedFoodSnapshot = ItemStack.EMPTY;
        foodSwapOwner = null;
        foodHand = InteractionHand.MAIN_HAND;
        foodUseStartCount = -1;
        foodItemsConsumed = 0;
        foodSessionActive = false;
    }

    /** Stops survival auto-eating and restores its temporary hotbar swap before an emergency action. */
    public static void stopAutoEatingForSafety(Minecraft minecraft) {
        stopEating(minecraft);
    }

    /** Returns whether survival auto-eating currently owns an item-use or inventory swap. */
    public static boolean isAutoEatingActive() {
        return foodSessionActive || eatingFood || originalSelectedSlot >= 0 || foodInventorySlot >= 9;
    }

    private static void stopEating(Minecraft minecraft) {
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player != null && player.isUsingItem()) player.stopUsingItem();
        if (minecraft != null) minecraft.options.keyUse.setDown(false);
        eatingFood = false;
        foodSessionActive = false;
        foodUseStartCount = -1;
        setEatingPaused(false);
        restoreFoodSelection(minecraft);
    }

    private static boolean hasNearbyHostile(Minecraft minecraft, LocalPlayer player) {
        if (minecraft == null || minecraft.level == null || player == null) return false;

        AABB searchArea = player.getBoundingBox().inflate(NEARBY_HOSTILE_RADIUS);
        return !minecraft.level.getEntitiesOfClass(
            Mob.class,
            searchArea,
            mob -> mob.isAlive()
                && mob instanceof Enemy
                && player.distanceToSqr(mob) <= NEARBY_HOSTILE_RADIUS_SQUARED
        ).isEmpty();
    }

    /** Scores food by how closely one serving covers the current hunger deficit. */
    private static int getFoodScore(ItemStack stack, int foodDeficit) {
        if (!isFood(stack)) return -1;
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null) return -1;

        int nutrition = food.nutrition();
        int saturationScore = Math.round(food.saturation() * 100.0F);
        if (nutrition >= foodDeficit) {
            // Prefer the smallest serving that reaches the target, then use saturation as a tiebreaker.
            return 1_000_000 - (nutrition - foodDeficit) * 10_000 + saturationScore;
        }

        // If no single serving can reach the target, prefer the most useful partial serving.
        return nutrition * 10_000 + saturationScore;
    }

    private static int findFoodSlot(Inventory inventory, int startSlot, int endSlot, int foodDeficit) {
        int bestSlot = -1;
        int bestScore = -1;
        for (int slot = startSlot; slot < endSlot; slot++) {
            int score = getFoodScore(inventory.getItem(slot), foodDeficit);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    private static boolean isFood(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.FOOD) || !stack.has(DataComponents.CONSUMABLE)) {
            return false;
        }

        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return !UNSAFE_FOOD_IDS.contains(itemId);
    }

    private static void setEatingPaused(boolean active) {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (registeredBaritone != baritone || eatingPauseProcess == null) {
                registeredBaritone = baritone;
                eatingPauseProcess = new EatingPauseProcess();
                baritone.getPathingControlManager().registerProcess(eatingPauseProcess);
            }
            eatingPauseProcess.setActive(active);
        } catch (RuntimeException ignored) {
            // Eating still works if Baritone is not ready during world join or shutdown.
        }
    }

    private static void showStatus(Minecraft minecraft, String message) {
        if (minecraft != null && minecraft.player != null) {
            minecraft.gui.hud.setOverlayMessage(Component.literal("PotatoCraft: " + message), true);
        }
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static final class EatingPauseProcess implements IBaritoneProcess {
        private volatile boolean active;

        private void setActive(boolean active) {
            this.active = active;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // Resume the interrupted path when the higher-priority threat process releases control.
        }

        @Override
        public double priority() {
            return 95.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft Eating";
        }
    }
}
