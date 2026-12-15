package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.MovementController;
import com.tato.potatocraft.fabric.client.automation.HorseWaypointController;

import com.tato.potatocraft.fabric.client.automation.MacroEngine;

import com.tato.potatocraft.fabric.client.automation.ClickAutomation;

import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.baritone.BaritonePathingState;
import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;
import com.mojang.logging.LogUtils;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;

import org.slf4j.Logger;

/** Handles server-compatible death recovery, including Opolis Utilities Death Stones. */
public final class DeathRecoveryController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int RESPAWN_DELAY_TICKS = 20;
    private static final int RESPAWN_RETRY_INTERVAL_TICKS = 40;
    private static final int RECOVERY_SETTLE_TICKS = 10;
    private static final int RECOVERY_SETTLE_TIMEOUT_TICKS = 100;
    private static final int DEATH_STONE_SEARCH_TIMEOUT_TICKS = 80;
    private static final int DEATH_STONE_INVENTORY_SYNC_DELAY_TICKS = 10;
    private static final int DEATH_STONE_USE_RETRY_INTERVAL_TICKS = 10;
    private static final int TELEPORT_TIMEOUT_TICKS = 160;
    private static final int DEATH_ITEM_PICKUP_RADIUS = 8;
    private static final int PICKUP_EMPTY_TIMEOUT_TICKS = 20;
    private static final int PICKUP_TARGET_TIMEOUT_TICKS = 30;
    private static final int PICKUP_RETRY_COOLDOWN_TICKS = 10;
    private static final int PICKUP_MAX_FAILED_ATTEMPTS = 3;
    private static final int PICKUP_REFRESH_INTERVAL_TICKS = 5;
    private static final int PICKUP_GROUND_STABLE_TICKS = 3;
    private static final int PICKUP_PATH_RETRY_COOLDOWN_TICKS = 20;
    private static final int PICKUP_PATH_STALL_TIMEOUT_TICKS = 100;
    private static final int PICKUP_OVERALL_TIMEOUT_TICKS = 1200;
    private static final int DEATH_STONE_SEARCH_RADIUS = 10;
    private static final int DEATH_STONE_SWAP_RETRY_TIMEOUT_TICKS = 40;
    private static final double DEATH_STONE_TELEPORT_ARRIVAL_DISTANCE_SQUARED = 16.0D;
    private static final double PICKUP_HOSTILE_DETECTION_RADIUS = 16.0D;
    private static final double PICKUP_HOSTILE_DETECTION_RADIUS_SQUARED =
        PICKUP_HOSTILE_DETECTION_RADIUS * PICKUP_HOSTILE_DETECTION_RADIUS;
    private static final double PICKUP_ALLOWED_SEARCH_RADIUS_MARGIN = 4.0D;
    private static final double PICKUP_PROGRESS_MOVEMENT_SQUARED = 0.04D;
    private static final double PICKUP_TARGET_INTERACTION_MARGIN = 0.15D;
    private static final double STABLE_GROUND_VERTICAL_VELOCITY = 0.08D;
    private static final String DEATH_STONE_NAMESPACE = "opolisutilities";
    private static final String DEATH_STONE_PATH = "death_stone";
    private static final int NO_WORLD_TIMEOUT_TICKS = 200;
    private enum RecoveryState {
        IDLE,
        WAITING_FOR_RESPAWN,
        FINDING_DEATH_STONE,
        WAITING_FOR_TELEPORT,
        PICKING_UP_DEATH_ITEMS,
        SETTLING_AFTER_RECOVERY
    }

    private static RecoveryState state = RecoveryState.IDLE;
    private static ItemPickupProcess pickupProcess;
    private static IBaritone pickupBaritone;
    private static BlockPos deathPosition;
    private static String deathDimension;
    private static boolean respawnRequested;
    private static boolean deathStonePickupStarted;
    private static int respawnRetryTicks;
    private static int deathStoneUseRetryTicks;
    private static int deathStoneSwapRetryTicks;
    private static int stableGroundTicks;
    private static BlockPos lastStablePosition;
    private static String pendingFinishStatus = "Recovery complete";
    private static int tickCounter;
    private static int noWorldTicks;
    private static int originalSelectedSlot = -1;
    private static int deathStoneHotbarSlot = -1;
    private static int deathStoneInventorySlot = -1;
    private static ItemStack displacedDeathStoneHotbarItem = ItemStack.EMPTY;
    private static PlayerIdentitySnapshot deathStoneSwapOwner;
    private static volatile String status = "Idle";

    private DeathRecoveryController() {
    }

    private static void resetRecoveryState() {
        state = RecoveryState.IDLE;
        deathPosition = null;
        deathDimension = null;
        respawnRequested = false;
        deathStonePickupStarted = false;
        respawnRetryTicks = 0;
        deathStoneUseRetryTicks = 0;
        deathStoneSwapRetryTicks = 0;
        stableGroundTicks = 0;
        lastStablePosition = null;
        tickCounter = 0;
        noWorldTicks = 0;
        pendingFinishStatus = "Recovery complete";
    }

    /** Advances respawn, Death Stone return, and optional death-drop recovery. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null) {
            return;
        }

        try {
            tickInternal(minecraft);
        } catch (RuntimeException exception) {
            stopPickupProcess();
            restoreSelectedSlot(minecraft.player);
            BaritoneSettingsGuard.restore();
            AutonomousGatheringController.cancelDeathResume();
            resetRecoveryState();
            LOGGER.error("Death recovery failed; the recovery state was reset.", exception);
            status = "Death recovery stopped: "
                + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage());
        }
    }

    private static void tickInternal(Minecraft minecraft) {
        if (minecraft.gui.screen() instanceof DeathScreen) {
            captureDeath(minecraft);
            if (ClientConfig.autoRespawnEnabled && minecraft.player != null) {
                respawnRetryTicks++;
                if (!respawnRequested && respawnRetryTicks >= RESPAWN_DELAY_TICKS
                    || respawnRequested && respawnRetryTicks >= RESPAWN_RETRY_INTERVAL_TICKS) {
                    boolean retry = respawnRequested;
                    respawnRequested = true;
                    respawnRetryTicks = 0;
                    minecraft.player.respawn();
                    minecraft.gui.setScreen(null);
                    status = retry ? "Respawn request retried..." : "Respawning...";
                }
            }
            return;
        }

        if (state == RecoveryState.IDLE) {
            noWorldTicks = 0;
            if (minecraft.player != null && minecraft.level != null) {
                restoreSelectedSlot(minecraft.player);
            }
            return;
        }

        if (minecraft.player == null || minecraft.level == null) {
            if (++noWorldTicks >= NO_WORLD_TIMEOUT_TICKS) {
                stopPickupProcess();
                BaritoneSettingsGuard.restore();
                resetRecoveryState();
                AutonomousGatheringController.cancelDeathResume();
                status = "Death recovery stopped because the world was closed; pending inventory restoration was preserved";
            }
            return;
        }

        noWorldTicks = 0;
        LocalPlayer player = minecraft.player;
        tickCounter++;

        switch (state) {
            case WAITING_FOR_RESPAWN -> {
                if (!player.isAlive() || player.getHealth() <= 0.0F) {
                    if (ClientConfig.autoRespawnEnabled && ++respawnRetryTicks >= RESPAWN_RETRY_INTERVAL_TICKS) {
                        respawnRetryTicks = 0;
                        respawnRequested = true;
                        player.respawn();
                        status = "Respawn request retried...";
                    }
                    return;
                }

                respawnRetryTicks = 0;
                // A second death may have interrupted a Death Stone swap; restore it on the live inventory.
                restoreSelectedSlot(player);
                SurvivalController.stopAutoEatingForSafety(minecraft);
                state = RecoveryState.FINDING_DEATH_STONE;
                tickCounter = 0;
                status = "Looking for the Death Stone";
            }
            case FINDING_DEATH_STONE -> {
                restoreSelectedSlot(player);
                findAndUseDeathStone(minecraft, player);
            }
            case WAITING_FOR_TELEPORT -> verifyDeathStoneTeleport(minecraft, player);
            case PICKING_UP_DEATH_ITEMS -> updateDeathItemPickup();
            case SETTLING_AFTER_RECOVERY -> settleAfterRecovery(player);
            case IDLE -> {
            }
        }
    }

    /** Stops recovery and releases any temporary item-pickup process. */
    public static void reset() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        boolean pendingInventoryRestore = deathStoneInventorySlot >= 9;

        stopPickupProcess();
        AutonomousGatheringController.cancelDeathResume();
        restoreSelectedSlot(player);
        BaritoneSettingsGuard.restore();
        resetRecoveryState();

        status = player == null && pendingInventoryRestore
            ? "Idle; pending Death Stone inventory restoration preserved for reconnect"
            : "Idle";
    }

    /** Returns the current death-recovery status for the Threats tab. */
    public static String getStatus() {
        return status;
    }

    /** Returns whether a death-recovery sequence is active. */
    public static boolean isRunning() {
        return state != RecoveryState.IDLE || originalSelectedSlot >= 0 || deathStoneInventorySlot >= 0;
    }

    /** Prevents ordinary client automation from running while the player is awaiting respawn. */
    public static boolean isWaitingForRespawn() {
        return state == RecoveryState.WAITING_FOR_RESPAWN;
    }

    /** Forces item recovery to replace any path left behind by a higher-priority threat process. */
    public static void notifyThreatPathingReleased() {
        if (pickupProcess != null && pickupProcess.isActive()) {
            pickupProcess.requestPathRefresh();
        }
    }

    private static void captureDeath(Minecraft minecraft) {
        if (state == RecoveryState.WAITING_FOR_RESPAWN || minecraft.player == null || minecraft.level == null) return;

        boolean preserveOriginalTarget = deathPosition != null
            && deathDimension != null
            && (state == RecoveryState.FINDING_DEATH_STONE
                || state == RecoveryState.WAITING_FOR_TELEPORT
                || state == RecoveryState.PICKING_UP_DEATH_ITEMS);

        stopPickupProcess();
        // The death screen blocks inventory swaps; preserve the snapshot until the next live inventory tick.
        restoreSelectedSlot(minecraft.player);
        ClickAutomation.stopAll();
        MacroEngine.stop();
        MovementController.reset();
        AutonomousGatheringController.suspendForDeath();
        BaritoneFeatureController.suspendForDeath();
        HorseWaypointController.reset(minecraft);
        AutoClutchController.reset();
        ThreatHandlingController.reset();
        BaritoneSettingsGuard.restore();

        noWorldTicks = 0;
        if (!preserveOriginalTarget) {
            deathPosition = minecraft.player.blockPosition();
            deathDimension = minecraft.level.dimension().toString();
        } else {
            LOGGER.warn("A second death occurred during recovery; preserving the original death target at {} in {}.",
                deathPosition, deathDimension);
        }

        state = RecoveryState.WAITING_FOR_RESPAWN;
        tickCounter = 0;
        respawnRequested = false;
        respawnRetryTicks = 0;
        deathStonePickupStarted = false;
        deathStoneUseRetryTicks = 0;
        deathStoneSwapRetryTicks = 0;
        stableGroundTicks = 0;
        lastStablePosition = null;
        status = preserveOriginalTarget
            ? (ClientConfig.autoRespawnEnabled
                ? "Died again during recovery; keeping the original death target and respawning shortly..."
                : "Died again during recovery; keeping the original death target")
            : (ClientConfig.autoRespawnEnabled ? "Respawning shortly..." : "Waiting for manual respawn");
    }

    private static void findAndUseDeathStone(Minecraft minecraft, LocalPlayer player) {
        if (!ClientConfig.deathStoneRecoveryEnabled) {
            finish("Death Stone recovery is disabled");
            return;
        }

        if (deathStoneUseRetryTicks > 0) {
            deathStoneUseRetryTicks--;
            return;
        }

        if (minecraft.gameMode == null) {
            if (tickCounter > DEATH_STONE_SEARCH_TIMEOUT_TICKS) {
                finish("Death Stone recovery timed out while waiting for the game connection");
            }
            return;
        }

        // Dismiss chat/options screens too; closeContainer cannot close every non-container GUI.
        if (minecraft.gui.screen() != null) minecraft.gui.setScreen(null);
        if (!(player.containerMenu instanceof InventoryMenu)) {
            player.closeContainer();
            if (tickCounter > DEATH_STONE_SEARCH_TIMEOUT_TICKS) {
                finish("Death Stone recovery timed out while waiting for the inventory screen");
            }
            return;
        }

        int stoneSlot = findDeathStoneSlot(player);
        if (stoneSlot < 0) {
            if (tickCounter < DEATH_STONE_INVENTORY_SYNC_DELAY_TICKS) return;

            if (pickupProcess != null && pickupProcess.isInventoryFull()) {
                finish(pickupProcess.getStatus());
                return;
            }

            if (tickCounter > DEATH_STONE_SEARCH_TIMEOUT_TICKS) {
                finish("Death Stone not found. Check the server's Death Stone setting.");
                return;
            }

            if (pickupProcess != null && pickupProcess.isActive()) {
                status = "Picking up the Death Stone at spawn";
                return;
            }

            if (deathStonePickupStarted) {
                finish("Death Stone not found. Check the server's Death Stone setting.");
                return;
            }

            if (!startPickupProcess(stack -> isDeathStone(stack), DEATH_STONE_SEARCH_RADIUS,
                player.blockPosition(), minecraft.level.dimension().toString())) return;

            deathStonePickupStarted = true;
            status = "Searching for the Death Stone at spawn";
            return;
        }

        if (pickupProcess != null && pickupProcess.isActive()) stopPickupProcess();

        int originalSlot = player.getInventory().getSelectedSlot();
        int hotbarSlot = stoneSlot < 9
            ? stoneSlot
            : HotbarSlotPolicy.reserveEmptySlot(player, "death-stone");
        if (hotbarSlot < 0) {
            finish("Death Stone found, but no empty hotbar slot is available; existing hotbar items were preserved.");
            return;
        }

        deathStoneHotbarSlot = hotbarSlot;
        originalSelectedSlot = originalSlot;

        if (stoneSlot >= 9) {
            deathStoneInventorySlot = stoneSlot;
            deathStoneSwapOwner = PlayerIdentitySnapshot.capture(player);
            displacedDeathStoneHotbarItem = player.getInventory().getItem(hotbarSlot).copy();
            minecraft.gameMode.handleContainerInput(
                player.containerMenu.containerId,
                stoneSlot,
                hotbarSlot,
                ContainerInput.SWAP,
                player
            );
        }

        ItemStack stone = player.getInventory().getItem(hotbarSlot);
        if (!isDeathStone(stone)) {
            restoreSelectedSlot(player);
            if (stoneSlot >= 9 && ++deathStoneSwapRetryTicks >= DEATH_STONE_SWAP_RETRY_TIMEOUT_TICKS) {
                finish("Could not move the Death Stone to the hotbar after repeated inventory swap attempts");
            } else if (tickCounter > DEATH_STONE_SEARCH_TIMEOUT_TICKS) {
                finish("Could not move the Death Stone to the hotbar");
            }
            return;
        }

        deathStoneSwapRetryTicks = 0;
        player.getInventory().setSelectedSlot(hotbarSlot);
        InteractionResult useResult = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        if (!useResult.consumesAction()) {
            restoreSelectedSlot(player);
            deathStoneUseRetryTicks = DEATH_STONE_USE_RETRY_INTERVAL_TICKS;
            status = "Death Stone use was not accepted; retrying";
            if (tickCounter > DEATH_STONE_SEARCH_TIMEOUT_TICKS) {
                finish("Death Stone use was repeatedly rejected by the server");
            }
            return;
        }

        deathStoneUseRetryTicks = 0;
        state = RecoveryState.WAITING_FOR_TELEPORT;
        tickCounter = 0;
        status = "Using Death Stone to return to your death location";
    }

    private static void verifyDeathStoneTeleport(Minecraft minecraft, LocalPlayer player) {
        boolean reachedDeathLocation = deathDimension != null
            && minecraft.level.dimension().toString().equals(deathDimension)
            && deathPosition != null
            && player.blockPosition().distSqr(deathPosition) <= DEATH_STONE_TELEPORT_ARRIVAL_DISTANCE_SQUARED;

        if (reachedDeathLocation) {
            restoreSelectedSlot(player);
            if (ClientConfig.deathItemPickupEnabled && deathPosition != null) {
                if (!startPickupProcess(stack -> true, DEATH_ITEM_PICKUP_RADIUS, deathPosition, deathDimension)) return;
                state = RecoveryState.PICKING_UP_DEATH_ITEMS;
                tickCounter = 0;
                status = "Collecting dropped items near your death point";
            } else {
                finish("Returned to death location");
            }
            return;
        }

        if (tickCounter > TELEPORT_TIMEOUT_TICKS) {
            restoreSelectedSlot(player);
            finish("Death Stone use was not confirmed by the server");
        }
    }

    private static boolean startPickupProcess(Predicate<ItemStack> filter, int radius, BlockPos searchCenter, String searchDimension) {
        if (searchCenter == null || searchDimension == null || searchDimension.isBlank()) {
            finish("Pickup skipped because the recovery location is unavailable");
            return false;
        }

        BaritoneSettingsGuard.applyNavigationProfile();
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone == null) {
            finish("Pickup skipped because Baritone is unavailable");
            return false;
        }

        if (pickupProcess == null || pickupBaritone != baritone) {
            // This Baritone API exposes process registration but no unregister operation; deactivate the previous owner process before replacing it.
            stopPickupProcess();
            pickupProcess = new ItemPickupProcess(filter, radius, searchCenter, searchDimension);
            pickupBaritone = baritone;
            baritone.getPathingControlManager().registerProcess(pickupProcess);
        } else {
            pickupProcess.configure(filter, radius, searchCenter, searchDimension);
        }

        pickupProcess.setActive(true);
        return true;
    }

    private static void updateDeathItemPickup() {
        if (pickupProcess == null || !pickupProcess.isActive()) {
            finish(pickupProcess == null ? "Death-item pickup finished" : pickupProcess.getStatus());
        } else {
            status = pickupProcess.getStatus();
        }
    }

    private static void stopPickupProcess() {
        if (pickupProcess != null) {
            pickupProcess.setActive(false);
        }
    }

    private static int findDeathStoneSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (isDeathStone(player.getInventory().getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean isDeathStone(ItemStack stack) {
        if (stack.isEmpty()) return false;

        return DEATH_STONE_NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace())
            && DEATH_STONE_PATH.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    private static void restoreSelectedSlot(LocalPlayer player) {
        if (player == null) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.screen() != null || !(player.containerMenu instanceof InventoryMenu)) return;

        if (deathStoneInventorySlot >= 9
            && (deathStoneSwapOwner == null || !deathStoneSwapOwner.matches(player))) {
            if (!canRestoreDeathStoneSwap(player)) {
                LOGGER.warn("Death Stone inventory swap no longer matches its snapshot after respawn; leaving current items untouched.");
                restoreSelectedSlotIfStillOnSwapSlot(player);
                clearDeathStoneSwapState();
                return;
            }

            deathStoneSwapOwner = PlayerIdentitySnapshot.capture(player);
        }

        if (deathStoneInventorySlot >= 9) {
            if (minecraft.gameMode == null) return;
            if (!canRestoreDeathStoneSwap(player)) {
                LOGGER.warn("Death Stone inventory swap no longer matches its snapshot; leaving current items untouched.");
                restoreSelectedSlotIfStillOnSwapSlot(player);
                clearDeathStoneSwapState();
                return;
            }

            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                deathStoneInventorySlot,
                deathStoneHotbarSlot,
                ContainerInput.SWAP,
                player
            );
        }

        restoreSelectedSlotIfStillOnSwapSlot(player);
        clearDeathStoneSwapState();
    }

    private static boolean canRestoreDeathStoneSwap(LocalPlayer player) {
        if (deathStoneInventorySlot < 9
            || deathStoneInventorySlot >= 36
            || deathStoneHotbarSlot < 0
            || deathStoneHotbarSlot >= 9) return false;

        ItemStack currentSource = player.getInventory().getItem(deathStoneInventorySlot);
        ItemStack currentHotbar = player.getInventory().getItem(deathStoneHotbarSlot);
        return ItemStackSnapshotMatcher.matches(currentSource, displacedDeathStoneHotbarItem)
            && (currentHotbar.isEmpty() || isDeathStone(currentHotbar));
    }

    private static void restoreSelectedSlotIfStillOnSwapSlot(LocalPlayer player) {
        if (originalSelectedSlot >= 0
            && deathStoneHotbarSlot >= 0
            && player.getInventory().getSelectedSlot() == deathStoneHotbarSlot) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
        }
    }

    private static void clearDeathStoneSwapState() {
        HotbarSlotPolicy.release("death-stone");
        originalSelectedSlot = -1;
        deathStoneHotbarSlot = -1;
        deathStoneInventorySlot = -1;
        displacedDeathStoneHotbarItem = ItemStack.EMPTY;
        deathStoneSwapOwner = null;
    }

    private static void finish(String finalStatus) {
        stopPickupProcess();
        Minecraft minecraft = Minecraft.getInstance();
        restoreSelectedSlot(minecraft.player);
        BaritoneSettingsGuard.restore();

        if (minecraft.player == null || minecraft.level == null) {
            resetRecoveryState();
            status = finalStatus + "; pending inventory restoration was preserved";
            return;
        }

        resetRecoveryState();
        state = RecoveryState.SETTLING_AFTER_RECOVERY;
        pendingFinishStatus = finalStatus;
        status = "Waiting for a stable spawn position";
    }

    /** Waits until the respawn or teleport has settled before allowing mining to restart. */
    private static void settleAfterRecovery(LocalPlayer player) {
        BlockPos currentPosition = player.blockPosition();
        boolean stable = isStableGround(player)
            && (lastStablePosition == null || lastStablePosition.equals(currentPosition));

        if (stable) {
            stableGroundTicks++;
        } else {
            stableGroundTicks = 0;
        }
        lastStablePosition = currentPosition;

        if (stableGroundTicks >= RECOVERY_SETTLE_TICKS) {
            state = RecoveryState.IDLE;
            tickCounter = 0;
            stableGroundTicks = 0;
            lastStablePosition = null;
            status = pendingFinishStatus;
            return;
        }

        if (tickCounter >= RECOVERY_SETTLE_TIMEOUT_TICKS) {
            AutonomousGatheringController.cancelDeathResume();
            state = RecoveryState.IDLE;
            tickCounter = 0;
            stableGroundTicks = 0;
            lastStablePosition = null;
            status = "Recovery finished, but the player never reached stable ground. Mining was not restarted.";
        }
    }

    private static boolean isStableGround(LocalPlayer player) {
        return player.onGround()
            && Math.abs(player.getDeltaMovement().y) <= STABLE_GROUND_VERTICAL_VELOCITY;
    }

    private static final class ItemPickupProcess implements IBaritoneProcess {
        private Predicate<ItemStack> filter;
        private int searchRadius;
        private BlockPos searchCenter;
        private String searchDimension;
        private boolean active;
        private BlockPos currentGoal;
        private ItemEntity currentTarget;
        private int targetRefreshTicks;
        private int emptyTicks;
        private int targetWaitTicks;
        private int stableGroundTicks;
        private int pathRetryCooldownTicks;
        private int pathStallTicks;
        private Vec3 lastPathPosition;
        private double lastTargetDistanceSquared = Double.MAX_VALUE;
        private boolean pathNeedsRefresh = true;
        private final Set<Integer> ignoredEntityIds = new HashSet<>();
        private final Map<Integer, Integer> failedPickupAttempts = new HashMap<>();
        private final Map<Integer, Integer> pickupRetryUntilTicks = new HashMap<>();
        private int pickupProcessTicks;
        private int pickupElapsedTicks;
        private boolean inventoryFull;
        private String status = "Searching for dropped items";

        private ItemPickupProcess(Predicate<ItemStack> filter, int searchRadius, BlockPos searchCenter, String searchDimension) {
            configure(filter, searchRadius, searchCenter, searchDimension);
        }

        private void configure(Predicate<ItemStack> filter, int searchRadius, BlockPos searchCenter, String searchDimension) {
            this.filter = filter;
            this.searchRadius = searchRadius;
            this.searchCenter = searchCenter;
            this.searchDimension = searchDimension;
            currentGoal = null;
            currentTarget = null;
            targetRefreshTicks = 0;
            emptyTicks = 0;
            targetWaitTicks = 0;
            stableGroundTicks = 0;
            pathRetryCooldownTicks = 0;
            pathStallTicks = 0;
            lastPathPosition = null;
            lastTargetDistanceSquared = Double.MAX_VALUE;
            pathNeedsRefresh = true;
            ignoredEntityIds.clear();
            failedPickupAttempts.clear();
            pickupRetryUntilTicks.clear();
            pickupProcessTicks = 0;
            pickupElapsedTicks = 0;
            inventoryFull = false;
            status = "Searching for dropped items";
        }

        private void setActive(boolean active) {
            this.active = active;
            if (!active) {
                currentGoal = null;
                currentTarget = null;
                targetRefreshTicks = 0;
                stableGroundTicks = 0;
                pathRetryCooldownTicks = 0;
                pathStallTicks = 0;
                lastPathPosition = null;
                lastTargetDistanceSquared = Double.MAX_VALUE;
                pathNeedsRefresh = true;
            }
        }

        private void requestPathRefresh() {
            pathNeedsRefresh = true;
            pathRetryCooldownTicks = 0;
        }

        private String getStatus() {
            return status;
        }

        private boolean isInventoryFull() {
            return inventoryFull;
        }

        private boolean hasInventorySpace(LocalPlayer player, ItemStack targetStack) {
            for (int slot = 0; slot < 36; slot++) {
                ItemStack inventoryStack = player.getInventory().getItem(slot);
                if (inventoryStack.isEmpty()
                    || (ItemStack.isSameItemSameComponents(inventoryStack, targetStack)
                        && inventoryStack.getCount() < inventoryStack.getMaxStackSize())) {
                    return true;
                }
            }

            return false;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            if (!active || player == null || minecraft.level == null) {
                active = false;
                return pause();
            }

            // Count every process tick, including pauses for screens, hazards, hostiles, and unstable ground.
            if (++pickupElapsedTicks >= PICKUP_OVERALL_TIMEOUT_TICKS) {
                active = false;
                status = "Death-item pickup timed out; continuing recovery with collected items";
                return pause();
            }

            PathingCommand safetyCommand = checkSafety(minecraft, player);
            if (safetyCommand != null) return safetyCommand;
            if (!checkStability(player)) return pause();

            pickupProcessTicks++;
            refreshTarget(minecraft, player);

            ItemEntity target = currentTarget;
            if (target == null) return handleNoTarget();

            emptyTicks = 0;
            if (!hasInventorySpace(player, target.getItem())) {
                inventoryFull = true;
                active = false;
                status = "Inventory full. Free a slot to continue death recovery.";
                return pause();
            }

            PathingCommand inRangeCommand = handleInRangeTarget(player, target);
            if (inRangeCommand != null) return inRangeCommand;
            return driveTowardTarget(player, target, calcFailed);
        }

        private PathingCommand checkSafety(Minecraft minecraft, LocalPlayer player) {
            // Dismiss chat/options screens; an actual container still needs its server menu closed.
            if (minecraft.gui.screen() != null) minecraft.gui.setScreen(null);
            if (!(player.containerMenu instanceof InventoryMenu)) {
                player.closeContainer();
                pathNeedsRefresh = true;
                status = "Waiting for the open container to close before collecting death drops";
                return pause();
            }

            if (player.isOnFire() || player.isInLava()
                || player.isPassenger() || player.isFallFlying()) {
                pathNeedsRefresh = true;
                status = player.isInLava() || player.isOnFire()
                    ? "Waiting for survival hazards to clear before collecting death drops"
                    : "Waiting until the player is out of a vehicle or flight before collecting death drops";
                return pause();
            }

            List<Mob> nearbyHostiles = minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(PICKUP_HOSTILE_DETECTION_RADIUS),
                mob -> mob.isAlive()
                    && !mob.isRemoved()
                    && mob instanceof Enemy
                    && player.distanceToSqr(mob) <= PICKUP_HOSTILE_DETECTION_RADIUS_SQUARED
            );
            if (!nearbyHostiles.isEmpty()) {
                pathNeedsRefresh = true;
                status = "Waiting for nearby hostiles to move away before collecting items";
                return pause();
            }

            if (searchCenter == null
                || searchDimension == null
                || !minecraft.level.dimension().toString().equals(searchDimension)) {
                active = false;
                status = "Pickup stopped because the recovery dimension changed";
                return pause();
            }

            double allowedRadius = searchRadius + PICKUP_ALLOWED_SEARCH_RADIUS_MARGIN;
            if (player.blockPosition().distSqr(searchCenter) > allowedRadius * allowedRadius) {
                active = false;
                status = "Pickup stopped because you moved away from the recovery location";
                return pause();
            }

            return null;
        }

        private boolean checkStability(LocalPlayer player) {
            if (!isStableGround(player)) {
                pathNeedsRefresh = true;
                stableGroundTicks = 0;
                status = "Waiting for stable ground before item recovery";
                return false;
            }

            if (++stableGroundTicks < PICKUP_GROUND_STABLE_TICKS) {
                status = "Waiting for stable ground before item recovery";
                return false;
            }

            return true;
        }

        private void refreshTarget(Minecraft minecraft, LocalPlayer player) {
            if (currentTarget != null
                && (!currentTarget.isAlive()
                    || currentTarget.getItem().isEmpty()
                    || ignoredEntityIds.contains(currentTarget.getId())
                    || pickupRetryUntilTicks.getOrDefault(currentTarget.getId(), 0) > pickupProcessTicks
                    || player.distanceToSqr(currentTarget) > (double) searchRadius * searchRadius
                    || !filter.test(currentTarget.getItem()))) {
                currentTarget = null;
                currentGoal = null;
                targetRefreshTicks = 0;
            }

            if (targetRefreshTicks > 0) targetRefreshTicks--;
            if (targetRefreshTicks != 0) return;

            double searchRadiusSquared = (double) searchRadius * searchRadius;
            currentTarget = minecraft.level.getEntitiesOfClass(
                    ItemEntity.class,
                    player.getBoundingBox().inflate(searchRadius),
                    entity -> entity.isAlive()
                        && !entity.getItem().isEmpty()
                        && filter.test(entity.getItem())
                        && !ignoredEntityIds.contains(entity.getId())
                        && pickupRetryUntilTicks.getOrDefault(entity.getId(), 0) <= pickupProcessTicks
                        && entity.blockPosition().distSqr(searchCenter) <= searchRadiusSquared
                        && player.distanceToSqr(entity) <= searchRadiusSquared
                )
                .stream()
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElse(null);
            targetRefreshTicks = PICKUP_REFRESH_INTERVAL_TICKS;
        }

        private PathingCommand handleNoTarget() {
            currentGoal = null;
            pathNeedsRefresh = true;
            pathRetryCooldownTicks = 0;
            targetWaitTicks = 0;
            if (++emptyTicks >= PICKUP_EMPTY_TIMEOUT_TICKS) {
                active = false;
                status = "Nearby drops collected";
            }

            return pause();
        }

        private PathingCommand handleInRangeTarget(LocalPlayer player, ItemEntity target) {
            if (!player.getBoundingBox().inflate(PICKUP_TARGET_INTERACTION_MARGIN).intersects(target.getBoundingBox())) {
                targetWaitTicks = 0;
                return null;
            }

            currentGoal = null;
            pathNeedsRefresh = true;
            pathRetryCooldownTicks = 0;
            status = "In pickup range; waiting for the server to collect the item";

            if (++targetWaitTicks >= PICKUP_TARGET_TIMEOUT_TICKS) {
                int targetId = target.getId();
                int failedAttempts = failedPickupAttempts.merge(targetId, 1, Integer::sum);
                if (failedAttempts >= PICKUP_MAX_FAILED_ATTEMPTS) {
                    ignoredEntityIds.add(targetId);
                    failedPickupAttempts.remove(targetId);
                    pickupRetryUntilTicks.remove(targetId);
                    status = "Item could not be collected after several close-range attempts; moving on";
                } else {
                    pickupRetryUntilTicks.put(targetId, pickupProcessTicks + PICKUP_RETRY_COOLDOWN_TICKS);
                    status = "Item still present after pickup wait; retrying approach";
                }

                currentTarget = null;
                currentGoal = null;
                targetRefreshTicks = 0;
                targetWaitTicks = 0;
                pathNeedsRefresh = true;
                pathRetryCooldownTicks = 0;
            }

            return pause();
        }

        private PathingCommand driveTowardTarget(LocalPlayer player, ItemEntity target, boolean calcFailed) {
            BlockPos goal = target.blockPosition();
            boolean goalChanged = currentGoal == null || !currentGoal.equals(goal);
            if (goalChanged) {
                currentGoal = goal;
                pathNeedsRefresh = true;
                pathRetryCooldownTicks = 0;
                pathStallTicks = 0;
                lastPathPosition = null;
                lastTargetDistanceSquared = Double.MAX_VALUE;
            }
            if (calcFailed) pathNeedsRefresh = true;

            double targetDistanceSquared = player.distanceToSqr(target);
            Vec3 playerPosition = player.position();
            boolean madeProgress = lastPathPosition == null
                || playerPosition.distanceToSqr(lastPathPosition) >= PICKUP_PROGRESS_MOVEMENT_SQUARED
                || targetDistanceSquared + PICKUP_PROGRESS_MOVEMENT_SQUARED < lastTargetDistanceSquared;
            if (madeProgress) {
                lastPathPosition = playerPosition;
                lastTargetDistanceSquared = targetDistanceSquared;
                pathStallTicks = 0;
            } else if (BaritonePathingState.isPathActive(pickupBaritone)
                && ++pathStallTicks >= PICKUP_PATH_STALL_TIMEOUT_TICKS) {
                pathNeedsRefresh = true;
                pathRetryCooldownTicks = 0;
                pathStallTicks = 0;
                status = "Path to dropped items stalled; recalculating route";
            }

            if (pathRetryCooldownTicks > 0) pathRetryCooldownTicks--;
            boolean pathActive = BaritonePathingState.isPathActive(pickupBaritone);
            if ((pathNeedsRefresh || !pathActive) && pathRetryCooldownTicks == 0) {
                pathRetryCooldownTicks = PICKUP_PATH_RETRY_COOLDOWN_TICKS;
                pathNeedsRefresh = false;
                status = calcFailed
                    ? "Path to a dropped item failed; retrying after a short pause"
                    : "Moving toward dropped items";
                return new PathingCommand(new GoalNear(goal, 0), PathingCommandType.SET_GOAL_AND_PATH);
            }

            if (pathNeedsRefresh || !pathActive) {
                status = "Waiting before retrying the path to a dropped item";
                return pause();
            }

            return new PathingCommand(null, PathingCommandType.SET_GOAL_AND_PATH);
        }

        private PathingCommand pause() {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // Preserve the interrupted mining/building process.
        }

        @Override
        public double priority() {
            return 95.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft Death Recovery";
        }
    }

}
