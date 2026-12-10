package com.tato.potatocraft.fabric.client.survival;

import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Temporary Baritone process used to pause the interrupted task and handle combat routing. */
final class ThreatPauseProcess implements IBaritoneProcess {
    private static final int COMBAT_PATH_RETRY_INTERVAL_TICKS = 12;
    private static final int COMBAT_STUCK_TIMEOUT_TICKS = 40;
    private final IBaritone baritone;

    ThreatPauseProcess(IBaritone baritone) {
        this.baritone = baritone;
    }

    private volatile boolean active;
    private volatile boolean vehiclePaused;
    private volatile BlockPos retreatGoal;
    private volatile BlockPos combatGoal;
    private boolean goalIssued;
    private boolean retryRequested;
    private int retryCooldownTicks;
    private volatile boolean retreatRouteFailed;
    private Vec3 lastRetreatPosition;
    private int retreatStuckTicks;
    private boolean combatGoalIssued;
    private boolean combatRetryRequested;
    private int combatRetryCooldownTicks;
    private Vec3 lastCombatPosition;
    private int combatStuckTicks;

    private void setActive(boolean active) {
        if (this.active && !active) {
            DeathRecoveryController.notifyThreatPathingReleased();
        } else if (!this.active && active) {
            // A previous temporary process may have left a path behind.
            goalIssued = false;
            retryRequested = false;
            retryCooldownTicks = 0;
            retreatRouteFailed = false;
            lastRetreatPosition = null;
            retreatStuckTicks = 0;
            combatGoalIssued = false;
            combatRetryRequested = false;
            combatRetryCooldownTicks = 0;
            lastCombatPosition = null;
            combatStuckTicks = 0;
        }
        this.active = active;
    }

    private void setVehiclePaused(boolean vehiclePaused) {
        this.vehiclePaused = vehiclePaused;
    }

    private void setRetreatGoal(BlockPos retreatGoal) {
        if (this.retreatGoal == null ? retreatGoal == null : this.retreatGoal.equals(retreatGoal)) {
            return;
        }

        // Destination searches already cache validated goals. Accept a changed goal
        // immediately so a source that invalidated that cache cannot keep an old path.
        this.retreatGoal = retreatGoal;
        this.goalIssued = false;
        this.retryRequested = false;
        this.retryCooldownTicks = 0;
        this.retreatRouteFailed = false;
        this.lastRetreatPosition = null;
        this.retreatStuckTicks = 0;
    }

    private void setCombatGoal(BlockPos combatGoal) {
        if (this.combatGoal == null ? combatGoal == null
            : combatGoal != null && this.combatGoal.distSqr(combatGoal) < 4.0D) {
            return;
        }

        this.combatGoal = combatGoal;
        this.combatGoalIssued = false;
        this.combatRetryRequested = false;
        this.combatRetryCooldownTicks = 0;
        this.lastCombatPosition = null;
        this.combatStuckTicks = 0;
    }

    private BlockPos getRetreatGoal() {
        return retreatGoal;
    }

    private boolean isRetreatPathActive() {
        return baritone != null
            && (baritone.getPathingBehavior().hasPath()
                || baritone.getPathingBehavior().getInProgress().isPresent());
    }

    private boolean consumeRetreatRouteFailure() {
        if (!retreatRouteFailed) return false;
        retreatRouteFailed = false;
        return true;
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        if (vehiclePaused) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        BlockPos retreatDestination = retreatGoal;
        if (retreatDestination != null) {
            if (retreatRouteFailed) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            if (player == null || new GoalBlock(retreatDestination).isInGoal(player.blockPosition())) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            boolean retreatPathActive = isRetreatPathActive();
            if (lastRetreatPosition == null
                || player.position().distanceToSqr(lastRetreatPosition) >= 0.04D) {
                lastRetreatPosition = player.position();
                retreatStuckTicks = 0;
            } else if (retreatPathActive && ++retreatStuckTicks >= 60) {
                retryRequested = true;
                retryCooldownTicks = 0;
                goalIssued = false;
                retreatStuckTicks = 0;
            }

            if (retryCooldownTicks > 0) {
                retryCooldownTicks--;
            }
            if (calcFailed) {
                // A failed emergency route must not leave the player waiting beside a
                // creeper or other dangerous mob while Baritone retries forever.
                retreatRouteFailed = true;
                goalIssued = false;
                retryRequested = false;
                retryCooldownTicks = 0;
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            if (goalIssued && !retreatPathActive) {
                retryRequested = true;
            }

            if (!goalIssued || (retryRequested && retryCooldownTicks == 0)) {
                goalIssued = true;
                retryRequested = false;
                retryCooldownTicks = ThreatHandlingController.RETREAT_PATH_RETRY_INTERVAL_TICKS;
                return new PathingCommand(new GoalBlock(retreatDestination), PathingCommandType.SET_GOAL_AND_PATH);
            }

            return new PathingCommand(null, PathingCommandType.SET_GOAL_AND_PATH);
        }

        BlockPos combatDestination = combatGoal;
        if (combatDestination == null) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        GoalNear nearGoal = new GoalNear(combatDestination, 1);
        BlockPos playerPosition = player.blockPosition();
        if (nearGoal.isInGoal(playerPosition.getX(), playerPosition.getY(), playerPosition.getZ())) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (combatRetryCooldownTicks > 0) combatRetryCooldownTicks--;
        if (calcFailed) combatRetryRequested = true;

        boolean pathActive = baritone != null
            && (baritone.getPathingBehavior().hasPath()
                || baritone.getPathingBehavior().getInProgress().isPresent());
        if (lastCombatPosition == null || player.position().distanceToSqr(lastCombatPosition) >= 0.04D) {
            lastCombatPosition = player.position();
            combatStuckTicks = 0;
        } else if (pathActive && ++combatStuckTicks >= COMBAT_STUCK_TIMEOUT_TICKS) {
            // A live path with no player movement is not progress. Force a fresh calculation.
            combatRetryRequested = true;
            combatRetryCooldownTicks = 0;
            combatGoalIssued = false;
            combatStuckTicks = 0;
        }

        if (!combatGoalIssued
            || (combatRetryRequested && combatRetryCooldownTicks == 0)
            || (!pathActive && combatRetryCooldownTicks == 0)) {
            combatGoalIssued = true;
            combatRetryRequested = false;
            combatRetryCooldownTicks = COMBAT_PATH_RETRY_INTERVAL_TICKS;
            return new PathingCommand(nearGoal, PathingCommandType.SET_GOAL_AND_PATH);
        }

        return new PathingCommand(null, PathingCommandType.SET_GOAL_AND_PATH);
    }

    @Override
    public boolean isTemporary() {
        return true;
    }

    @Override
    public void onLostControl() {
        // Preserve the interrupted task, but force a fresh combat path on reactivation.
        combatGoalIssued = false;
        combatRetryRequested = true;
        combatRetryCooldownTicks = 0;
        lastCombatPosition = null;
        combatStuckTicks = 0;
        lastRetreatPosition = null;
        retreatStuckTicks = 0;
    }

    @Override
    public double priority() {
        return 100.0D;
    }

    @Override
    public String displayName0() {
        return retreatGoal != null
            ? "PotatoCraft Retreat"
            : combatGoal != null ? "PotatoCraft Combat" : "PotatoCraft Defense";
    }
}
