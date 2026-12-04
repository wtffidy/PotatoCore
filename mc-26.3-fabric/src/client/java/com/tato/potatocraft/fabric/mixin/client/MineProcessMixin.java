package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.chat.Component;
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
import java.util.concurrent.ForkJoinPool;

/**
 * Reduces repeated client-thread pruning in Baritone's mining process.
 * The existing path command remains active between refreshes.
 */
@Mixin(targets = "baritone.process.MineProcess", remap = false)
public abstract class MineProcessMixin {
    @Shadow
    private List<BlockPos> knownOreLocations;

    @Shadow
    private List<BlockPos> blacklist;

    @Shadow
    private BlockOptionalMetaLookup filter;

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
    private static final int POTATOCRAFT_BREAK_STALL_TICKS = 400;

    @Unique
    private BlockPos potatoCraft$lastBreakPosition;

    @Unique
    private BlockState potatoCraft$lastBreakState;

    @Unique
    private int potatoCraft$breakStallTicks;

    @Unique
    private BlockPos potatoCraft$breakRetryPosition;

    @Unique
    private int potatoCraft$breakRetryCount;



    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$replanStalledPath(boolean calcFailed, boolean isSafeToCancel, CallbackInfo callback) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            potatoCraft$lastPathProgressPosition = null;
            potatoCraft$stalledPathTicks = 0;
            return;
        }

        baritone.api.IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone.getPathingBehavior().getInProgress().isPresent()
            || baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT)) {
            potatoCraft$lastPathProgressPosition = player.position();
            potatoCraft$stalledPathTicks = 0;
            return;
        }
        boolean pathActive = baritone.getPathingBehavior().hasPath();
        if (!pathActive) {
            potatoCraft$lastPathProgressPosition = player.position();
            potatoCraft$stalledPathTicks = 0;
            return;
        }

        Vec3 currentPosition = player.position();
        if (potatoCraft$lastPathProgressPosition == null
            || potatoCraft$horizontalDistanceSquared(currentPosition, potatoCraft$lastPathProgressPosition) >= 0.04D) {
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

    @Unique
    private static double potatoCraft$horizontalDistanceSquared(Vec3 first, Vec3 second) {
        double deltaX = first.x - second.x;
        double deltaZ = first.z - second.z;
        return deltaX * deltaX + deltaZ * deltaZ;
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$watchMiningProgress(CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        baritone.api.IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (minecraft.player == null || minecraft.level == null || !baritone.getMineProcess().isActive()) {
            potatoCraft$resetBreakWatchdog();
            return;
        }
        if (!baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT)) {
            potatoCraft$pauseBreakWatchdog();
            return;
        }

        BlockPos selectedPosition = baritone.getPlayerContext().getSelectedBlock().orElse(null);
        if (selectedPosition == null || !minecraft.level.hasChunkAt(selectedPosition)) {
            potatoCraft$pauseBreakWatchdog();
            return;
        }

        BlockState selectedState = minecraft.level.getBlockState(selectedPosition);
        if (selectedState.isAir()) {
            potatoCraft$resetBreakWatchdog();
            return;
        }

        if (!selectedPosition.equals(potatoCraft$lastBreakPosition)
            || !selectedState.equals(potatoCraft$lastBreakState)) {
            potatoCraft$lastBreakPosition = selectedPosition.immutable();
            potatoCraft$lastBreakState = selectedState;
            potatoCraft$breakStallTicks = 0;
            if (!selectedPosition.equals(potatoCraft$breakRetryPosition)) {
                potatoCraft$breakRetryPosition = selectedPosition.immutable();
                potatoCraft$breakRetryCount = 0;
            }
            return;
        }

        if (++potatoCraft$breakStallTicks < POTATOCRAFT_BREAK_STALL_TICKS) return;

        potatoCraft$breakStallTicks = 0;
        baritone.getPathingBehavior().cancelEverything();
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
        potatoCraft$lastPathProgressPosition = minecraft.player.position();
        potatoCraft$stalledPathTicks = 0;

        // If the selected block is itself a requested target, skip only that exact failed target.
        if (filter != null && filter.has(selectedState) && knownOreLocations != null
            && knownOreLocations.contains(selectedPosition)) {
            if (blacklist != null && !blacklist.contains(selectedPosition)) blacklist.add(selectedPosition);
            knownOreLocations.remove(selectedPosition);
            potatoCraft$breakRetryCount = 0;
            potatoCraft$breakRetryPosition = null;
            return;
        }

        if (selectedPosition.equals(potatoCraft$breakRetryPosition)) potatoCraft$breakRetryCount++;
        if (potatoCraft$breakRetryCount < 3) return;

        baritone.getMineProcess().cancel();
        minecraft.gui.hud.setOverlayMessage(
            Component.literal("PotatoCraft: Mining stopped. Block at "
                + selectedPosition.getX() + ", " + selectedPosition.getY() + ", " + selectedPosition.getZ()
                + " did not break after repeated attempts."),
            true
        );
        potatoCraft$resetBreakWatchdog();
    }

    @Unique
    private void potatoCraft$pauseBreakWatchdog() {
        potatoCraft$lastBreakPosition = null;
        potatoCraft$lastBreakState = null;
        potatoCraft$breakStallTicks = 0;
    }

    @Unique
    private void potatoCraft$resetBreakWatchdog() {
        potatoCraft$lastBreakPosition = null;
        potatoCraft$lastBreakState = null;
        potatoCraft$breakStallTicks = 0;
        potatoCraft$breakRetryPosition = null;
        potatoCraft$breakRetryCount = 0;
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$filterDeniedTargetsBeforeTick(CallbackInfo callback) {
        potatoCraft$filterDeniedTargets();
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$refreshFailedPathGoal(boolean calcFailed, boolean isSafeToCancel, CallbackInfo callback) {
        if (!calcFailed) {
            return;
        }

        // Baritone does not expose its exact failed ore target here. Do not guess by removing
        // the nearest ore, because that can silently blacklist a perfectly reachable block.
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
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

        boolean removedDeniedTarget = knownOreLocations.removeIf(ClaimProtectionTracker::isDeniedTarget);
        if (removedDeniedTarget) {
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
        potatoCraft$resetBreakWatchdog();
        potatoCraft$scanGeneration++;
        potatoCraft$initialScanPending = false;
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
