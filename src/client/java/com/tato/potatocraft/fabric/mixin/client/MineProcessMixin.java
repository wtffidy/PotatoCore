package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.utils.input.Input;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import com.tato.potatocraft.fabric.client.ClaimProtectionTracker;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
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
    private static final int POTATOCRAFT_TARGET_FILTER_INTERVAL_TICKS = 10;

    @Unique
    private int potatoCraft$targetFilterCooldownTicks;

    @Unique
    private long potatoCraft$lastClaimDenialCount;

    @Unique
    private int potatoCraft$goalRefreshTicks;

    @Unique
    private Vec3 potatoCraft$lastPathProgressPosition;

    @Unique
    private int potatoCraft$stalledPathTicks;

    @Unique
    private PathingCommand potatoCraft$cachedGoalCommand;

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

    @Unique
    private boolean potatoCraft$breakInputWasForced;



    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$enforceBuilderGatherMiningPermission(CallbackInfo callback) {
        // MineProcess can tick after the controller that normally applies the profile.
        // Reassert permission at the process boundary so a stale navigation profile
        // cannot disable Builder's requested raw-material mining.
        if (AutonomousGatheringController.shouldEnforceMiningPermissions()
            || BaritoneFeatureController.isMaterialGatheringActive()) {
            BaritoneSettingsGuard.ensureMiningPermissions();
        }
    }

    @Inject(method = "onTick", at = @At("TAIL"), remap = false)
    private void potatoCraft$reassertMiningPermissionsAfterTick(boolean calcFailed, boolean isSafeToCancel, CallbackInfo callback) {
        if (AutonomousGatheringController.shouldEnforceMiningPermissions()
            || BaritoneFeatureController.isMaterialGatheringActive()) {
            BaritoneSettingsGuard.ensureMiningPermissions();
        }
    }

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
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (minecraft.player == null || minecraft.level == null || !baritone.getMineProcess().isActive()) {
            potatoCraft$releaseBreakInput(minecraft, baritone);
            potatoCraft$resetBreakWatchdog();
            return;
        }
        if (!baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT)) {
            potatoCraft$releaseBreakInput(minecraft, baritone);
            potatoCraft$pauseBreakWatchdog();
            return;
        }
        potatoCraft$breakInputWasForced = true;

        BlockPos selectedPosition = baritone.getPlayerContext().getSelectedBlock().orElse(null);
        if (selectedPosition == null || !minecraft.level.hasChunkAt(selectedPosition)
            || !BlockInteractionGuard.isWithinReach(minecraft, selectedPosition)) {
            potatoCraft$releaseBreakInput(minecraft, baritone);
            potatoCraft$pauseBreakWatchdog();
            return;
        }

        // Baritone's selected block supplies the raycast/rotation check; this guard independently
        // confirms the nearest point on that block remains inside the active interaction reach.
        BlockState selectedState = minecraft.level.getBlockState(selectedPosition);
        if (selectedState.isAir()) {
            potatoCraft$releaseBreakInput(minecraft, baritone);
            potatoCraft$resetBreakWatchdog();
            return;
        }

        if (!selectedPosition.equals(potatoCraft$lastBreakPosition)
            || !selectedState.equals(potatoCraft$lastBreakState)) {
            if (potatoCraft$lastBreakPosition != null
                && !selectedPosition.equals(potatoCraft$lastBreakPosition)) {
                potatoCraft$releaseBreakInput(minecraft, baritone);
            }
            potatoCraft$lastBreakPosition = selectedPosition.immutable();
            potatoCraft$lastBreakState = selectedState;
            potatoCraft$breakStallTicks = 0;
            if (!selectedPosition.equals(potatoCraft$breakRetryPosition)) {
                potatoCraft$breakRetryPosition = selectedPosition.immutable();
                potatoCraft$breakRetryCount = 0;
            }
            return;
        }

        int breakStallLimit = potatoCraft$getBreakStallLimit(minecraft, selectedState, selectedPosition);
        if (++potatoCraft$breakStallTicks < breakStallLimit) return;

        potatoCraft$breakStallTicks = 0;
        potatoCraft$releaseBreakInput(minecraft, baritone);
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
        potatoCraft$breakInputWasForced = false;
    }

    @Unique
    private int potatoCraft$getBreakStallLimit(Minecraft minecraft, BlockState state, BlockPos position) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null || state == null) {
            return POTATOCRAFT_BREAK_STALL_TICKS;
        }

        float hardness = state.getDestroySpeed(minecraft.level, position);
        if (!Float.isFinite(hardness) || hardness <= 0.0F) {
            return 100;
        }

        float toolSpeed = minecraft.player.getMainHandItem().getDestroySpeed(state);
        if (!Float.isFinite(toolSpeed) || toolSpeed < 0.1F) {
            toolSpeed = 0.1F;
        }

        int estimatedBreakTicks = (int) Math.ceil(hardness * 30.0D / toolSpeed);
        int timeoutTicks = estimatedBreakTicks * 3 + 60;
        return Math.max(100, Math.min(POTATOCRAFT_BREAK_STALL_TICKS, timeoutTicks));
    }

    @Unique
    private void potatoCraft$releaseBreakInput(Minecraft minecraft, IBaritone baritone) {
        boolean forcedBreak = potatoCraft$breakInputWasForced;
        try {
            if (baritone != null) {
                forcedBreak |= baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT);
                if (forcedBreak) {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
                }
            }
        } catch (RuntimeException ignored) {
            // Baritone can be tearing down while the client changes worlds.
        } finally {
            potatoCraft$breakInputWasForced = false;
        }

        if (forcedBreak && minecraft != null && minecraft.gameMode != null) {
            try {
                minecraft.gameMode.stopDestroyBlock();
            } catch (RuntimeException ignored) {
                // The game mode may already be invalid during disconnect.
            }
        }
    }

    @Inject(method = "onLostControl", at = @At("HEAD"), remap = false)
    private void potatoCraft$releaseBreakOnLostControl(CallbackInfo callback) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            potatoCraft$releaseBreakInput(minecraft, baritone);
            potatoCraft$resetBreakWatchdog();
        } catch (RuntimeException ignored) {
            potatoCraft$breakInputWasForced = false;
        }
    }

    @Inject(method = "onTick", at = @At("HEAD"), remap = false)
    private void potatoCraft$filterDeniedTargetsBeforeTick(CallbackInfo callback) {
        long denialCount = ClaimProtectionTracker.getDenialCount();
        if (potatoCraft$targetFilterCooldownTicks > 0 && denialCount == potatoCraft$lastClaimDenialCount) {
            potatoCraft$targetFilterCooldownTicks--;
            return;
        }

        potatoCraft$targetFilterCooldownTicks = POTATOCRAFT_TARGET_FILTER_INTERVAL_TICKS;
        potatoCraft$lastClaimDenialCount = denialCount;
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
        potatoCraft$targetFilterCooldownTicks = POTATOCRAFT_TARGET_FILTER_INTERVAL_TICKS;
        potatoCraft$lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
        potatoCraft$filterDeniedTargets();
    }

    @Unique
    private void potatoCraft$filterDeniedTargets() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(this::potatoCraft$filterDeniedTargets);
            return;
        }
        if (knownOreLocations == null || knownOreLocations.isEmpty()) {
            return;
        }

        boolean removedUnsafeTarget = knownOreLocations.removeIf(position ->
            ClaimProtectionTracker.isDeniedTarget(position) || potatoCraft$isUnsafeMiningTarget(position)
        );
        if (removedUnsafeTarget) {
            potatoCraft$cachedGoalCommand = null;
            potatoCraft$goalRefreshTicks = POTATOCRAFT_GOAL_REFRESH_INTERVAL;
        }
    }

    @Unique
    private boolean potatoCraft$isUnsafeMiningTarget(BlockPos position) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || position == null || !minecraft.level.hasChunkAt(position)) {
            return false;
        }

        BlockState state = minecraft.level.getBlockState(position);
        return state.isAir()
            || state.hasBlockEntity()
            || state.getBlock() instanceof FallingBlock
            || !state.getFluidState().isEmpty()
            || state.getDestroySpeed(minecraft.level, position) < 0.0F
            || state.is(Blocks.RESPAWN_ANCHOR)
            || state.is(Blocks.TNT)
            || state.is(Blocks.END_PORTAL)
            || state.is(Blocks.END_GATEWAY)
            || state.is(Blocks.END_PORTAL_FRAME)
            || state.is(Blocks.NETHER_PORTAL)
            || state.is(Blocks.BEDROCK)
            || state.is(Blocks.BARRIER)
            || state.is(Blocks.REINFORCED_DEEPSLATE)
            || state.is(Blocks.CACTUS)
            || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE)
            || state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.WITHER_ROSE)
            || state.is(Blocks.SWEET_BERRY_BUSH)
            || state.is(Blocks.POWDER_SNOW)
            || state.is(Blocks.POINTED_DRIPSTONE)
            || (filter != null && !filter.has(state));
    }

    @Inject(
        method = "mine(ILbaritone/api/utils/BlockOptionalMetaLookup;)V",
        at = @At("HEAD"),
        remap = false
    )
    private void potatoCraft$resetGoalCache(int quantity, BlockOptionalMetaLookup filter, CallbackInfo callback) {
        potatoCraft$goalRefreshTicks = 0;
        potatoCraft$targetFilterCooldownTicks = 0;
        potatoCraft$lastClaimDenialCount = ClaimProtectionTracker.getDenialCount();
        potatoCraft$cachedGoalCommand = null;
        potatoCraft$lastPathProgressPosition = null;
        potatoCraft$stalledPathTicks = 0;
        potatoCraft$resetBreakWatchdog();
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
    private void potatoCraft$scanInitialTargetsOnClientThread(@Coerce Object mineProcess, List<?> alreadyKnown, @Coerce Object context) {
        // Baritone's rescan reads live Level state and mutates its target lists.
        // Keep it on Minecraft's client thread instead of racing world/chunk updates.
        ((MineProcessInvoker) mineProcess).potatoCraft$invokeRescan(alreadyKnown, context);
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
