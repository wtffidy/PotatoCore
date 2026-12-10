package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;

import java.util.logging.Level;
import java.util.logging.Logger;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemTags;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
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
    private static final Logger LOGGER = Logger.getLogger(AutoClutchController.class.getName());
    private static final double MAXIMUM_CLUTCH_HEIGHT = 12.0D;
    private static final double MAXIMUM_INTERACTION_DISTANCE_SQUARED = 20.25D;
    private static final int ACTION_COOLDOWN_TICKS = 12;
    private static final int FAILED_ACTION_RETRY_TICKS = 3;
    private static final int WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS = 20;
    private static final int WATER_PICKUP_CONFIRM_TIMEOUT_TICKS = 12;
    private static final int WATER_PICKUP_RETRY_INTERVAL_TICKS = 3;
    private static final int WATER_PICKUP_MAX_ATTEMPTS = 5;
    private static int actionCooldownTicks;
    private static int placedWaterSlot = -1;
    private static InteractionHand placedWaterHand = InteractionHand.MAIN_HAND;
    private static int placedWaterSwapHotbarSlot = -1;
    private static int placedWaterInventorySlot = -1;
    private static ItemStack displacedWaterHotbarItem = ItemStack.EMPTY;
    private static int originalSelectedSlot = -1;
    private static BlockPos placedWaterPosition;
    private static LocalPlayer placedWaterOwner;
    private static String placedWaterDimension;
    private static boolean clutchAttemptPending;
    private static BlockHitResult pendingWaterHit;
    private static int pendingWaterWaitTicks;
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
    private static LocalPlayer emergencyWaterPlayer;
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
        if (emergencyWaterPlayer != null && emergencyWaterPlayer != player) {
            if (canRebindEmergencyWater(player)) {
                emergencyWaterPlayer = player;
                status = "Recovered emergency water inventory state after respawn";
                setClutchPauseActive(minecraft, true);
            } else {
                emergencyWaterPosition = null;
                emergencyWaterDimension = null;
                emergencyWaterOverallTicks = 0;
                emergencyWaterOriginalSlot = -1;
                emergencyWaterHotbarSlot = -1;
                emergencyWaterInventorySlot = -1;
                emergencyWaterPickupDelayTicks = 0;
                emergencyWaterWaitTicks = 0;
                emergencyWaterRetryTicks = 0;
                emergencyWaterPickupRequested = false;
                emergencyWaterPickupAttempts = 0;
                emergencyWaterPickupRetryTicks = 0;
                emergencyWaterPickupConfirmationTicks = 0;
                emergencyWaterPlayer = null;
                emergencyWaterPickupSlot = -1;
                emergencyDisplacedHotbarItem = ItemStack.EMPTY;
                status = "Emergency water recovery ended; current inventory was left untouched";
                setClutchPauseActive(minecraft, false);
            }
        }
        if (emergencyWaterPosition != null) {
            setClutchPauseActive(minecraft, true);
            if (minecraft.gui.screen() != null) {
                minecraft.gui.setScreen(null);
                if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                    player.closeContainer();
                    return;
                }
            }
            tickEmergencyWaterPickup(minecraft, player);
            return;
        }

        if (emergencyWaterPlayer == player && emergencyWaterInventorySlot >= 9) {
            if (!restoreEmergencyWaterSlot(minecraft, player)) return;
        }

        if (!player.isOnFire() && !player.isInLava()) return;
        if (minecraft.level.dimension() == net.minecraft.world.level.Level.NETHER) {
            status = "Emergency water unavailable in the Nether";
            return;
        }

        if (minecraft.gui.screen() != null) {
            minecraft.gui.setScreen(null);
            if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                player.closeContainer();
                return;
            }
        }
        if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
            player.closeContainer();
            return;
        }
        if (player.isUsingItem()) player.stopUsingItem();

        int bucketSlot = findWaterBucketSlot(player);
        if (bucketSlot < 0) {
            status = "Emergency extinguish: no water bucket in inventory";
            return;
        }
        emergencyWaterPlayer = player;
        emergencyWaterPickupSlot = -1;
        emergencyWaterOriginalSlot = player.getInventory().getSelectedSlot();
        if (bucketSlot >= 9) {
            emergencyWaterHotbarSlot = emergencyWaterOriginalSlot;
            emergencyWaterInventorySlot = bucketSlot;
            emergencyDisplacedHotbarItem = player.getInventory().getItem(emergencyWaterHotbarSlot).copy();
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                emergencyWaterInventorySlot,
                emergencyWaterHotbarSlot,
                net.minecraft.world.inventory.ContainerInput.SWAP,
                player
            );
            if (!player.getInventory().getItem(emergencyWaterHotbarSlot).is(Items.WATER_BUCKET)) {
                restoreEmergencyWaterSlot(minecraft, player);
                emergencyWaterRetryTicks = FAILED_ACTION_RETRY_TICKS;
                status = "Emergency water bucket swap was rejected";
                return;
            }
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

        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(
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
            for (int y = -1; y >= -2; y--) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos support = playerPosition.offset(x, y, z);
                    BlockPos waterPosition = support.above();
                    if (!minecraft.level.hasChunkAt(support) || !minecraft.level.hasChunkAt(waterPosition)) continue;
                    net.minecraft.world.level.block.state.BlockState supportState = minecraft.level.getBlockState(support);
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
        if (++emergencyWaterOverallTicks > WATER_STATE_TIMEOUT_TICKS) {
            finishEmergencyWaterPickup(minecraft, player, "Emergency water recovery timed out; Baritone resumed");
            return;
        }
        if (minecraft.gui.screen() != null) {
            minecraft.gui.setScreen(null);
            if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                player.closeContainer();
                return;
            }
        }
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
            if (++emergencyWaterWaitTicks > 60) {
                finishEmergencyWaterPickup(minecraft, player, "Emergency water retrieval stopped while hazards persisted");
            }
            return;
        }

        boolean sourceStillWater = minecraft.level.hasChunkAt(emergencyWaterPosition)
            && minecraft.level.getFluidState(emergencyWaterPosition).isSource()
            && minecraft.level.getFluidState(emergencyWaterPosition).is(net.minecraft.tags.FluidTags.WATER);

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
        if (bucketSlot < 0 || !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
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
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(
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
                && matchesStackSnapshot(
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
                && matchesStackSnapshot(
                    player.getInventory().getItem(placedWaterInventorySlot),
                    displacedWaterHotbarItem
                );
        }

        return true;
    }

    private static void finishEmergencyWaterPickup(Minecraft minecraft, LocalPlayer player, String finalStatus) {
        if (!restoreEmergencyWaterSlot(minecraft, player)) return;
        emergencyWaterPosition = null;
        emergencyWaterWaitTicks = 0;
        emergencyWaterPickupRequested = false;
        emergencyWaterPickupAttempts = 0;
        emergencyWaterPickupRetryTicks = 0;
        emergencyWaterPickupConfirmationTicks = 0;
        status = finalStatus;
        setClutchPauseActive(minecraft, false);
    }

    private static boolean restoreEmergencyWaterSlot(Minecraft minecraft, LocalPlayer player) {
        if (player == null) return false;

        if (emergencyWaterInventorySlot >= 9) {
            if (minecraft == null || minecraft.gameMode == null || minecraft.gui.screen() != null
                || !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                return false;
            }

            ItemStack currentSource = player.getInventory().getItem(emergencyWaterInventorySlot);
            ItemStack currentHotbar = player.getInventory().getItem(emergencyWaterHotbarSlot);
            boolean expectedBucket = currentHotbar.is(Items.WATER_BUCKET)
                || currentHotbar.is(Items.BUCKET)
                || currentHotbar.isEmpty();
            if (matchesStackSnapshot(currentSource, emergencyDisplacedHotbarItem) && expectedBucket) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    emergencyWaterInventorySlot,
                    emergencyWaterHotbarSlot,
                    net.minecraft.world.inventory.ContainerInput.SWAP,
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
        return true;
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft == null) return;
        if (actionCooldownTicks > 0) actionCooldownTicks--;
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            reset();
            return;
        }

        LocalPlayer player = minecraft.player;
        if (emergencyWaterPosition != null || emergencyWaterPlayer == player) {
            setClutchPauseActive(minecraft, true);
            return;
        }
        if (placedWaterPosition != null) {
            setClutchPauseActive(minecraft, true);
            tickWaterPickup(minecraft, player);
            return;
        }
        if (pendingWaterHit != null) {
            setClutchPauseActive(minecraft, true);
            tickPendingWaterPlacement(minecraft, player);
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
        boolean landingOutsideInteractionReach =
            player.getEyePosition().distanceToSqr(landingHit.getLocation()) > MAXIMUM_INTERACTION_DISTANCE_SQUARED;
        if (!wouldLandingCauseFallDamage(player, landingHit)) {
            status = "Fall clutch: predicted landing does not require a clutch.";
            clutchAttemptPending = false;
            setClutchPauseActive(minecraft, false);
            return;
        }

        clutchAttemptPending = true;
        setClutchPauseActive(minecraft, true);
        if (minecraft.gui.screen() != null) {
            minecraft.gui.setScreen(null);
            if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                player.closeContainer();
                actionCooldownTicks = 1;
                return;
            }
        }
        if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
            player.closeContainer();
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
        boolean waterPlacementUnavailable = minecraft.level.dimension() == net.minecraft.world.level.Level.NETHER;
        if (waterBucketSlot >= 0 && !waterPlacementUnavailable) {
            // A bucket in the main inventory needs a container swap. Start that swap as soon
            // as the landing is identified, then wait for reach instead of losing a tick late.
            if (landingOutsideInteractionReach && waterBucketSlot < 9) {
                status = "Fall clutch: waiting for the landing surface to enter bucket reach.";
                clutchAttemptPending = false;
                setClutchPauseActive(minecraft, false);
                return;
            }

            if (tryWaterClutch(minecraft, player, landingHit, waterBucketSlot)) {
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
            status = "Fall clutch: placed a safe block";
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

        for (int sample = 0; sample < 5; sample++) {
            double offsetX = sample == 1 ? sampleOffset : sample == 2 ? -sampleOffset : 0.0D;
            double offsetZ = sample == 3 ? sampleOffset : sample == 4 ? -sampleOffset : 0.0D;
            Vec3 start = player.position().add(offsetX, 0.1D, offsetZ);
            Vec3 end = start.add(0.0D, -16.0D, 0.0D);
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
            && !supportState.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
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
            || minecraft.level.dimension() == net.minecraft.world.level.Level.NETHER
            || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)
            || minecraft.gameMode == null) {
            status = "Water bucket found, but the inventory or landing target is not ready";
            return false;
        }

        int previousSlot = player.getInventory().getSelectedSlot();
        placedWaterHand = offhandBucket ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        placedWaterSlot = offhandBucket ? -1 : slot >= 9 ? previousSlot : slot;
        placedWaterSwapHotbarSlot = placedWaterSlot;
        originalSelectedSlot = previousSlot;
        placedWaterOwner = player;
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
                net.minecraft.world.inventory.ContainerInput.SWAP,
                player
            );
            status = "Equipping water bucket from inventory before clutching";
            setClutchPauseActive(minecraft, true);
            return true;
        }

        player.getInventory().setSelectedSlot(placedWaterSlot);
        return placeWaterBucket(minecraft, player, hit);
    }

    private static void tickPendingWaterPlacement(Minecraft minecraft, LocalPlayer player) {
        if (placedWaterOwner != null && placedWaterOwner != player) {
            if (canRebindWaterState(player)) {
                placedWaterOwner = player;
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

        if (minecraft.gui.screen() != null
            || !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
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
                if (++pendingWaterWaitTicks >= WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) {
                    cancelPendingWaterPlacement(minecraft, player, "No safe fall-clutch target remained after equipping the water bucket.");
                }
                return;
            }

            pendingWaterHit = currentLanding;
            if (player.getEyePosition().distanceToSqr(currentLanding.getLocation())
                > BlockInteractionGuard.getBlockReachDistance() * BlockInteractionGuard.getBlockReachDistance()) {
                status = "Water bucket equipped; waiting for the landing surface to enter reach.";
                if (++pendingWaterWaitTicks >= WATER_PLACEMENT_CONFIRM_TIMEOUT_TICKS) {
                    cancelPendingWaterPlacement(minecraft, player, "Landing surface never entered reach after equipping the water bucket.");
                }
                return;
            }

            BlockHitResult hit = pendingWaterHit;
            pendingWaterHit = null;
            pendingWaterWaitTicks = 0;
            if (!placeWaterBucket(minecraft, player, hit)) {
                clutchAttemptPending = false;
                setClutchPauseActive(minecraft, false);
            }
            return;
        }

        if (++pendingWaterWaitTicks >= 8) {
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

        BlockHitResult validatedHit = validateLandingHit(minecraft, player, hit);
        if (validatedHit == null) {
            cancelPendingWaterPlacement(
                minecraft,
                player,
                "Water bucket not placed: landing block is not visible within block reach."
            );
            return false;
        }

        player.lookAt(
            net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
            validatedHit.getLocation()
        );
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(
            player,
            placedWaterHand,
            validatedHit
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
        placedWaterPosition = validatedHit.getBlockPos().above();
        placedWaterOwner = player;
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
     * Revalidates the vertical landing hit from the player's eye position and actual block reach.
     * This prevents sending a stale or out-of-range hit when the falling player has moved.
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
        if (eyePosition.distanceToSqr(hitLocation) > reachDistance * reachDistance) {
            return null;
        }

        Vec3 rayEnd = hitLocation.add(0.0D, -0.01D, 0.0D);
        HitResult visibleResult = minecraft.level.clip(new ClipContext(
            eyePosition,
            rayEnd,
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
            || (slot >= 9 && !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu))) return false;

        int previousSlot = player.getInventory().getSelectedSlot();
        if (slot >= 9) {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                slot,
                previousSlot,
                net.minecraft.world.inventory.ContainerInput.SWAP,
                player
            );
            if (!isSafeClutchBlock(player.getInventory().getItem(previousSlot), player)) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    slot,
                    previousSlot,
                    net.minecraft.world.inventory.ContainerInput.SWAP,
                    player
                );
                return false;
            }
        } else {
            player.getInventory().setSelectedSlot(slot);
        }

        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        if (slot >= 9) {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                slot,
                previousSlot,
                net.minecraft.world.inventory.ContainerInput.SWAP,
                player
            );
        } else {
            player.getInventory().setSelectedSlot(previousSlot);
        }

        if (!result.consumesAction()) return false;

        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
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
            || !minecraft.level.getFluidState(waterHit.getBlockPos()).is(net.minecraft.tags.FluidTags.WATER)
            || eyePosition.distanceToSqr(waterHit.getLocation()) > reachSquared) return false;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.is(ItemTags.BOATS)) continue;

            originalSelectedSlot = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(slot);
            player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, waterHit.getLocation());
            net.minecraft.world.InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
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
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, hit.getLocation());
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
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
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, hit.getLocation());
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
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
        // Count airborne and UI-blocked ticks too, preventing an indefinite Baritone pause.
        if (++waterPickupOverallTicks > WATER_STATE_TIMEOUT_TICKS) {
            finishWaterPickup(minecraft, player, "Water recovery timed out; Baritone resumed");
            return;
        }
        if (minecraft.gui.screen() != null) {
            minecraft.gui.setScreen(null);
            if (!(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
                player.closeContainer();
                return;
            }
        }
        if (waterPickupDelayTicks > 0) {
            waterPickupDelayTicks--;
            return;
        }
        if ((!player.onGround() && !player.isInWater()) || placedWaterPosition == null) return;

        BlockPos waterPosition = placedWaterPosition;
        if (placedWaterOwner != null && placedWaterOwner != player) {
            if (canRebindWaterState(player)) {
                placedWaterOwner = player;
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
            && minecraft.level.getFluidState(waterPosition).is(net.minecraft.tags.FluidTags.WATER);
        ItemStack currentWaterStack = placedWaterHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : placedWaterSlot >= 0 ? player.getInventory().getItem(placedWaterSlot) : ItemStack.EMPTY;
        if (!sourceStillWater && currentWaterStack.is(Items.WATER_BUCKET) && !waterPickupRequested) {
            finishWaterPickup(minecraft, player, "Water placement was not confirmed; the water bucket remains available.");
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
            ? -2
            : placedWaterSlot >= 0 && player.getInventory().getItem(placedWaterSlot).is(Items.BUCKET)
                ? placedWaterSlot
                : findHotbarItem(player, Items.BUCKET);
        if (bucketSlot < 0) {
            finishWaterPickup(minecraft, player, "Water placed, but no empty bucket is available to retrieve it");
            return;
        }

        if (bucketSlot == -2) {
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

        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, waterTargetHit.aimPoint());
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(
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
            || !(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) {
            return false;
        }

        ItemStack currentSource = player.getInventory().getItem(placedWaterInventorySlot);
        ItemStack currentHotbar = player.getInventory().getItem(placedWaterSwapHotbarSlot);
        boolean expectedBucket = currentHotbar.is(Items.WATER_BUCKET)
            || currentHotbar.is(Items.BUCKET)
            || currentHotbar.isEmpty();
        if (matchesStackSnapshot(currentSource, displacedWaterHotbarItem) && expectedBucket) {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                placedWaterInventorySlot,
                placedWaterSwapHotbarSlot,
                net.minecraft.world.inventory.ContainerInput.SWAP,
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
            && !stack.is(Items.TNT)
            && !stack.is(Items.END_CRYSTAL)
            && !stack.is(Items.RESPAWN_ANCHOR);
    }

    private static int findHotbarItem(LocalPlayer player, net.minecraft.world.item.Item item) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).is(item)) return slot;
        }
        return -1;
    }

    private static boolean matchesStackSnapshot(ItemStack current, ItemStack snapshot) {
        if (current.isEmpty() || snapshot.isEmpty()) {
            return current.isEmpty() && snapshot.isEmpty();
        }

        return ItemStack.isSameItemSameComponents(current, snapshot)
            && current.getCount() == snapshot.getCount();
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
                // Unregister the old process before changing Baritone owners.
                if (registeredClutchBaritone != null && clutchPauseProcess != null) {
                    registeredClutchBaritone.getPathingControlManager().unregisterProcess(clutchPauseProcess);
                    clutchPauseProcess.setActive(false);
                }
                registeredClutchBaritone = baritone;
                clutchPauseProcess = new ClutchPauseProcess();
                baritone.getPathingControlManager().registerProcess(clutchPauseProcess);
            }
            clutchPauseProcess.setActive(true);
            baritonePauseFailureLogged = false;
        } catch (RuntimeException exception) {
            if (!baritonePauseFailureLogged) {
                LOGGER.log(Level.WARNING, "Unable to register the temporary Baritone clutch pause; continuing without pathing protection.", exception);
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
        if (emergencyWaterPlayer == player) {
            emergencyWaterRestored = restoreEmergencyWaterSlot(minecraft, player);
        } else if (emergencyWaterPlayer != null && emergencyWaterPlayer != player) {
            if (canRebindEmergencyWater(player)) {
                emergencyWaterPlayer = player;
                emergencyWaterRestored = restoreEmergencyWaterSlot(minecraft, player);
            } else {
                emergencyWaterPosition = null;
                emergencyWaterDimension = null;
                emergencyWaterOverallTicks = 0;
                emergencyWaterOriginalSlot = -1;
                emergencyWaterHotbarSlot = -1;
                emergencyWaterInventorySlot = -1;
                emergencyWaterPickupDelayTicks = 0;
                emergencyWaterWaitTicks = 0;
                emergencyWaterPickupRequested = false;
                emergencyWaterPickupAttempts = 0;
                emergencyWaterPickupRetryTicks = 0;
                emergencyWaterPickupConfirmationTicks = 0;
                emergencyWaterPlayer = null;
                emergencyWaterPickupSlot = -1;
                emergencyDisplacedHotbarItem = ItemStack.EMPTY;
            }
        }
        boolean waterSwapRestored = restoreWaterInventorySwap(minecraft, player);
        if (waterSwapRestored) restoreSelectedSlot(player);

        actionCooldownTicks = 0;
        if (waterSwapRestored) {
            placedWaterSlot = -1;
            placedWaterHand = InteractionHand.MAIN_HAND;
            placedWaterSwapHotbarSlot = -1;
            placedWaterInventorySlot = -1;
            displacedWaterHotbarItem = ItemStack.EMPTY;
            originalSelectedSlot = -1;
            placedWaterPosition = null;
            pendingWaterHit = null;
            pendingWaterWaitTicks = 0;
            placedWaterOwner = null;
            placedWaterDimension = null;
            waterPickupDelayTicks = 0;
            waterPlacementWaitTicks = 0;
            waterPickupRequested = false;
            waterPickupAttempts = 0;
            waterPickupRetryTicks = 0;
            waterPickupConfirmationTicks = 0;
            waterPickupOverallTicks = 0;
        }
        if (emergencyWaterRestored) {
            emergencyWaterPosition = null;
            emergencyWaterOriginalSlot = -1;
            emergencyWaterHotbarSlot = -1;
            emergencyWaterInventorySlot = -1;
            emergencyWaterPickupDelayTicks = 0;
            emergencyWaterWaitTicks = 0;
            emergencyWaterRetryTicks = 0;
            emergencyWaterPickupRequested = false;
            emergencyWaterPickupAttempts = 0;
            emergencyWaterPickupRetryTicks = 0;
            emergencyWaterPickupConfirmationTicks = 0;
            emergencyWaterPlayer = null;
            emergencyWaterPickupSlot = -1;
            emergencyDisplacedHotbarItem = ItemStack.EMPTY;
        }
        if (waterSwapRestored && emergencyWaterRestored) {
            clutchAttemptPending = false;
            emergencyWaterRetryTicks = 0;
            status = "Idle";
            setClutchPauseActive(minecraft, false);
        }
    }
}