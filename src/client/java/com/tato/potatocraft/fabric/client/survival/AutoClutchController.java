package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;

import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;
import java.util.logging.Logger;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Performs client-side fall clutches using safe items from the hotbar or main inventory. */
public final class AutoClutchController {
    private static final float FALL_DAMAGE_THRESHOLD = 3.0F;
    private static final double FALLING_VELOCITY_THRESHOLD = -0.15D;
    private static final int WATER_STATE_TIMEOUT_TICKS = 200;
    private static final int OFFHAND_INVENTORY_SLOT = 40;
    private static final int OFFHAND_BUCKET_SENTINEL = -2;
    private static final Logger LOGGER = Logger.getLogger(AutoClutchController.class.getName());
    private static final double MAXIMUM_CLUTCH_HEIGHT = 48.0D;
    private static final int ACTION_COOLDOWN_TICKS = 12;
    private static final int FAILED_ACTION_RETRY_TICKS = 3;
    private static final int WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS = 20;
    private static final int WATER_GROUNDED_RECOVERY_TIMEOUT_TICKS = 15;
    private static final int BLOCK_SWAP_CONFIRM_TIMEOUT_TICKS = 8;
    private static final int BLOCK_SWAP_RESTORE_DELAY_TICKS = 2;
    private static final int WATER_PICKUP_CONFIRM_TIMEOUT_TICKS = 12;
    private static final int WATER_PICKUP_RETRY_INTERVAL_TICKS = 3;
    private static final int WATER_PICKUP_MAX_ATTEMPTS = 5;
    private static final int[][] LANDING_SAMPLE_OFFSETS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static int actionCooldownTicks;
    private static int placedWaterSlot = -1;
    private static InteractionHand placedWaterHand = InteractionHand.MAIN_HAND;
    private static int placedWaterSwapHotbarSlot = -1;
    private static int placedWaterInventorySlot = -1;
    private static ItemStack displacedWaterHotbarItem = ItemStack.EMPTY;
    private static int originalSelectedSlot = -1;
    private static BlockPos placedWaterPosition;
    private static PlayerIdentitySnapshot placedWaterOwner;
    private static String placedWaterDimension;
    private static boolean clutchAttemptPending;
    private static BlockHitResult pendingWaterHit;
    private static int pendingWaterWaitTicks;
    private static int pendingBlockInventorySlot = -1;
    private static int pendingBlockHotbarSlot = -1;
    private static int pendingBlockOriginalSelectedSlot = -1;
    private static ItemStack pendingBlockDisplacedHotbarItem = ItemStack.EMPTY;
    private static ItemStack pendingBlockInventoryItemSnapshot = ItemStack.EMPTY;
    private static Item pendingBlockItem;
    private static BlockHitResult pendingBlockHit;
    private static PlayerIdentitySnapshot pendingBlockOwner;
    private static String pendingBlockDimension;
    private static int pendingBlockWaitTicks;
    private static int pendingBlockRestoreTicks;
    private static int waterPickupDelayTicks;
    private static int waterPlacementWaitTicks;
    private static int waterPickupOverallTicks;
    private static boolean waterPickupRequested;
    private static int waterPickupAttempts;
    private static int waterPickupRetryTicks;
    private static int waterPickupConfirmationTicks;
    private static BlockPos emergencyWaterPosition;
    private static String emergencyWaterDimension;
    private static int emergencyWaterOriginalSlot = -1;
    private static int emergencyWaterHotbarSlot = -1;
    private static int emergencyWaterInventorySlot = -1;
    private static int emergencyWaterPickupDelayTicks;
    private static int emergencyWaterWaitTicks;
    private static int emergencyWaterRetryTicks;
    private static int emergencyWaterOverallTicks;
    private static boolean emergencyWaterPickupRequested;
    private static int emergencyWaterPickupAttempts;
    private static int emergencyWaterPickupRetryTicks;
    private static int emergencyWaterPickupConfirmationTicks;
    private static PlayerIdentitySnapshot emergencyWaterPlayer;
    private static int emergencyWaterPickupSlot = -1;
    private static ItemStack emergencyDisplacedHotbarItem = ItemStack.EMPTY;
    private static IBaritone registeredClutchBaritone;
    private static ClutchPauseProcess clutchPauseProcess;
    private static volatile String status = "Idle";
    private static boolean baritonePauseFailureLogged;

    private AutoClutchController() {
    }

    /** Uses a carried water bucket automatically when lava or fire damages the player. */
    public static void tickEmergencyExtinguish(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) return;

        LocalPlayer player = minecraft.player;
        if (emergencyWaterRetryTicks > 0) {
            emergencyWaterRetryTicks--;
            return;
        }
        if (emergencyWaterPlayer != null && !emergencyWaterPlayer.matches(player)) {
            if (canRebindEmergencyWater(player)) {
                emergencyWaterPlayer = PlayerIdentitySnapshot.capture(player);
                status = "Recovered emergency water inventory state after respawn";
                setClutchPauseActive(minecraft, true);
            } else {
                clearEmergencyWaterState();
                status = "Emergency water recovery ended; current inventory was left untouched";
                setClutchPauseActive(minecraft, false);
            }
        }
        if (emergencyWaterPosition != null) {
            setClutchPauseActive(minecraft, true);
            // The pickup routine closes screens after incrementing its global timeout.
            tickEmergencyWaterPickup(minecraft, player);
            return;
        }

        if (emergencyWaterPlayer != null && emergencyWaterPlayer.matches(player)
                && emergencyWaterInventorySlot >= 9) {
            if (!restoreEmergencyWaterSlot(minecraft, player)) return;
        }

        if (!player.isOnFire() && !player.isInLava()) return;
        if (minecraft.level.dimension() == Level.NETHER) {
            status = "Emergency water unavailable in the Nether";
            return;
        }

        if (!closeBlockingScreen(minecraft, player)) return;
        if (player.isUsingItem()) player.stopUsingItem();

