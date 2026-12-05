package com.tato.potatocraft.fabric.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Performs last-second client-side fall clutches using items already in the hotbar. */
public final class AutoClutchController {
    private static final float MINIMUM_FALL_DISTANCE = 1.5F;
    private static final double MAXIMUM_CLUTCH_HEIGHT = 3.25D;
    private static final double MAXIMUM_INTERACTION_DISTANCE_SQUARED = 18.0D;
    private static final int ACTION_COOLDOWN_TICKS = 12;
    private static int actionCooldownTicks;
    private static int placedWaterSlot = -1;
    private static int originalSelectedSlot = -1;
    private static BlockPos placedWaterPosition;
    private static int waterPickupDelayTicks;

    private AutoClutchController() {
    }

    public static void tick(Minecraft minecraft) {
        if (actionCooldownTicks > 0) actionCooldownTicks--;
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            reset();
            return;
        }

        LocalPlayer player = minecraft.player;
        if (placedWaterPosition != null) {
            tickWaterPickup(minecraft, player);
            return;
        }

        if (!ClientConfig.autoClutchEnabled
            || minecraft.gui.screen() != null
            || player.isSpectator()
            || player.isFallFlying()
            || player.isPassenger()
            || player.onGround()
            || player.getDeltaMovement().y >= -0.55D
            || player.fallDistance < MINIMUM_FALL_DISTANCE
            || actionCooldownTicks > 0) {
            return;
        }

        BlockHitResult landingHit = findLandingSurface(minecraft, player);
        if (landingHit == null
            || player.getY() - landingHit.getLocation().y > MAXIMUM_CLUTCH_HEIGHT
            || player.getEyePosition().distanceToSqr(landingHit.getLocation()) > MAXIMUM_INTERACTION_DISTANCE_SQUARED) {
            return;
        }

        if (tryWaterClutch(minecraft, player, landingHit)) return;
        if (tryBlockClutch(minecraft, player, landingHit)) return;
        if (tryBoatClutch(minecraft, player, landingHit)) return;
        if (tryWindCharge(minecraft, player, landingHit)) return;
        tryPearlClutch(minecraft, player, landingHit);
    }

    private static BlockHitResult findLandingSurface(Minecraft minecraft, LocalPlayer player) {
        Vec3 start = player.position().add(0.0D, 0.1D, 0.0D);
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
            return null;
        }

        BlockPos above = blockHit.getBlockPos().above();
        if (!minecraft.level.getBlockState(above).getCollisionShape(minecraft.level, above).isEmpty()
            || !minecraft.level.getFluidState(above).isEmpty()) {
            return null;
        }
        return blockHit;
    }

    private static boolean tryWaterClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int slot = findHotbarItem(player, Items.WATER_BUCKET);
        if (slot < 0
            || minecraft.level.dimension() == net.minecraft.world.level.Level.NETHER
            || !minecraft.level.getFluidState(hit.getBlockPos()).isEmpty()) {
            return false;
        }

        int previousSlot = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(slot);
        net.minecraft.world.InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        if (!result.consumesAction()) {
            player.getInventory().setSelectedSlot(previousSlot);
            return false;
        }

        originalSelectedSlot = previousSlot;
        placedWaterSlot = slot;
        placedWaterPosition = hit.getBlockPos().above();
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        actionCooldownTicks = 2;
        waterPickupDelayTicks = 4;
        return true;
    }

    private static boolean tryBlockClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        int slot = findSafeBlockSlot(player);
        if (slot < 0) return false;

        originalSelectedSlot = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(slot);
        minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        player.getInventory().setSelectedSlot(originalSelectedSlot);
        originalSelectedSlot = -1;
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
    }

    private static boolean tryBoatClutch(Minecraft minecraft, LocalPlayer player, BlockHitResult hit) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (!itemId.endsWith("_boat") && !itemId.endsWith("_raft")) continue;

            originalSelectedSlot = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(slot);
            minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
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
        minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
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
        minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        player.getInventory().setSelectedSlot(originalSelectedSlot);
        originalSelectedSlot = -1;
        actionCooldownTicks = ACTION_COOLDOWN_TICKS;
        return true;
    }

    private static void tickWaterPickup(Minecraft minecraft, LocalPlayer player) {
        if (waterPickupDelayTicks > 0) {
            waterPickupDelayTicks--;
            return;
        }
        if ((!player.onGround() && !player.isInWater()) || placedWaterPosition == null) return;

        BlockPos waterPosition = placedWaterPosition;
        if (!minecraft.level.getFluidState(waterPosition).isSource()
            || !minecraft.level.getFluidState(waterPosition).is(net.minecraft.tags.FluidTags.WATER)) {
            restoreSelectedSlot(player);
            clearWaterState();
            return;
        }

        int bucketSlot = placedWaterSlot >= 0
            && player.getInventory().getItem(placedWaterSlot).is(Items.BUCKET)
            ? placedWaterSlot
            : findHotbarItem(player, Items.BUCKET);
        if (bucketSlot >= 0) {
            player.getInventory().setSelectedSlot(bucketSlot);
            BlockHitResult waterHit = new BlockHitResult(
                Vec3.atCenterOf(waterPosition),
                Direction.UP,
                waterPosition,
                false
            );
            minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, waterHit);
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        }

        restoreSelectedSlot(player);
        clearWaterState();
    }

    private static int findSafeBlockSlot(LocalPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!(stack.getItem() instanceof BlockItem)) continue;
            BlockState state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
            if (state.isAir() || !state.getFluidState().isEmpty() || state.getCollisionShape(player.level(), BlockPos.ZERO).isEmpty()) continue;
            if (stack.is(Items.TNT) || stack.is(Items.END_CRYSTAL) || stack.is(Items.RESPAWN_ANCHOR)) continue;
            return slot;
        }
        return -1;
    }

    private static int findHotbarItem(LocalPlayer player, net.minecraft.world.item.Item item) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).is(item)) return slot;
        }
        return -1;
    }

    private static void restoreSelectedSlot(LocalPlayer player) {
        if (player != null && originalSelectedSlot >= 0) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
        }
        originalSelectedSlot = -1;
    }

    private static void clearWaterState() {
        placedWaterSlot = -1;
        placedWaterPosition = null;
        waterPickupDelayTicks = 0;
    }

    public static void reset() {
        actionCooldownTicks = 0;
        placedWaterSlot = -1;
        originalSelectedSlot = -1;
        placedWaterPosition = null;
        waterPickupDelayTicks = 0;
    }
}
