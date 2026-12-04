package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BlockOptionalMetaLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.ForkJoinPool;

/**
 * Reduces repeated client-thread pruning in Baritone's mining process.
 * The existing path command remains active between refreshes.
 */
@Mixin(targets = "baritone.process.MineProcess", remap = false)
public abstract class MineProcessMixin implements BaritoneMiningProgress {
    @Shadow(remap = false)
    private volatile int blocksMined;

    @Unique
    private volatile int potatoCraft$lastCompletedMinedBlocks;
    @Unique
    private static final int POTATOCRAFT_GOAL_REFRESH_INTERVAL = 5;

    @Unique
    private int potatoCraft$goalRefreshTicks;

    @Unique
    private PathingCommand potatoCraft$cachedGoalCommand;

    @Unique
    private volatile boolean potatoCraft$initialScanPending;

    @Inject(
        method = "mine(ILbaritone/api/utils/BlockOptionalMetaLookup;)V",
        at = @At("HEAD"),
        remap = false
    )
    private void potatoCraft$resetGoalCache(int quantity, BlockOptionalMetaLookup filter, CallbackInfo callback) {
        potatoCraft$goalRefreshTicks = 0;
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$initialScanPending = false;
        if (filter != null) {
            potatoCraft$lastCompletedMinedBlocks = 0;
        }
    }

    @Inject(method = "onLostControl", at = @At("HEAD"), remap = false)
    private void potatoCraft$captureCompletedMiningProgress(CallbackInfo callback) {
        potatoCraft$lastCompletedMinedBlocks = Math.max(0, blocksMined);
    }

    @Override
    @Unique
    public int potatoCraft$getCurrentMinedBlocks() {
        return Math.max(0, blocksMined);
    }

    @Override
    @Unique
    public int potatoCraft$getLastCompletedMinedBlocks() {
        return Math.max(0, potatoCraft$lastCompletedMinedBlocks);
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
        potatoCraft$initialScanPending = true;
        ForkJoinPool.commonPool().execute(() -> {
            try {
                ((MineProcessInvoker) mineProcess).potatoCraft$invokeRescan(alreadyKnown, context);
            } finally {
                potatoCraft$initialScanPending = false;
            }
        });
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true, remap = false)
    private void potatoCraft$waitForInitialScan(boolean calcFailed, boolean isSafeToCancel, CallbackInfoReturnable<PathingCommand> callback) {
        if (potatoCraft$initialScanPending) {
            callback.setReturnValue(new PathingCommand(null, PathingCommandType.REQUEST_PAUSE));
        }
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
