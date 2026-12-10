package com.tato.potatocraft.fabric.mixin.client;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.gathering.FarmPickupFilterController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.List;

/**
 * Keeps Baritone's farming process alive when its current scan finds no actionable goals.
 * With "wait and rescan" enabled, an empty area is a normal idle state, not a farm failure.
 */
@Mixin(targets = "baritone.process.FarmProcess", remap = false)
public abstract class FarmProcessMixin {
    @Shadow
    private List<BlockPos> locations;

    @Shadow
    private int range;

    @Shadow
    private BlockPos center;

    @Shadow
    private boolean active;

    @Unique
    private static final int POTATOCRAFT_GROWTH_SCAN_INTERVAL_TICKS = 20;

    @Unique
    private int potatoCraft$pickupScanCooldownTicks;

    @Unique
    private int potatoCraft$growthScanCooldownTicks;

    @Unique
    private boolean potatoCraft$cachedHasImmatureCrop;

    @Unique
    private List<Goal> potatoCraft$cachedPickupGoals = List.of();

    /**
     * Releases stale farm interaction input unless Baritone still has a real, reachable block target.
     */
    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$validateFarmInteractionTarget(boolean calcFailed, boolean isSafeToCancel,
        CallbackInfoReturnable<PathingCommand> callback) {
        if (!AutonomousGatheringController.isCropFarmingActive()) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) return;