        int bucketSlot = findWaterBucketSlot(player);
        if (bucketSlot < 0) {
            status = "Emergency extinguish: no water bucket in inventory";
            return;
        }
        emergencyWaterPlayer = PlayerIdentitySnapshot.capture(player);
        emergencyWaterPickupSlot = -1;
        emergencyWaterOriginalSlot = player.getInventory().getSelectedSlot();
        if (bucketSlot >= 9) {
            emergencyWaterHotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "emergency-water");
            if (emergencyWaterHotbarSlot < 0) {
                clearEmergencyWaterState();
                emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
                status = "Emergency water skipped: no empty hotbar slot is available; existing hotbar items were preserved.";
                return;
            }
            emergencyWaterInventorySlot = bucketSlot;
            emergencyDisplacedHotbarItem = player.getInventory().getItem(emergencyWaterHotbarSlot).copy();
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                emergencyWaterInventorySlot,
                emergencyWaterHotbarSlot,
                ContainerInput.SWAP,
                player
            );
            if (!player.getInventory().getItem(emergencyWaterHotbarSlot).is(Items.WATER_BUCKET)) {
                restoreEmergencyWaterSlot(minecraft, player);
                emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
                status = "Emergency water bucket swap was rejected";
                return;
            }
            player.getInventory().setSelectedSlot(emergencyWaterHotbarSlot);
        } else {
            emergencyWaterHotbarSlot = bucketSlot;
            player.getInventory().setSelectedSlot(bucketSlot);
        }

        BlockPos support = findEmergencyWaterSupport(minecraft, player);
        if (support == null) {
            restoreEmergencyWaterSlot(minecraft, player);
            emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
            status = "Emergency extinguish: no safe water placement surface nearby";
            return;
        }

        BlockInteractionGuard.TargetHit waterTargetHit = BlockInteractionGuard.findVisibleHit(
            minecraft,
            support,
            Direction.UP
        );
        if (waterTargetHit == null) {
            restoreEmergencyWaterSlot(minecraft, player);
            emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
            status = "Emergency water placement skipped: support face is no longer visible or reachable";
            return;
        }

        player.lookAt(EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        InteractionResult result = minecraft.gameMode.useItemOn(
            player,
            InteractionHand.MAIN_HAND,
            waterTargetHit.hit()
        );
        if (!result.consumesAction()) {
            restoreEmergencyWaterSlot(minecraft, player);
            emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
            status = "Emergency water placement was rejected; retrying";
            return;
        }

        emergencyWaterPosition = support.above();
        emergencyWaterDimension = minecraft.level.dimension().toString();
        emergencyWaterOverallTicks = 0;
        emergencyWaterPickupRequested = false;
        emergencyWaterPickupAttempts = 0;
        emergencyWaterPickupRetryTicks = 0;
        emergencyWaterPickupConfirmationTicks = 0;
        status = "Emergency water placed; waiting for server confirmation";
        emergencyWaterRetryTicks = 0;
        setClutchPauseActive(minecraft, true);
        emergencyWaterPickupDelayTicks = 6;
        emergencyWaterOverallTicks = 0;
        emergencyWaterWaitTicks = 0;
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
    }

    // Emergency recovery deliberately excludes offhand because it reserves a hotbar slot for pickup.
    private static int findWaterBucketSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (player.getInventory().getItem(slot).is(Items.WATER_BUCKET)) return slot;
        }
        return -1;
    }

    /** Prioritizes an immediately usable hotbar bucket, then offhand, then the main inventory. */
    private static int findClutchWaterBucketSlot(LocalPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).is(Items.WATER_BUCKET)) return slot;
        }
        if (player.getOffhandItem().is(Items.WATER_BUCKET)) return OFFHAND_INVENTORY_SLOT;
        for (int slot = 9; slot < 36; slot++) {
            if (player.getInventory().getItem(slot).is(Items.WATER_BUCKET)) return slot;
        }
        return -1;
    }

    private static BlockPos findEmergencyWaterSupport(Minecraft minecraft, LocalPlayer player) {
        BlockPos playerPosition = player.blockPosition();
        BlockPos nearest = null;
        double nearestDistance = 9.0D;
        for (int x = -2; x <= 2; x++) {
            for (int y : new int[] {-1, -2}) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos support = playerPosition.offset(x, y, z);
                    BlockPos waterPosition = support.above();
                    if (!minecraft.level.hasChunkAt(support) || !minecraft.level.hasChunkAt(waterPosition)) continue;
                    BlockState supportState = minecraft.level.getBlockState(support);
                    if (!supportState.getFluidState().isEmpty()
                        || supportState.hasBlockEntity()
                        || supportState.getBlock() instanceof FallingBlock
                        || !supportState.isSolidRender()
                        || supportState.getCollisionShape(minecraft.level, support).isEmpty()
                        || isDangerousClutchSurface(supportState)
                        || !minecraft.level.getBlockState(waterPosition).isAir()
                        || !minecraft.level.getFluidState(waterPosition).isEmpty()) {
                        continue;
                    }

                    double distance = player.distanceToSqr(Vec3.atCenterOf(waterPosition));
                    if (distance < nearestDistance
                        && BlockInteractionGuard.findVisibleHit(minecraft, support, Direction.UP) != null) {
                        nearestDistance = distance;
                        nearest = support;
                    }
                }
            }
        }

        return nearest;
    }

    private static void tickEmergencyWaterPickup(Minecraft minecraft, LocalPlayer player) {
        // Bound the full recovery lifecycle, not just the hazard-wait sub-state.
        boolean screenReady = closeBlockingScreen(minecraft, player);
        if (!screenReady) {
            status = "Closing the open screen before recovering the emergency water bucket";
        }
        if (++emergencyWaterOverallTicks > WATER_STATE_TIMEOUT_TICKS) {
            if (!screenReady) {
                status = "Emergency water recovery timed out; waiting for the inventory to close before restoring slots";
                return;
            }
            finishEmergencyWaterPickup(minecraft, player, "Emergency water recovery timed out; Baritone resumed");
            return;
        }
        if (!screenReady) return;
        if (emergencyWaterDimension == null
            || !minecraft.level.dimension().toString().equals(emergencyWaterDimension)) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water pickup cancelled after dimension change");
            return;
        }
        if (emergencyWaterPickupDelayTicks > 0) {
            emergencyWaterPickupDelayTicks--;
            return;
        }

        int selectedSlot = player.getInventory().getSelectedSlot();
        if (selectedSlot != emergencyWaterHotbarSlot && selectedSlot != emergencyWaterPickupSlot) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water pickup cancelled because the selected slot changed");
            return;
        }
        if (player.isOnFire() || player.isInLava()) {
            if (++emergencyWaterWaitTicks >= 60) {
                finishEmergencyWaterPickup(minecraft, player, "Emergency water retrieval stopped while hazards persisted");
            }
            return;
        }

        boolean sourceStillWater = minecraft.level.hasChunkAt(emergencyWaterPosition)
            && minecraft.level.getFluidState(emergencyWaterPosition).isSource()
            && minecraft.level.getFluidState(emergencyWaterPosition).is(FluidTags.WATER);

        if (emergencyWaterPickupRequested) {
            ItemStack pickupStack = emergencyWaterPickupSlot >= 0
                ? player.getInventory().getItem(emergencyWaterPickupSlot)
                : ItemStack.EMPTY;
            if (pickupStack.is(Items.WATER_BUCKET)) {
                finishEmergencyWaterPickup(minecraft, player, "Emergency water bucket recovered");
                return;
            }

            if (!sourceStillWater) {
                if (++emergencyWaterPickupConfirmationTicks < WATER_PICKUP_CONFIRM_TIMEOUT_TICKS) return;
                finishEmergencyWaterPickup(minecraft, player, "Emergency water was removed, but bucket return was not confirmed");
                return;
            }

            if (++emergencyWaterPickupConfirmationTicks < WATER_PICKUP_CONFIRM_TIMEOUT_TICKS) return;
            emergencyWaterPickupConfirmationTicks = 0;
            emergencyWaterPickupRequested = false;
            if (emergencyWaterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
                finishEmergencyWaterPickup(minecraft, player, "Emergency water bucket retrieval was not confirmed");
            } else {
                emergencyWaterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
                status = "Emergency water pickup not confirmed; retrying";
            }
            return;
        }

        if (!sourceStillWater) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water source disappeared before pickup");
            return;
        }
        if (emergencyWaterPickupRetryTicks > 0) {
            emergencyWaterPickupRetryTicks--;
            return;
        }

        int bucketSlot = emergencyWaterHotbarSlot >= 0
            && player.getInventory().getItem(emergencyWaterHotbarSlot).is(Items.BUCKET)
            ? emergencyWaterHotbarSlot
            : findHotbarItem(player, Items.BUCKET);
        if (bucketSlot < 0) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water placed, but no empty bucket is available to retrieve it");
            return;
        }

        BlockInteractionGuard.TargetHit waterTargetHit = BlockInteractionGuard.findVisibleFluidHit(minecraft, emergencyWaterPosition);
        if (waterTargetHit == null) {
            emergencyWaterPickupAttempts++;
            status = "Emergency water source is not currently visible or reachable; retrying pickup";
            if (emergencyWaterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
                finishEmergencyWaterPickup(minecraft, player, "Emergency water source could not be reached for bucket recovery");
            } else {
                emergencyWaterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
            }
            return;
        }

        emergencyWaterPickupSlot = bucketSlot;
        player.getInventory().setSelectedSlot(bucketSlot);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        InteractionResult result = minecraft.gameMode.useItemOn(
            player,
            InteractionHand.MAIN_HAND,
            waterTargetHit.hit()
        );
        emergencyWaterPickupAttempts++;
        if (result.consumesAction()) {
            emergencyWaterPickupRequested = true;
            emergencyWaterPickupConfirmationTicks = 0;
            status = "Emergency water pickup accepted; waiting for bucket return";
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
            return;
        }

        status = "Emergency water pickup rejected; retrying";
        if (emergencyWaterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water pickup was repeatedly rejected");
        } else {
            emergencyWaterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
        }
    }

    private static boolean canRebindEmergencyWater(LocalPlayer player) {
        if (player == null || emergencyWaterHotbarSlot < 0
            || emergencyWaterHotbarSlot >= player.getInventory().getContainerSize()) {
            return false;
        }

        ItemStack hotbar = player.getInventory().getItem(emergencyWaterHotbarSlot);
        boolean expectedBucket = hotbar.is(Items.WATER_BUCKET)
            || hotbar.is(Items.BUCKET)
            || hotbar.isEmpty();
        if (!expectedBucket) return false;

        if (emergencyWaterInventorySlot >= 9) {
            return emergencyWaterInventorySlot < player.getInventory().getContainerSize()
                && ItemStackSnapshotMatcher.matches(
                    player.getInventory().getItem(emergencyWaterInventorySlot),
                    emergencyDisplacedHotbarItem
                );
        }

        return true;
    }

    private static boolean canRebindWaterState(LocalPlayer player) {
        if (player == null) return false;
        if (placedWaterHand == InteractionHand.OFF_HAND) {
            ItemStack offhand = player.getOffhandItem();
            return offhand.is(Items.WATER_BUCKET) || offhand.is(Items.BUCKET) || offhand.isEmpty();
        }
        if (placedWaterSlot < 0 || placedWaterSlot >= player.getInventory().getContainerSize()) return false;

        ItemStack hotbar = player.getInventory().getItem(placedWaterSlot);
        boolean expectedBucket = hotbar.is(Items.WATER_BUCKET)
            || hotbar.is(Items.BUCKET)
            || hotbar.isEmpty();
        if (!expectedBucket) return false;

        if (placedWaterInventorySlot >= 9) {
            return placedWaterInventorySlot < player.getInventory().getContainerSize()
                && ItemStackSnapshotMatcher.matches(
                    player.getInventory().getItem(placedWaterInventorySlot),
                    displacedWaterHotbarItem
                );
        }

        return true;
    }

    private static void clearEmergencyWaterState() {
        HotbarSlotPolicy.release("emergency-water");
        emergencyWaterPosition = null;
        emergencyWaterDimension = null;
        emergencyWaterOriginalSlot = -1;
        emergencyWaterHotbarSlot = -1;
        emergencyWaterInventorySlot = -1;
        emergencyWaterPickupDelayTicks = 0;
        emergencyWaterWaitTicks = 0;
        emergencyWaterRetryTicks = 0;
        emergencyWaterOverallTicks = 0;
        emergencyWaterPickupRequested = false;
        emergencyWaterPickupAttempts = 0;
        emergencyWaterPickupRetryTicks = 0;
        emergencyWaterPickupConfirmationTicks = 0;
        emergencyWaterPlayer = null;
        emergencyWaterPickupSlot = -1;
        emergencyDisplacedHotbarItem = ItemStack.EMPTY;
    }

    private static void finishEmergencyWaterPickup(Minecraft minecraft, LocalPlayer player, String finalStatus) {
        if (!restoreEmergencyWaterSlot(minecraft, player)) return;
        clearEmergencyWaterState();
        status = finalStatus;
        setClutchPauseActive(minecraft, false);
    }

    private static boolean restoreEmergencyWaterSlot(Minecraft minecraft, LocalPlayer player) {
        if (player == null) return false;

        if (emergencyWaterInventorySlot >= 9) {
            if (minecraft == null || minecraft.gameMode == null || minecraft.gui.screen() != null
                || !(player.containerMenu instanceof InventoryMenu)) {
                return false;
            }

            ItemStack currentSource = player.getInventory().getItem(emergencyWaterInventorySlot);
            ItemStack currentHotbar = player.getInventory().getItem(emergencyWaterHotbarSlot);
            boolean expectedBucket = currentHotbar.is(Items.WATER_BUCKET)
                || currentHotbar.is(Items.BUCKET)
                || currentHotbar.isEmpty();
            if (ItemStackSnapshotMatcher.matches(currentSource, emergencyDisplacedHotbarItem) && expectedBucket) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    emergencyWaterInventorySlot,
                    emergencyWaterHotbarSlot,
                    ContainerInput.SWAP,
                    player
                );
            } else {
                LOGGER.warning("Emergency water inventory swap no longer matches its snapshot; leaving current items untouched.");
            }

            emergencyWaterInventorySlot = -1;
            emergencyDisplacedHotbarItem = ItemStack.EMPTY;
        }

        if (emergencyWaterOriginalSlot >= 0
            && (player.getInventory().getSelectedSlot() == emergencyWaterHotbarSlot
                || player.getInventory().getSelectedSlot() == emergencyWaterPickupSlot)) {
            player.getInventory().setSelectedSlot(emergencyWaterOriginalSlot);
        }

        emergencyWaterOriginalSlot = -1;
        emergencyWaterHotbarSlot = -1;
        emergencyWaterPlayer = null;
        emergencyWaterDimension = null;
        emergencyWaterOverallTicks = 0;
        emergencyWaterPickupSlot = -1;
        emergencyDisplacedHotbarItem = ItemStack.EMPTY;
        HotbarSlotPolicy.release("emergency-water");
        return true;
    }

    private static boolean closeBlockingScreen(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.gui.screen() != null) minecraft.gui.setScreen(null);
        if (player.containerMenu instanceof InventoryMenu) return true;

        player.closeContainer();
        return false;
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft == null) return;
        if (actionCooldownTicks > 0) actionCooldownTicks--;
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            reset();
            return;
        }

        LocalPlayer player = minecraft.player;

        // Keep the emergency lava/fire extinguisher on the same guaranteed client-tick path
        // as fall clutches. This routine existed but was not called by the runtime.
        tickEmergencyExtinguish(minecraft);

        if (emergencyWaterPosition != null
            || (emergencyWaterPlayer != null && emergencyWaterPlayer.matches(player))) {
            setClutchPauseActive(minecraft, true);
            return;
        }
        if (placedWaterPosition != null) {
            setClutchPauseActive(minecraft, true);
            tickWaterPickup(minecraft, player);
            return;
        }
        if (pendingWaterHit != null || placedWaterInventorySlot >= 9) {
            setClutchPauseActive(minecraft, true);
            tickPendingWaterPlacement(minecraft, player);
            return;
        }
        if (pendingBlockInventorySlot >= 9) {
            setClutchPauseActive(minecraft, true);
            tickPendingBlockClutch(minecraft, player);
            return;
        }

        if (!ClientConfig.autoClutchEnabled) {
            status = "Fall clutch disabled. Enable it in Settings > Survival.";
            return;
        }

        if (player.isSpectator()
            || player.isFallFlying()
            || player.isPassenger()
            || player.hasEffect(MobEffects.SLOW_FALLING)
            || player.onGround()
            || player.isInWater()
            || player.getDeltaMovement().y >= FALLING_VELOCITY_THRESHOLD) {
            if (clutchAttemptPending) {
                clutchAttemptPending = false;
                setClutchPauseActive(minecraft, false);
            }
            status = "Armed: waiting for a damaging fall.";
            return;
        }
        if (actionCooldownTicks > 0) return;

        BlockHitResult landingHit = findLandingSurface(minecraft, player);
        if (landingHit == null) {
            status = "Fall clutch: no safe landing surface detected below.";
            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            return;
        }
        if (player.getY() - landingHit.getLocation().y > MAXIMUM_CLUTCH_HEIGHT) {
            status = "Fall clutch: waiting until the landing surface is closer.";
            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            return;
        }
        // Re-raycast from the player's eyes toward the actual top-surface hit.
        // This waits for a genuine, reachable top-face view and also supports slabs
        // and other non-full-block landing shapes.
        BlockHitResult visibleLandingHit = getReachableLandingHit(minecraft, player, landingHit);
        boolean landingOutsideInteractionReach = visibleLandingHit == null;
        if (!wouldLandingCauseFallDamage(player, landingHit)) {
            status = "Fall clutch: predicted landing does not require a clutch.";
            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            return;
        }

        clutchAttemptPending = true;
        setClutchPauseActive(minecraft, true);
        if (!closeBlockingScreen(minecraft, player)) {
            actionCooldownTicks = 1;
            return;
        }

        // Release both food controllers before touching the selected slot or swapping a clutch item.
        if (player.isUsingItem()) player.stopUsingItem();
        SurvivalController.stopAutoEatingForSafety(minecraft);
        BaritoneFeatureController.stopAutoEating(minecraft);

        // A usable water bucket always takes priority. Do not mask a rejected bucket
        // interaction by silently placing an unrelated block instead.
        int waterBucketSlot = findClutchWaterBucketSlot(player);
        boolean waterPlacementUnavailable = minecraft.level.dimension() == Level.NETHER;
        if (waterBucketSlot >= 0 && !waterPlacementUnavailable) {
            if (visibleLandingHit == null) {
                // Keep the camera aimed down at the landing block while it comes into view.
                // No inventory swap or bucket interaction is attempted until its top face
                // can be raycast within the player's actual block reach.
                player.lookAt(EntityAnchorArgument.Anchor.EYES, landingHit.getLocation());
                status = "Fall clutch: aiming down and holding automation pause until the landing block enters reach.";
                // Keep ownership while the target approaches. Releasing here lets Baritone or
                // movement automation regain control during the only ticks available to clutch.
                clutchAttemptPending = true;
                setClutchPauseActive(minecraft, true);
                return;
            }

            if (tryWaterClutch(minecraft, player, visibleLandingHit, waterBucketSlot)) {
                clutchAttemptPending = false;
                return;
            }

            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            actionCooldownTicks = FAILED_ACTION_RETRY_TICKS;
            // tryWaterClutch owns the detailed failure status; do not parse status text.
            return;
        }

        if (landingOutsideInteractionReach) {
            status = waterBucketSlot < 0
                ? "Fall clutch: waiting until alternate clutch items are within reach."
                : "Water cannot be placed in the Nether; waiting until alternate clutch items are within reach.";
            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            return;
        }

        status = waterBucketSlot < 0
            ? "No water bucket available; checking alternate fall clutches"
            : "Water cannot be placed in the Nether; checking alternate fall clutches";

        if (tryBlockClutch(minecraft, player, landingHit)) {
            status = pendingBlockInventorySlot >= 9
                ? "Fall clutch: waiting for inventory block swap confirmation"
                : "Fall clutch: placed a safe block";
            if (pendingBlockInventorySlot >= 9) {
                clutchAttemptPending = true;
                setClutchPauseActive(minecraft, true);
                return;
            }
        } else if (tryBoatClutch(minecraft, player, landingHit)) {
            status = "Fall clutch: deployed a boat";
        } else if (tryWindCharge(minecraft, player, landingHit)) {
            status = "Fall clutch: used a wind charge";
        } else if (tryPearlClutch(minecraft, player, landingHit)) {
            status = "Fall clutch: used an ender pearl";
        } else {
            status = waterBucketSlot < 0
                ? "Fall clutch unavailable: no water bucket or alternate clutch item"
                : "Fall clutch unavailable: no clutch item was accepted";
            actionCooldownTicks = FAILED_ACTION_RETRY_TICKS;
        }

        clutchAttemptPending = false;
        setClutchPauseActive(minecraft, false);
    }

    private static BlockHitResult findLandingSurface(Minecraft minecraft, LocalPlayer player) {
        double sampleOffset = Math.min(0.24D, player.getBbWidth() * 0.35D);
        BlockHitResult nearestLanding = null;
        boolean nearestLandingIsSafe = false;

        for (int[] sampleOffsetPair : LANDING_SAMPLE_OFFSETS) {
            double offsetX = sampleOffsetPair[0] * sampleOffset;
            double offsetZ = sampleOffsetPair[1] * sampleOffset;
            Vec3 start = player.position().add(offsetX, 0.1D, offsetZ);
            Vec3 end = start.add(0.0D, -64.0D, 0.0D);
            HitResult result = minecraft.level.clip(new ClipContext(
                start,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
            ));
            if (result.getType() != HitResult.Type.BLOCK || !(result instanceof BlockHitResult blockHit)
                || blockHit.getDirection() != Direction.UP) {
                continue;
            }

            double hitY = blockHit.getLocation().y;
            double nearestY = nearestLanding == null ? Double.NEGATIVE_INFINITY : nearestLanding.getLocation().y;
            if (nearestLanding == null || hitY > nearestY + 0.0001D) {
                nearestLanding = blockHit;
                nearestLandingIsSafe = isSafeLandingSurface(minecraft, blockHit);
            } else if (Math.abs(hitY - nearestY) <= 0.0001D
                && !isSafeLandingSurface(minecraft, blockHit)) {
                nearestLandingIsSafe = false;
            }
        }

        return nearestLandingIsSafe ? nearestLanding : null;
    }

    private static boolean isSafeLandingSurface(Minecraft minecraft, BlockHitResult hit) {
        BlockPos support = hit.getBlockPos();
        BlockPos feet = support.above();
        BlockPos head = feet.above();
        if (!minecraft.level.hasChunkAt(support)
            || !minecraft.level.hasChunkAt(feet)
            || !minecraft.level.hasChunkAt(head)) return false;

        BlockState supportState = minecraft.level.getBlockState(support);
        BlockState feetState = minecraft.level.getBlockState(feet);
        BlockState headState = minecraft.level.getBlockState(head);
        return !supportState.hasBlockEntity()
            && !(supportState.getBlock() instanceof FallingBlock)
            && !supportState.getFluidState().is(FluidTags.LAVA)
            && !isDangerousClutchSurface(supportState)
            && !supportState.getCollisionShape(minecraft.level, support).isEmpty()
            && !feetState.hasBlockEntity()
            && !headState.hasBlockEntity()
            && feetState.getCollisionShape(minecraft.level, feet).isEmpty()
            && headState.getCollisionShape(minecraft.level, head).isEmpty()
            && feetState.getFluidState().isEmpty()
            && headState.getFluidState().isEmpty();
    }

    private static boolean isDangerousClutchSurface(BlockState state) {
        return state.is(Blocks.CACTUS)
            || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE)
            || state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.WITHER_ROSE)
            || state.is(Blocks.SWEET_BERRY_BUSH)
            || state.is(Blocks.POWDER_SNOW)
            || state.is(Blocks.POINTED_DRIPSTONE)
            || state.is(Blocks.TNT)
            || state.is(Blocks.RESPAWN_ANCHOR)
            || state.is(Blocks.COBWEB);
    }

    private static boolean wouldLandingCauseFallDamage(LocalPlayer player, BlockHitResult landingHit) {
        double predictedFallDistance = player.fallDistance
            + Math.max(0.0D, player.getY() - landingHit.getLocation().y);
        BlockState landingState = player.level().getBlockState(landingHit.getBlockPos());

        if (landingState.is(Blocks.SLIME_BLOCK) && !player.isCrouching()) return false;
        if (landingState.is(Blocks.HAY_BLOCK)) {
            predictedFallDistance = FALL_DAMAGE_THRESHOLD
                + (predictedFallDistance - FALL_DAMAGE_THRESHOLD) * 0.2D;
        } else if (landingState.is(BlockTags.BEDS)) {
            predictedFallDistance = FALL_DAMAGE_THRESHOLD
                + (predictedFallDistance - FALL_DAMAGE_THRESHOLD) * 0.5D;
        }

        return predictedFallDistance > FALL_DAMAGE_THRESHOLD;
    }

    private static boolean tryWaterClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit, int slot) {
        boolean offhandBucket = slot == OFFHAND_INVENTORY_SLOT;
        ItemStack bucket = offhandBucket ? player.getOffhandItem() : slot >= 0 && slot < 36
            ? player.getInventory().getItem(slot)
            : ItemStack.EMPTY;
        if (slot < 0
            || !bucket.is(Items.WATER_BUCKET)
            || minecraft.level.dimension() == Level.NETHER
            || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof InventoryMenu)
            || minecraft.gameMode == null) {
            status = "Water bucket found, but the inventory or landing target is not ready";
            return false;
        }

        int previousSlot = player.getInventory().getSelectedSlot();
        int temporaryHotbarSlot = slot >= 9
            ? HotbarSlotPolicy.reserveEmptySlot(player, "water-clutch")
            : slot;
        if (slot >= 9 && temporaryHotbarSlot < 0) {
            status = "Water clutch skipped: no empty hotbar slot is available; existing hotbar items were preserved.";
            return false;
        }

        placedWaterHand = offhandBucket ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        placedWaterSlot = offhandBucket ? -1 : temporaryHotbarSlot;
        placedWaterSwapHotbarSlot = placedWaterSlot;
        originalSelectedSlot = previousSlot;
        placedWaterOwner = PlayerIdentitySnapshot.capture(player);
        placedWaterDimension = minecraft.level.dimension().toString();

        if (offhandBucket) {
            return placeWaterBucket(minecraft, player, hit);
        }

        if (slot >= 9) {
            placedWaterInventorySlot = slot;
            displacedWaterHotbarItem = player.getInventory().getItem(placedWaterSlot).copy();
            pendingWaterHit = hit;
            pendingWaterWaitTicks = 0;
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                placedWaterInventorySlot,
                placedWaterSwapHotbarSlot,
                ContainerInput.SWAP,
                player
            );
            player.getInventory().setSelectedSlot(placedWaterSwapHotbarSlot);
            status = "Equipping water bucket from inventory before clutching";
            setClutchPauseActive(minecraft, true);
            return true;
        }

        player.getInventory().setSelectedSlot(placedWaterSlot);
        return placeWaterBucket(minecraft, player, hit);
    }

    private static void tickPendingWaterPlacement(Minecraft minecraft, LocalPlayer player) {
        // Close menus before identity or dimension cancellation can attempt inventory restoration.
        // Otherwise restoreWaterInventorySwap can refuse the restore forever while this method
        // keeps taking an earlier cancellation branch.
        if (!closeBlockingScreen(minecraft, player)) {
            pendingWaterWaitTicks++;
            status = "Closing the open screen before completing the water clutch";
            return;
        }

        if (placedWaterOwner != null && !placedWaterOwner.matches(player)) {
            if (canRebindWaterState(player)) {
                placedWaterOwner = PlayerIdentitySnapshot.capture(player);
            } else {
                cancelPendingWaterPlacement(minecraft, player, "Water bucket swap could not be safely recovered after respawn");
                return;
            }
        }

        if (placedWaterDimension == null
            || !minecraft.level.dimension().toString().equals(placedWaterDimension)) {
            cancelPendingWaterPlacement(minecraft, player, "Water clutch cancelled after dimension change");
            return;
        }

        if (++pendingWaterWaitTicks > WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) {
            cancelPendingWaterPlacement(minecraft, player, "Water bucket swap timed out; inventory state was restored where safe.");
            return;
        }

        if (player.getInventory().getSelectedSlot() != placedWaterSwapHotbarSlot) {
            cancelPendingWaterPlacement(minecraft, player, "Water clutch cancelled because the selected slot changed");
            return;
        }

        boolean bucketEquipped = (placedWaterHand == InteractionHand.OFF_HAND && player.getOffhandItem().is(Items.WATER_BUCKET))
            || (placedWaterHand == InteractionHand.MAIN_HAND && placedWaterSlot >= 0
                && player.getInventory().getItem(placedWaterSlot).is(Items.WATER_BUCKET));
        if (bucketEquipped) {
            if (player.onGround() || player.isInWater()) {
                cancelPendingWaterPlacement(minecraft, player, "Water bucket equipped too late; landing already occurred.");
                return;
            }

            BlockHitResult currentLanding = findLandingSurface(minecraft, player);
            if (currentLanding == null
                || player.getY() - currentLanding.getLocation().y > MAXIMUM_CLUTCH_HEIGHT
                || !wouldLandingCauseFallDamage(player, currentLanding)) {
                if (pendingWaterWaitTicks >= WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) {
                    cancelPendingWaterPlacement(minecraft, player, "No safe fall-clutch target remained after equipping the water bucket.");
                }
                return;
            }

            BlockHitResult visibleLanding = getReachableLandingHit(minecraft, player, currentLanding);
            if (visibleLanding == null) {
                // Aim at the live collision hit while it moves into actual interaction reach.
                player.lookAt(EntityAnchorArgument.Anchor.EYES, currentLanding.getLocation());
                status = "Water bucket equipped; waiting for a safe landing hit within reach.";
                if (pendingWaterWaitTicks >= WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) {
                    cancelPendingWaterPlacement(minecraft, player, "Landing surface never entered water-bucket reach.");
                }
                return;
            }

            pendingWaterHit = visibleLanding;
            BlockHitResult hit = pendingWaterHit;
            pendingWaterHit = null;
            pendingWaterWaitTicks = 0;
            if (!placeWaterBucket(minecraft, player, hit)) {
                clutchAttemptPending = false;
                setClutchPauseActive(minecraft, false);
            }
            return;
        }

        if (pendingWaterWaitTicks >= BLOCK_SWAP_CONFIRM_TIMEOUT_TICKS) {
            cancelPendingWaterPlacement(minecraft, player, "Water bucket swap was not confirmed; no block fallback was used");
        }
    }

    private static boolean placeWaterBucket(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int previousSlot = originalSelectedSlot >= 0
            ? originalSelectedSlot
            : player.getInventory().getSelectedSlot();
        ItemStack bucket = placedWaterHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : placedWaterSlot >= 0 ? player.getInventory().getItem(placedWaterSlot) : ItemStack.EMPTY;
        if (!bucket.is(Items.WATER_BUCKET)) {
            cancelPendingWaterPlacement(minecraft, player, "Water bucket was not present in the selected clutch slot");
            return false;
        }

        if (placedWaterHand == InteractionHand.MAIN_HAND) {
            player.getInventory().setSelectedSlot(placedWaterSlot);
        }

        BlockHitResult placementHit = getReachableLandingHit(minecraft, player, hit);
        if (placementHit == null) {
            cancelPendingWaterPlacement(
                minecraft,
                player,
                "Water bucket not placed: landing surface is outside reach or no longer safe."
            );
            return false;
        }

        player.lookAt(EntityAnchorArgument.Anchor.EYES, placementHit.getLocation());
        InteractionResult result = minecraft.gameMode.useItemOn(
            player,
            placedWaterHand,
            placementHit
        );
        if (!result.consumesAction()) {
            restoreWaterInventorySwap(minecraft, player);
            restoreSelectedSlot(player);
            clearWaterState();
            actionCooldownTicks = FAILED_ACTION_RETRY_TICKS;
            status = "Water bucket interaction was rejected; no block fallback was used";
            setClutchPauseActive(minecraft, false);
            return false;
        }

        originalSelectedSlot = previousSlot;
        placedWaterPosition = placementHit.getBlockPos().above();
        placedWaterOwner = PlayerIdentitySnapshot.capture(player);
        placedWaterDimension = minecraft.level.dimension().toString();
        waterPlacementWaitTicks = 0;
        waterPickupRequested = false;
        waterPickupAttempts = 0;
        waterPickupRetryTicks = 0;
        waterPickupConfirmationTicks = 0;
        status = "Water placed; waiting for server confirmation";
        setClutchPauseActive(minecraft, true);
        player.swing(placedWaterHand, (placedWaterHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : player.getMainHandItem()).getAttackAnimation(), true);
        actionCooldownTicks = 2;
        waterPickupDelayTicks = 4;
        waterPickupOverallTicks = 0;
        return true;
    }

    /**
     * Confirms that the real top surface detected below the player can be reached
     * from the player's eyes. The hit point comes from the collision ray, so slabs,
     * stairs and other partial-height surfaces are handled without guessing their top Y.
     */
    private static BlockHitResult validateLandingHit(Minecraft minecraft, LocalPlayer player, BlockHitResult candidate) {
        if (minecraft == null || player == null || minecraft.level == null || minecraft.gameMode == null
            || candidate == null || candidate.getType() != HitResult.Type.BLOCK
            || candidate.getDirection() != Direction.UP
            || !minecraft.level.hasChunkAt(candidate.getBlockPos())
            || minecraft.level.getBlockState(candidate.getBlockPos()).isAir()) {
            return null;
        }

        Vec3 eyePosition = player.getEyePosition();
        Vec3 hitLocation = candidate.getLocation();
        double reachDistance = BlockInteractionGuard.getBlockReachDistance();
        if (eyePosition.distanceToSqr(hitLocation) > reachDistance * reachDistance) return null;

        HitResult visibleResult = minecraft.level.clip(new ClipContext(
            eyePosition,
            hitLocation.add(0.0D, -0.01D, 0.0D),
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            player
        ));
        if (!(visibleResult instanceof BlockHitResult visibleHit)
            || visibleHit.getType() != HitResult.Type.BLOCK
            || !visibleHit.getBlockPos().equals(candidate.getBlockPos())
            || visibleHit.getDirection() != Direction.UP) {
            return null;
        }

        return visibleHit;
    }

    /**
     * Prefers a camera-visible hit, but accepts the real downward collision hit when it is
     * still an UP-facing, safe surface inside interaction reach. This avoids losing a clutch
     * to a tiny eye-raycast miss on slab or stair edges.
     */
    private static BlockHitResult getReachableLandingHit(
        Minecraft minecraft,
        LocalPlayer player,
        BlockHitResult candidate
    ) {
        BlockHitResult visibleHit = validateLandingHit(minecraft, player, candidate);
        if (visibleHit != null) {
            return visibleHit;
        }
        if (minecraft == null || player == null || minecraft.level == null || minecraft.gameMode == null
            || candidate == null || candidate.getType() != HitResult.Type.BLOCK
            || candidate.getDirection() != Direction.UP
            || !minecraft.level.hasChunkAt(candidate.getBlockPos())
            || !isSafeLandingSurface(minecraft, candidate)) {
            return null;
        }

        double reachDistance = BlockInteractionGuard.getBlockReachDistance();
        return player.getEyePosition().distanceToSqr(candidate.getLocation()) <= reachDistance * reachDistance
            ? candidate
            : null;
    }

    private static void cancelPendingWaterPlacement(Minecraft minecraft, LocalPlayer player, String finalStatus) {
        if (!restoreWaterInventorySwap(minecraft, player)) return;
        restoreSelectedSlot(player);
        clearWaterState();
        clutchAttemptPending = false;
        actionCooldownTicks = FAILED_ACTION_RETRY_TICKS;
        status = finalStatus;
        setClutchPauseActive(minecraft, false);
    }

    private static boolean tryBlockClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int slot = findSafeBlockSlot(player);
        if (slot < 0
            || (slot >= 9 && !(player.containerMenu instanceof InventoryMenu))) return false;

        int previousSlot = player.getInventory().getSelectedSlot();
        if (slot >= 9) {
            int temporaryHotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "block-clutch");
            if (temporaryHotbarSlot < 0) {
                status = "Block clutch skipped: no empty hotbar slot is available; existing hotbar items were preserved.";
                return false;
            }

            // Wait for the safe block to arrive in a reserved empty hotbar slot.
            pendingBlockInventorySlot = slot;
            pendingBlockHotbarSlot = temporaryHotbarSlot;
            pendingBlockOriginalSelectedSlot = previousSlot;
            pendingBlockDisplacedHotbarItem = player.getInventory().getItem(temporaryHotbarSlot).copy();
            pendingBlockInventoryItemSnapshot = player.getInventory().getItem(slot).copy();
            pendingBlockItem = pendingBlockInventoryItemSnapshot.getItem();
            pendingBlockHit = hit;
            pendingBlockOwner = PlayerIdentitySnapshot.capture(player);
            pendingBlockDimension = minecraft.level.dimension().toString();
            pendingBlockWaitTicks = 0;
            pendingBlockRestoreTicks = 0;

            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                slot,
                temporaryHotbarSlot,
                ContainerInput.SWAP,
                player
            );
            status = "Equipping a safe block from inventory before clutching";
            setClutchPauseActive(minecraft, true);
            return true;
        }

        player.getInventory().setSelectedSlot(slot);
        InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.getInventory().setSelectedSlot(previousSlot);
        if (!result.consumesAction()) return false;

        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
    }

    private static void tickPendingBlockClutch(Minecraft minecraft, LocalPlayer player) {
        if (pendingBlockInventorySlot < 9) return;

        if (pendingBlockOwner != null && !pendingBlockOwner.matches(player)) {
            if (canRebindPendingBlockSwap(player)) {
                pendingBlockOwner = PlayerIdentitySnapshot.capture(player);
            } else {
                clearPendingBlockState();
                clutchAttemptPending = false;
                status = "Block clutch cancelled after respawn; inventory was left untouched.";
                setClutchPauseActive(minecraft, false);
                return;
            }
        }

        if (pendingBlockDimension == null
            || !minecraft.level.dimension().toString().equals(pendingBlockDimension)) {
            cancelPendingBlockClutch(minecraft, player, "Block clutch cancelled after dimension change");
            return;
        }

        if (!closeBlockingScreen(minecraft, player)) {
            pendingBlockWaitTicks++;
            status = "Closing the open screen before completing the block clutch";
            return;
        }

        if (pendingBlockRestoreTicks > 0) {
            pendingBlockRestoreTicks--;
            if (pendingBlockRestoreTicks == 0) {
                if (!restorePendingBlockSwap(minecraft, player)) return;
                clutchAttemptPending = false;
                status = "Fall clutch: placed a safe block";
                actionCooldownTicks = ACTION_COOLDOWN_TICKS;
                setClutchPauseActive(minecraft, false);
            }
            return;
        }

        if (++pendingBlockWaitTicks > BLOCK_SWAP_CONFIRM_TIMEOUT_TICKS) {
            cancelPendingBlockClutch(minecraft, player, "Block inventory swap timed out; inventory restored where safe");
            return;
        }

        int selectedSlot = player.getInventory().getSelectedSlot();
        if (selectedSlot != pendingBlockOriginalSelectedSlot && selectedSlot != pendingBlockHotbarSlot) {
            cancelPendingBlockClutch(minecraft, player, "Block clutch cancelled because the selected slot changed");
            return;
        }

        if (!isPendingBlockSwapApplied(player)) {
            status = "Waiting for the server to confirm the safe-block inventory swap";
            return;
        }

        if (player.onGround() || player.isInWater()) {
            cancelPendingBlockClutch(minecraft, player, "Block clutch target was lost before the inventory swap completed");
            return;
        }

        BlockHitResult currentLanding = findLandingSurface(minecraft, player);
        if (currentLanding == null
            || player.getY() - currentLanding.getLocation().y > MAXIMUM_CLUTCH_HEIGHT
            || !wouldLandingCauseFallDamage(player, currentLanding)) {
            status = "Block equipped; waiting for a safe landing surface";
            if (pendingBlockWaitTicks >= BLOCK_SWAP_CONFIRM_TIMEOUT_TICKS) {
                cancelPendingBlockClutch(minecraft, player, "Safe block landing surface was lost before placement");
            }
            return;
        }

        BlockHitResult placementHit = getReachableLandingHit(minecraft, player, currentLanding);
        if (placementHit == null) {
            status = "Block equipped; waiting for the landing surface to enter reach";
            if (pendingBlockWaitTicks >= BLOCK_SWAP_CONFIRM_TIMEOUT_TICKS) {
                cancelPendingBlockClutch(minecraft, player, "Landing surface did not enter block interaction reach");
            }
            return;
        }

        player.getInventory().setSelectedSlot(pendingBlockHotbarSlot);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, placementHit.getLocation());
        InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, placementHit);
        if (!result.consumesAction()) {
            cancelPendingBlockClutch(minecraft, player, "Server rejected the safe-block clutch; inventory restored where safe");
            return;
        }

        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        pendingBlockRestoreTicks = BLOCK_SWAP_RESTORE_DELAY_TICKS;
        status = "Block clutch accepted; confirming placement before restoring the hotbar";
    }

    private static boolean canRebindPendingBlockSwap(LocalPlayer player) {
        if (player == null || pendingBlockInventorySlot < 9 || pendingBlockInventorySlot >= player.getInventory().getContainerSize()
            || pendingBlockHotbarSlot < 0 || pendingBlockHotbarSlot >= 9 || pendingBlockItem == null) {
            return false;
        }

        ItemStack source = player.getInventory().getItem(pendingBlockInventorySlot);
        ItemStack hotbar = player.getInventory().getItem(pendingBlockHotbarSlot);
        return (ItemStackSnapshotMatcher.matches(source, pendingBlockDisplacedHotbarItem)
                && isExpectedPendingBlockStack(hotbar, true))
            || (ItemStackSnapshotMatcher.matches(source, pendingBlockInventoryItemSnapshot)
                && ItemStackSnapshotMatcher.matches(hotbar, pendingBlockDisplacedHotbarItem));
    }

    private static boolean isExpectedPendingBlockStack(ItemStack current, boolean allowConsumed) {
        if (current.isEmpty()) {
            return allowConsumed && pendingBlockInventoryItemSnapshot.getCount() == 1;
        }
        return !pendingBlockInventoryItemSnapshot.isEmpty()
            && ItemStack.isSameItemSameComponents(current, pendingBlockInventoryItemSnapshot)
            && current.getCount() <= pendingBlockInventoryItemSnapshot.getCount()
            && current.getCount() >= Math.max(1, pendingBlockInventoryItemSnapshot.getCount() - 1);
    }

    private static boolean isPendingBlockSwapApplied(LocalPlayer player) {
        if (player == null || pendingBlockInventorySlot < 9 || pendingBlockInventorySlot >= player.getInventory().getContainerSize()
            || pendingBlockHotbarSlot < 0 || pendingBlockHotbarSlot >= 9 || pendingBlockItem == null) {
            return false;
        }

        ItemStack source = player.getInventory().getItem(pendingBlockInventorySlot);
        ItemStack hotbar = player.getInventory().getItem(pendingBlockHotbarSlot);
        return ItemStackSnapshotMatcher.matches(source, pendingBlockDisplacedHotbarItem)
            && isExpectedPendingBlockStack(hotbar, false);
    }

    private static boolean restorePendingBlockSwap(Minecraft minecraft, LocalPlayer player) {
        if (pendingBlockInventorySlot < 9) return true;
        if (player == null || minecraft == null || minecraft.gameMode == null
            || !closeBlockingScreen(minecraft, player)) {
            return false;
        }

        if (pendingBlockInventorySlot >= player.getInventory().getContainerSize()
            || pendingBlockHotbarSlot < 0 || pendingBlockHotbarSlot >= 9) {
            clearPendingBlockState();
            return true;
        }

        ItemStack source = player.getInventory().getItem(pendingBlockInventorySlot);
        ItemStack hotbar = player.getInventory().getItem(pendingBlockHotbarSlot);
        boolean swapApplied = ItemStackSnapshotMatcher.matches(source, pendingBlockDisplacedHotbarItem)
            && isExpectedPendingBlockStack(hotbar, true);
        boolean swapNeverApplied = ItemStackSnapshotMatcher.matches(source, pendingBlockInventoryItemSnapshot)
            && ItemStackSnapshotMatcher.matches(hotbar, pendingBlockDisplacedHotbarItem);

        if (swapApplied) {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                pendingBlockInventorySlot,
                pendingBlockHotbarSlot,
                ContainerInput.SWAP,
                player
            );
        } else if (!swapNeverApplied) {
            LOGGER.warning("Block clutch inventory swap no longer matches its snapshots; leaving current items untouched.");
        }

        clearPendingBlockState();
        return true;
    }

    private static void cancelPendingBlockClutch(Minecraft minecraft, LocalPlayer player, String finalStatus) {
        if (!restorePendingBlockSwap(minecraft, player)) return;
        clutchAttemptPending = false;
        actionCooldownTicks = FAILED_ACTION_RETRY_TICKS;
        status = finalStatus;
        setClutchPauseActive(minecraft, false);
    }

    private static void clearPendingBlockState() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && pendingBlockOriginalSelectedSlot >= 0 && pendingBlockHotbarSlot >= 0
            && player.getInventory().getSelectedSlot() == pendingBlockHotbarSlot) {
            player.getInventory().setSelectedSlot(pendingBlockOriginalSelectedSlot);
        }
        HotbarSlotPolicy.release("block-clutch");
        pendingBlockInventorySlot = -1;
        pendingBlockHotbarSlot = -1;
        pendingBlockOriginalSelectedSlot = -1;
        pendingBlockDisplacedHotbarItem = ItemStack.EMPTY;
        pendingBlockInventoryItemSnapshot = ItemStack.EMPTY;
        pendingBlockItem = null;
        pendingBlockHit = null;
        pendingBlockOwner = null;
        pendingBlockDimension = null;
        pendingBlockWaitTicks = 0;
        pendingBlockRestoreTicks = 0;
    }

    private static boolean tryBoatClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult landingHit) {
        // BoatItem.use performs a fluid raycast itself; aim at the visible water and use the item.
        Vec3 eyePosition = player.getEyePosition();
        BlockHitResult waterHit = minecraft.level.clip(new ClipContext(
            eyePosition,
            landingHit.getLocation(),
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.ANY,
            player
        ));
        double reachSquared = BlockInteractionGuard.getBlockReachDistance()
            * BlockInteractionGuard.getBlockReachDistance();
        if (waterHit.getType() != HitResult.Type.BLOCK
            || !minecraft.level.getFluidState(waterHit.getBlockPos()).is(FluidTags.WATER)
            || eyePosition.distanceToSqr(waterHit.getLocation()) > reachSquared) return false;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.is(ItemTags.BOATS)) continue;

            originalSelectedSlot = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(slot);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, waterHit.getLocation());
            InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            if (!result.consumesAction()) {
                player.getInventory().setSelectedSlot(originalSelectedSlot);
                originalSelectedSlot = -1;
                continue;
            }
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
            player.getInventory().setSelectedSlot(originalSelectedSlot);
            originalSelectedSlot = -1;
            actionCooldownTicks = ACTION_COOLDOWN_TICKS;
            return true;
        }
        return false;
    }

    private static boolean tryWindCharge(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int slot = findHotbarItem(player, Items.WIND_CHARGE);
        if (slot < 0) return false;

        originalSelectedSlot = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(slot);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, hit.getLocation());
        InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        if (!result.consumesAction()) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
            originalSelectedSlot = -1;
            return false;
        }
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        player.getInventory().setSelectedSlot(originalSelectedSlot);
        originalSelectedSlot = -1;
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
    }

    private static boolean tryPearlClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int slot = findHotbarItem(player, Items.ENDER_PEARL);
        if (slot < 0) return false;

        originalSelectedSlot = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(slot);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, hit.getLocation());
        InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        if (!result.consumesAction()) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
            originalSelectedSlot = -1;
            return false;
        }
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        player.getInventory().setSelectedSlot(originalSelectedSlot);
        originalSelectedSlot = -1;
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
    }

    private static void tickWaterPickup(Minecraft minecraft, LocalPlayer player) {
        // Count airborne and UI-blocked ticks too, but close containers before attempting
        // inventory restoration so an expired recovery cannot become stuck on an open menu.
        boolean screenReady = closeBlockingScreen(minecraft, player);
        if (!screenReady) {
            status = "Closing the open screen before recovering the water bucket";
        }
        if (++waterPickupOverallTicks > WATER_STATE_TIMEOUT_TICKS) {
            if (!screenReady) {
                status = "Water recovery timed out; waiting for the inventory to close before restoring slots";
                return;
            }
            finishWaterPickup(minecraft, player, "Water recovery timed out; Baritone resumed");
            return;
        }
        if (!screenReady) return;
        if (waterPickupDelayTicks > 0) {
            waterPickupDelayTicks--;
            return;
        }
        if (placedWaterPosition == null) {
            finishWaterPickup(minecraft, player, "Water clutch recovery ended; no placed-water position remained");
            return;
        }

        BlockPos waterPosition = placedWaterPosition;
        if (placedWaterOwner != null && !placedWaterOwner.matches(player)) {
            if (canRebindWaterState(player)) {
                placedWaterOwner = PlayerIdentitySnapshot.capture(player);
                status = "Recovered water clutch inventory state after respawn";
                setClutchPauseActive(minecraft, true);
            } else {
                finishWaterPickup(minecraft, player, "Water clutch cancelled after respawn; inventory was left untouched");
                return;
            }
        }
        if (placedWaterDimension == null
            || !minecraft.level.dimension().toString().equals(placedWaterDimension)) {
            finishWaterPickup(minecraft, player, "Water clutch cancelled after dimension change");
            return;
        }
        if (placedWaterHand == InteractionHand.MAIN_HAND && placedWaterSlot >= 0
            && player.getInventory().getSelectedSlot() != placedWaterSlot) {
            finishWaterPickup(minecraft, player, "Water pickup cancelled because the selected slot changed");
            return;
        }

        boolean sourceStillWater = minecraft.level.hasChunkAt(waterPosition)
            && minecraft.level.getFluidState(waterPosition).isSource()
            && minecraft.level.getFluidState(waterPosition).is(FluidTags.WATER);
        ItemStack currentWaterStack = placedWaterHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : placedWaterSlot >= 0 ? player.getInventory().getItem(placedWaterSlot) : ItemStack.EMPTY;
        if (!sourceStillWater && currentWaterStack.is(Items.WATER_BUCKET) && !waterPickupRequested) {
            finishWaterPickup(minecraft, player, "Water placement was not confirmed; the water bucket remains available.");
            return;
        }

        if (player.onGround() && !player.isInWater()
            && waterPickupOverallTicks > WATER_GROUNDED_RECOVERY_TIMEOUT_TICKS
            && !waterPickupRequested
            && (!sourceStillWater || waterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS)) {
            finishWaterPickup(
                minecraft,
                player,
                "Water clutch ended after landing outside the water; inventory and Baritone state restored."
            );
            return;
        }

        if (waterPickupRequested) {
            ItemStack pickupStack = placedWaterHand == InteractionHand.OFF_HAND
                ? player.getOffhandItem()
                : placedWaterSlot >= 0 ? player.getInventory().getItem(placedWaterSlot) : ItemStack.EMPTY;
            if (pickupStack.is(Items.WATER_BUCKET)) {
                finishWaterPickup(minecraft, player, "Water clutch completed; bucket recovered");
                return;
            }

            if (++waterPickupConfirmationTicks < WATER_PICKUP_CONFIRM_TIMEOUT_TICKS) return;
            waterPickupConfirmationTicks = 0;
            if (!sourceStillWater) {
                finishWaterPickup(minecraft, player, "Water source was removed, but bucket return was not confirmed");
                return;
            }

            waterPickupRequested = false;
            if (waterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
                finishWaterPickup(minecraft, player, "Water was placed, but bucket return was not confirmed");
            } else {
                waterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
                status = "Water pickup not confirmed; retrying";
            }
            return;
        }

        if (!sourceStillWater) {
            if (++waterPlacementWaitTicks < WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) return;
            finishWaterPickup(minecraft, player, "Water placement was not confirmed by the server");
            return;
        }
        waterPlacementWaitTicks = 0;

        if (waterPickupRetryTicks > 0) {
            waterPickupRetryTicks--;
            return;
        }

        int bucketSlot = placedWaterHand == InteractionHand.OFF_HAND && player.getOffhandItem().is(Items.BUCKET)
            ? OFFHAND_BUCKET_SENTINEL
            : placedWaterSlot >= 0 && player.getInventory().getItem(placedWaterSlot).is(Items.BUCKET)
                ? placedWaterSlot
                : findHotbarItem(player, Items.BUCKET);
        if (bucketSlot < 0) {
            finishWaterPickup(minecraft, player, "Water placed, but no empty bucket is available to retrieve it");
            return;
        }

        if (bucketSlot == OFFHAND_BUCKET_SENTINEL) {
            placedWaterHand = InteractionHand.OFF_HAND;
        } else {
            placedWaterHand = InteractionHand.MAIN_HAND;
            placedWaterSlot = bucketSlot;
            player.getInventory().setSelectedSlot(bucketSlot);
        }
        BlockInteractionGuard.TargetHit waterTargetHit = BlockInteractionGuard.findVisibleFluidHit(minecraft, waterPosition);
        if (waterTargetHit == null) {
            waterPickupAttempts++;
            status = "Water source is not currently visible or reachable; retrying pickup";
            if (waterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
                finishWaterPickup(minecraft, player, "Water source could not be reached for bucket recovery");
            } else {
                waterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
            }
            return;
        }

        player.lookAt(EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        InteractionResult result = minecraft.gameMode.useItemOn(
            player,
            placedWaterHand,
            waterTargetHit.hit()
        );
        waterPickupAttempts++;
        if (result.consumesAction()) {
            waterPickupRequested = true;
            waterPickupConfirmationTicks = 0;
            status = "Water pickup accepted; waiting for bucket return";
            player.swing(placedWaterHand, (placedWaterHand == InteractionHand.OFF_HAND
                ? player.getOffhandItem()
                : player.getMainHandItem()).getAttackAnimation(), true);
            return;
        }

        status = "Water pickup rejected; retrying";
        if (waterPickupAttempts >= WATER_PICKUP_MAX_ATTEMPTS) {
            finishWaterPickup(minecraft, player, "Water bucket pickup was repeatedly rejected");
        } else {
            waterPickupRetryTicks = WATER_PICKUP_RETRY_INTERVAL_TICKS;
        }
    }

    private static void finishWaterPickup(Minecraft minecraft, LocalPlayer player, String finalStatus) {
        if (!restoreWaterInventorySwap(minecraft, player)) return;
        restoreSelectedSlot(player);
        clearWaterState();
        status = finalStatus;
        setClutchPauseActive(minecraft, false);
    }

    private static boolean restoreWaterInventorySwap(Minecraft minecraft, LocalPlayer player) {
        if (placedWaterPosition == null && placedWaterSlot < 0) return true;
        if (player == null) return false;
        if (placedWaterInventorySlot < 9) return true;
        if (placedWaterSwapHotbarSlot < 0 || placedWaterSwapHotbarSlot >= 9) return false;
        if (minecraft == null || minecraft.gameMode == null || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof InventoryMenu)) {
            return false;
        }

        ItemStack currentSource = player.getInventory().getItem(placedWaterInventorySlot);
        ItemStack currentHotbar = player.getInventory().getItem(placedWaterSwapHotbarSlot);
        boolean expectedBucket = currentHotbar.is(Items.WATER_BUCKET)
            || currentHotbar.is(Items.BUCKET)
            || currentHotbar.isEmpty();
        if (ItemStackSnapshotMatcher.matches(currentSource, displacedWaterHotbarItem) && expectedBucket) {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                placedWaterInventorySlot,
                placedWaterSwapHotbarSlot,
                ContainerInput.SWAP,
                player
            );
        } else {
            LOGGER.warning("Water clutch inventory swap no longer matches its snapshot; leaving current items untouched.");
        }

        placedWaterInventorySlot = -1;
        placedWaterSwapHotbarSlot = -1;
        displacedWaterHotbarItem = ItemStack.EMPTY;
        return true;
    }

    private static int findSafeBlockSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (isSafeClutchBlock(player.getInventory().getItem(slot), player)) return slot;
        }
        return -1;
    }

    private static boolean isSafeClutchBlock(ItemStack stack, LocalPlayer player) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) return false;

        BlockState state = blockItem.getBlock().defaultBlockState();
        return !state.isAir()
            && state.getFluidState().isEmpty()
            && !state.hasBlockEntity()
            && !(state.getBlock() instanceof FallingBlock)
            && state.isSolidRender()
            && !state.getCollisionShape(player.level(), BlockPos.ZERO).isEmpty()
            && !isDangerousClutchSurface(state)
            && !stack.is(Items.END_CRYSTAL);
    }

    private static int findHotbarItem(LocalPlayer player, Item item) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).is(item)) return slot;
        }
        return -1;
    }

    private static void restoreSelectedSlot(LocalPlayer player) {
        if (player == null) return;
        if (originalSelectedSlot >= 0
            && player.getInventory().getSelectedSlot() == placedWaterSlot) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
        }
        originalSelectedSlot = -1;
    }

    private static void clearWaterState() {
        HotbarSlotPolicy.release("water-clutch");
        placedWaterSlot = -1;
        placedWaterHand = InteractionHand.MAIN_HAND;
        placedWaterSwapHotbarSlot = -1;
        placedWaterInventorySlot = -1;
        displacedWaterHotbarItem = ItemStack.EMPTY;
        placedWaterPosition = null;
        placedWaterOwner = null;
        placedWaterDimension = null;
        clutchAttemptPending = false;
        pendingWaterHit = null;
        pendingWaterWaitTicks = 0;
        waterPickupDelayTicks = 0;
        waterPlacementWaitTicks = 0;
        waterPickupRequested = false;
        waterPickupAttempts = 0;
        waterPickupRetryTicks = 0;
        waterPickupConfirmationTicks = 0;
        waterPickupOverallTicks = 0;
    }

    private static void setClutchPauseActive(Minecraft minecraft, boolean active) {
        if (!active) {
            if (clutchPauseProcess != null) clutchPauseProcess.setActive(false);
            return;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (registeredClutchBaritone != baritone || clutchPauseProcess == null) {
                // This Baritone API exposes registration but no unregister operation.
                // Deactivate the old owner's process before registering a replacement.
                if (clutchPauseProcess != null) clutchPauseProcess.setActive(false);
                registeredClutchBaritone = baritone;
                clutchPauseProcess = new ClutchPauseProcess();
                baritone.getPathingControlManager().registerProcess(clutchPauseProcess);
            }
            clutchPauseProcess.setActive(true);
            baritonePauseFailureLogged = false;
        } catch (RuntimeException exception) {
            if (!baritonePauseFailureLogged) {
                LOGGER.log(java.util.logging.Level.WARNING, "Unable to register the temporary Baritone clutch pause; continuing without pathing protection.", exception);
                baritonePauseFailureLogged = true;
            }
        }
    }

    private static final class ClutchPauseProcess implements IBaritoneProcess {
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
            // The pending bucket interaction remains owned by AutoClutchController.
        }

        @Override
        public double priority() {
            return 110.0D;
        }

        @Override
        public String displayName0() {
            return "PotatoCraft Fall Clutch";
        }
    }

    /** Returns the latest water/emergency clutch lifecycle state for the Survival settings tab. */
    public static String getStatus() {
        if (!ClientConfig.autoClutchEnabled
            && placedWaterPosition == null
            && pendingWaterHit == null
            && emergencyWaterPosition == null
            && emergencyWaterPlayer == null) {
            return "Disabled. Enable Fall-damage clutch protection in Settings > Survival.";
        }
        return status;
    }

    /** Returns whether a clutch currently owns the selected hotbar slot or bucket placement state. */
    public static boolean isClutchPending() {
        return clutchAttemptPending
            || placedWaterPosition != null
            || pendingWaterHit != null
            || emergencyWaterPosition != null
            || emergencyWaterPlayer != null
            || placedWaterInventorySlot >= 9
            || pendingBlockInventorySlot >= 9
            || emergencyWaterInventorySlot >= 9
            || (clutchPauseProcess != null && clutchPauseProcess.isActive());
    }

    public static void reset() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            // Preserve bucket/inventory snapshots for a safe rebind after respawn,
            // but never leave Baritone's temporary clutch pause active while disconnected.
            clutchAttemptPending = false;
            actionCooldownTicks = 0;
            emergencyWaterRetryTicks = 0;
            setClutchPauseActive(minecraft, false);
            return;
        }

        boolean emergencyWaterRestored = true;
        if (emergencyWaterPlayer != null && emergencyWaterPlayer.matches(player)) {
            emergencyWaterRestored = restoreEmergencyWaterSlot(minecraft, player);
        } else if (emergencyWaterPlayer != null && !emergencyWaterPlayer.matches(player)) {
            if (canRebindEmergencyWater(player)) {
                emergencyWaterPlayer = PlayerIdentitySnapshot.capture(player);
                emergencyWaterRestored = restoreEmergencyWaterSlot(minecraft, player);
            } else {
                // Centralized reset keeps every emergency counter and snapshot synchronized.
                clearEmergencyWaterState();
            }
        }
        boolean waterSwapRestored = restoreWaterInventorySwap(minecraft, player);
        if (waterSwapRestored) restoreSelectedSlot(player);
        boolean blockSwapRestored = restorePendingBlockSwap(minecraft, player);

        actionCooldownTicks = 0;
        if (waterSwapRestored) {
            clearWaterState();
        }
        if (emergencyWaterRestored) {
            clearEmergencyWaterState();
        }
        if (waterSwapRestored && emergencyWaterRestored && blockSwapRestored) {
            clutchAttemptPending = false;
            emergencyWaterRetryTicks = 0;
            status = "Idle";
            setClutchPauseActive(minecraft, false);
        }
    }
}