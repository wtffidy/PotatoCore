package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.BaritoneAPI;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import com.tato.potatocraft.fabric.client.ClaimProtectionTracker;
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
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reduces repeated client-thread pruning in Baritone's mining process.
 * The existing path command remains active between refreshes.
 */
@Mixin(targets = "baritone.process.MineProcess", remap = false)
public abstract class MineProcessMixin {
    @Shadow
    private List<BlockPos> knownOreLocations;

    @Unique
    private static final int POTATOCRAFT_GOAL_REFRESH_INTERVAL = 5;

    @Unique
    private static final Object POTATOCRAFT_INITIAL_SCAN_LOCK = new Object();

    @Unique
    private int potatoCraft$goalRefreshTicks;

    @Unique
    private Vec3 potatoCraft$lastPathProgressPosition;

    @Unique
    private int potatoCraft$stalledPathTicks;

    @Unique
    private PathingCommand potatoCraft$cachedGoalCommand;

    @Unique
    private volatile boolean potatoCraft$initialScanPending;

    @Unique
    private volatile long potatoCraft$scanGeneration;

    @Unique
    private final Set<BlockPos> potatoCraft$failedPathTargets = ConcurrentHashMap.newKeySet();


    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$replanStalledPath(boolean calcFailed, boolean isSafeToCancel, CallbackInfo callback) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            potatoCraft$lastPathProgressPosition = null;
            potatoCraft$stalledPathTicks = 0;
            return;
        }

        baritone.api.IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        boolean pathActive = baritone.getPathingBehavior().hasPath()
            || baritone.getPathingBehavior().getInProgress().isPresent();
        if (!pathActive) {
            potatoCraft$lastPathProgressPosition = player.position();
            potatoCraft$stalledPathTicks = 0;
            return;
        }

        Vec3 currentPosition = player.position();
        if (potatoCraft$lastPathProgressPosition == null
            || currentPosition.distanceToSqr(potatoCraft$lastPathProgressPosition) >= 0.04D) {
            potatoCraft$lastPathProgressPosition = currentPosition;
            potatoCraft$stalledPathTicks = 0;
            return;
        }

        if (++potatoCraft$stalledPathTicks < 100) {
            return;
        }

        // Cancel only the stale path. MineProcess remains active and recalculates its goal next tick.
        baritone.getPathingBehavior().cancelEverything();
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
        potatoCraft$lastPathProgressPosition = currentPosition;
        potatoCraft$stalledPathTicks = 0;
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$filterDeniedTargetsBeforeTick(CallbackInfo callback) {
        potatoCraft$filterDeniedTargets();
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$skipUnreachableTarget(boolean calcFailed, boolean isSafeToCancel, CallbackInfo callback) {
        if (!calcFailed || knownOreLocations == null || knownOreLocations.isEmpty()) {
            return;
        }
        net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        BlockPos failedTarget = knownOreLocations.stream()
            .min(java.util.Comparator.comparingDouble(position -> position.distSqr(player.blockPosition())))
            .orElse(null);
        if (failedTarget != null) {
            potatoCraft$failedPathTargets.add(failedTarget.immutable());
            knownOreLocations = knownOreLocations.stream()
                .filter(position -> !potatoCraft$failedPathTargets.contains(position))
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
            potatoCraft$cachedGoalCommand = null;
            potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
        }
    }

    @Inject(method = "rescan", at = @At("RETURN"), remap = false)
    private void potatoCraft$filterDeniedTargetsAfterScan(CallbackInfo callback) {
        potatoCraft$filterDeniedTargets();
    }

    @Unique
    private void potatoCraft$filterDeniedTargets() {
        if (knownOreLocations == null || knownOreLocations.isEmpty()) {
            return;
        }

        List<BlockPos> filtered = knownOreLocations.stream()
            .filter(position -> !potatoCraft$failedPathTargets.contains(position))
            .filter(position -> !ClaimProtectionTracker.isDeniedTarget(position))
            .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        if (filtered.size() != knownOreLocations.size()) {
            knownOreLocations = filtered;
            potatoCraft$cachedGoalCommand = null;
            potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
        }
    }

    @Inject(
        method = "mine(ILbaritone/api/utils/BlockOptionalMetaLookup;)V",
        at = @At("HEAD"),
        remap = false
    )
    private void potatoCraft$resetGoalCache(int quantity, BlockOptionalMetaLookup filter, CallbackInfo callback) {
        potatoCraft$goalRefreshTicks = 0;
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$lastPathProgressPosition = null;
        potatoCraft$stalledPathTicks = 0;
        potatoCraft$scanGeneration++;
        potatoCraft$initialScanPending = false;
        potatoCraft$failedPathTargets.clear();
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
        long generation = potatoCraft$scanGeneration;
        potatoCraft$initialScanPending = true;
        ForkJoinPool.commonPool().execute(() -> {
            try {
                synchronized (POTATOCRAFT_INITIAL_SCAN_LOCK) {
                    if (generation == potatoCraft$scanGeneration) {
                        ((MineProcessInvoker) mineProcess).potatoCraft$invokeRescan(alreadyKnown, context);
                    }
                }
            } finally {
                if (generation == potatoCraft$scanGeneration) {
                    potatoCraft$initialScanPending = false;
                }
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