        try {
            baritone.api.IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            boolean breaking = baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT);
            boolean using = baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT);
            if (!breaking && !using) return;

            BlockPos selectedPosition = baritone.getPlayerContext().getSelectedBlock().orElse(null);
            if (selectedPosition != null && BlockInteractionGuard.isWithinReach(minecraft, selectedPosition)) {
                return;
            }

            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, false);
            if (breaking) minecraft.gameMode.stopDestroyBlock();
        } catch (RuntimeException ignored) {
            // Release is best-effort during world transitions; Baritone may already be shutting down.
        }
    }

    /**
     * Keeps the farm alive when a path fails while crop drops or immature crops are still present.
     * Baritone otherwise logs "Farm failed" before the growth-wait branch runs.
     */
    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true, remap = false)
    private void potatoCraft$recoverFarmPickupOrWait(boolean calcFailed, boolean isSafeToCancel,
        CallbackInfoReturnable<PathingCommand> callback) {
        if (!calcFailed) {
            return;
        }

        List<Goal> pickupGoals = potatoCraft$findCropPickupGoals();
        if (!pickupGoals.isEmpty()) {
            active = true;
            callback.setReturnValue(new PathingCommand(
                new GoalComposite(pickupGoals.toArray(Goal[]::new)),
                PathingCommandType.SET_GOAL_AND_PATH
            ));
            return;
        }

        if (ClientConfig.farmWaitForGrowthEnabled && potatoCraft$hasImmatureCrop()) {
            active = true;
            callback.setReturnValue(new PathingCommand(null, PathingCommandType.REQUEST_PAUSE));
        }
    }

    /**
     * Re-adds reliable proximity goals when Baritone deactivates after finding no valid farm goals.
     * This also catches crop drops which the built-in exact-position goal can fail to reach.
     */
    @Inject(method = "onTick", at = @At("RETURN"), cancellable = true, remap = false)
    private void potatoCraft$ensureCropDropsAreCollected(boolean calcFailed, boolean isSafeToCancel,
        CallbackInfoReturnable<PathingCommand> callback) {
        if (active) {
            return;
        }

        List<Goal> pickupGoals = potatoCraft$findCropPickupGoals();
        if (pickupGoals.isEmpty()) {
            return;
        }

        active = true;
        callback.setReturnValue(new PathingCommand(
            new GoalComposite(pickupGoals.toArray(Goal[]::new)),
            PathingCommandType.SET_GOAL_AND_PATH
        ));
    }

    @Unique
    private List<Goal> potatoCraft$findCropPickupGoals() {
        if (!AutonomousGatheringController.isCropFarmingActive()) {
            potatoCraft$cachedPickupGoals = List.of();
            potatoCraft$pickupScanCooldownTicks = 0;
            return List.of();
        }

        if (potatoCraft$pickupScanCooldownTicks > 0) {
            potatoCraft$pickupScanCooldownTicks--;
            return potatoCraft$cachedPickupGoals;
        }
        potatoCraft$pickupScanCooldownTicks = 5;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return List.of();
        }

        int searchRange = range > 0 ? Math.min(range, 48) : 32;
        AABB searchArea = minecraft.player.getBoundingBox().inflate(searchRange);
        List<ItemEntity> droppedItems = minecraft.level.getEntitiesOfClass(
            ItemEntity.class,
            searchArea,
            itemEntity -> itemEntity.isAlive()
                && itemEntity.onGround()
                && itemEntity.blockPosition().distSqr(center) <= (long) searchRange * searchRange
                && FarmPickupFilterController.shouldPickupCropItem(itemEntity.getItem().getItem())
        );

        java.util.PriorityQueue<ItemEntity> nearestItems = new java.util.PriorityQueue<>(
            32,
            Comparator.comparingDouble(
                (ItemEntity itemEntity) -> minecraft.player.distanceToSqr(itemEntity)
            ).reversed()
        );
        for (ItemEntity itemEntity : droppedItems) {
            if (nearestItems.size() < 32) {
                nearestItems.add(itemEntity);
                continue;
            }

            ItemEntity farthest = nearestItems.peek();
            if (farthest != null
                && minecraft.player.distanceToSqr(itemEntity) < minecraft.player.distanceToSqr(farthest)) {
                nearestItems.poll();
                nearestItems.add(itemEntity);
            }
        }

        potatoCraft$cachedPickupGoals = nearestItems.stream()
            .sorted(Comparator.comparingDouble(minecraft.player::distanceToSqr))
            .map(itemEntity -> (Goal) new GoalNear(itemEntity.blockPosition(), 1))
            .toList();
        return potatoCraft$cachedPickupGoals;
    }

    @Inject(
        method = "onTick",
        at = @At(
            value = "INVOKE",
            target = "Lbaritone/api/utils/Helper;logDirect(Ljava/lang/String;)V",
            ordinal = 1,
            remap = false
        ),
        cancellable = true,
        remap = false
    )
    private void potatoCraft$waitWhenNoFarmGoals(boolean calcFailed, boolean isSafeToCancel,
        CallbackInfoReturnable<baritone.api.process.PathingCommand> callback) {
        // Intercept the second "Farm failed" log, which is the empty-goal branch, before
        // Baritone logs or notifies the user. The first log is reserved for path failures.
        // Returning here also skips onLostControl, keeping the farm active for the next scan.
        if (!ClientConfig.farmWaitForGrowthEnabled) {
            return;
        }

        callback.setReturnValue(new baritone.api.process.PathingCommand(
            null,
            baritone.api.process.PathingCommandType.REQUEST_PAUSE
        ));
    }

    @Inject(
        method = "isBoneMeal(Lnet/minecraft/world/item/ItemStack;)Z",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void potatoCraft$respectBoneMealSetting(ItemStack stack,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (!ClientConfig.farmUseBoneMealEnabled) {
            callback.setReturnValue(false);
        }
    }

    @Inject(
        method = "isCocoa(Lnet/minecraft/world/item/ItemStack;)Z",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void potatoCraft$respectCocoaPlantingSetting(ItemStack stack,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (!ClientConfig.farmUseCocoaBeansEnabled) {
            callback.setReturnValue(false);
        }
    }

    @Redirect(
        method = "onTick",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/List;contains(Ljava/lang/Object;)Z",
            ordinal = 1,
            remap = false
        ),
        remap = false
    )
    private boolean potatoCraft$filterFarmDroppedItems(List<?> defaultPickupItems, Object candidate) {
        return FarmPickupFilterController.shouldPickup(candidate, defaultPickupItems);
    }

    @Unique
    private boolean potatoCraft$hasImmatureCrop() {
        if (potatoCraft$growthScanCooldownTicks > 0) {
            potatoCraft$growthScanCooldownTicks--;
            return potatoCraft$cachedHasImmatureCrop;
        }

        potatoCraft$growthScanCooldownTicks = POTATOCRAFT_GROWTH_SCAN_INTERVAL_TICKS;
        potatoCraft$cachedHasImmatureCrop = false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || locations == null || center == null) {
            return false;
        }

        long maxDistanceSquared = (long) range * range;
        for (BlockPos position : locations) {
            if (range != 0 && position.distSqr(center) > maxDistanceSquared) {
                continue;
            }
            if (!minecraft.level.hasChunkAt(position)) continue;

            BlockState state = minecraft.level.getBlockState(position);
            if ((state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state))
                || (state.is(Blocks.NETHER_WART) && state.getValue(NetherWartBlock.AGE) < 3)
                || (state.is(Blocks.COCOA) && state.getValue(CocoaBlock.AGE) < 2)) {
                potatoCraft$cachedHasImmatureCrop = true;
                return true;
            }
        }

        return false;
    }
}
