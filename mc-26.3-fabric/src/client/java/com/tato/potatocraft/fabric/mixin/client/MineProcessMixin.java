package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import baritone.api.utils.BlockOptionalMetaLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.concurrent.ForkJoinPool;

/**
 * Reduces repeated client-thread pruning in Baritone's mining process.
 * The existing path command remains active between refreshes.
 */
@Mixin(targets = "baritone.process.MineProcess", remap = false)
public abstract class MineProcessMixin {
    @Unique
    private static final int POTATOCRAFT_GOAL_REFRESH_INTERVAL = 10;

    @Unique
    private int potatoCraft$goalRefreshTicks;

    @Unique
    private PathingCommand potatoCraft$cachedGoalCommand;

    @Inject(
        method = "mine(ILbaritone/api/utils/BlockOptionalMetaLookup;)V",
        at = @At("HEAD"),
        remap = false
    )
    private void potatoCraft$resetGoalCache(int quantity, BlockOptionalMetaLookup filter, CallbackInfo callback) {
        potatoCraft$goalRefreshTicks = 0;
        potatoCraft$cachedGoalCommand = null;
    }

    @Redirect(
        method = "mine(ILbaritone/api/utils/BlockOptionalMetaLookup;)V",
        at = @At(
            value = "INVOKE",
            target = "Lbaritone/process/MineProcess;rescan(Ljava/util/List;Lbaritone/pathing/movement/CalculationContext;)V",
            remap = false
        ),
        remap = false
    )
    private void potatoCraft$scanInitialTargetsOffThread(@Coerce Object mineProcess, List<?> alreadyKnown, @Coerce Object context) {
        ForkJoinPool.commonPool().execute(() ->
            ((MineProcessInvoker) mineProcess).potatoCraft$invokeRescan(alreadyKnown, context)
        );
    }

    @Redirect(
        method = "onTick",
        at = @At(
            value = "INVOKE",
            target = "Lbaritone/process/MineProcess;updateGoal()Lbaritone/api/process/PathingCommand;",
            remap = false
        ),
        remap = false
    )
    private PathingCommand potatoCraft$reuseRecentGoal(@Coerce Object mineProcess) {
        if (potatoCraft$cachedGoalCommand == null || ++potatoCraft$goalRefreshTicks >= POTATOCRAFT_GOAL_REFRESH_INTERVAL) {
            potatoCraft$cachedGoalCommand = ((MineProcessInvoker) mineProcess).potatoCraft$invokeUpdateGoal();
            potatoCraft$goalRefreshTicks = 0;
        }

        return potatoCraft$cachedGoalCommand;
    }
}
