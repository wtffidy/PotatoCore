package com.tato.potatocraft.fabric.mixin.client;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.FarmPickupFilterController;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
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

import java.util.List;

/**
 * Backports Baritone's farm-wait-for-growth behavior to the bundled 1.20.0 build.
 * The farm remains active when its current scan finds immature crops but no actionable goals.
 */
@Mixin(targets = "baritone.process.FarmProcess", remap = false)
public abstract class FarmProcessMixin {
    @Shadow
    private List<BlockPos> locations;

    @Shadow
    private int range;

    @Shadow
    private BlockPos center;

    @Inject(
        method = "onTick",
        at = @At(
            value = "INVOKE",
            target = "Lbaritone/process/FarmProcess;onLostControl()V",
            ordinal = 1,
            remap = false
        ),
        cancellable = true,
        remap = false
    )
    private void potatoCraft$waitForImmatureCrops(boolean calcFailed, boolean isSafeToCancel,
        CallbackInfoReturnable<baritone.api.process.PathingCommand> callback) {
        if (!ClientConfig.farmWaitForGrowthEnabled || !potatoCraft$hasImmatureCrop()) {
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
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || locations == null || center == null) {
            return false;
        }

        int maxDistanceSquared = range * range;
        for (BlockPos position : locations) {
            if (range != 0 && position.distSqr(center) > maxDistanceSquared) {
                continue;
            }

            BlockState state = minecraft.level.getBlockState(position);
            if (state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state)) {
                return true;
            }
            if (state.is(Blocks.NETHER_WART) && state.getValue(NetherWartBlock.AGE) < 3) {
                return true;
            }
            if (state.is(Blocks.COCOA) && state.getValue(CocoaBlock.AGE) < 2) {
                return true;
            }
        }

        return false;
    }
}
