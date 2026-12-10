package com.tato.potatocraft.fabric.mixin.client;

import com.tato.potatocraft.fabric.client.gathering.AutomationBlockTracker;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes client-side block interactions and records only changes during active gathering. */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void potatoCraft$captureBreak(BlockPos position, CallbackInfoReturnable<Boolean> callback) {
        // The world state is captured before vanilla sends the destroy action.
        LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) return;
        BlockState state = player.level().getBlockState(position);
        AutomationBlockTracker.beforeBreak(position, state);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void potatoCraft$recordBreak(BlockPos position, CallbackInfoReturnable<Boolean> callback) {
        AutomationBlockTracker.afterBreak(position, callback.getReturnValue());
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void potatoCraft$capturePlacement(Player player, InteractionHand hand, BlockHitResult hit,
                                               CallbackInfoReturnable<InteractionResult> callback) {
        BlockPos position = hit.getBlockPos().relative(hit.getDirection());
        AutomationBlockTracker.beforePlace(position, player.level().getBlockState(position));
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void potatoCraft$recordPlacement(Player player, InteractionHand hand, BlockHitResult hit,
                                              CallbackInfoReturnable<InteractionResult> callback) {
        BlockPos position = hit.getBlockPos().relative(hit.getDirection());
        AutomationBlockTracker.afterPlace(position, callback.getReturnValue().consumesAction());
    }
}
