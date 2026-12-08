package com.tato.potatocraft.fabric.client.automation;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import baritone.api.utils.IInputOverrideHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Provides conservative direct steering for mounted horse waypoint travel.
 * Baritone pathing is paused while mounted, so this controller handles open-ground
 * steering and only attempts short, safe one-block jumps.
 */
public final class HorseWaypointController {
    private static final double ARRIVAL_DISTANCE_SQUARED = 6.25D;
    private static final double LOOKAHEAD_DISTANCE = 1.35D;
    private static final int YAW_TURN_LIMIT = 8;
    private static final int JUMP_CHARGE_TICKS = 8;
    private static final int JUMP_COOLDOWN_TICKS = 22;
    private static final int STUCK_TIMEOUT_TICKS = 100;
    private static int jumpChargeTicks;
    private static int jumpCooldownTicks;
    private static int stuckTicks;
    private static boolean ownsInputs;
    private static IInputOverrideHandler ownedInputHandler;
    private static boolean previousForwardKeyDown;
    private static boolean previousJumpKeyDown;
    private static boolean previousSprintKeyDown;
    private static boolean lastForwardKeyDown;
    private static boolean lastJumpKeyDown;
    private static boolean lastSprintKeyDown;
    private static boolean previousForwardForced;
    private static boolean previousJumpForced;
    private static boolean previousBackForced;
    private static boolean previousLeftForced;
    private static boolean previousRightForced;
    private static boolean previousSprintForced;
    private static boolean lastForwardForced;
    private static boolean lastJumpForced;
    private static boolean lastBackForced;
    private static boolean lastLeftForced;
    private static boolean lastRightForced;
    private static boolean lastSprintForced;
    private static Vec3 lastHorsePosition;
    private static String lastStatus = "";

    private HorseWaypointController() {
    }

    /** Steers a mounted horse toward the active waypoint while avoiding unsafe gaps and obstacles. */
    public static void tick(Minecraft minecraft) {
        if (!BaritoneFeatureController.isMountedHorseWaypointTravelActive()) {
            releaseInputs(minecraft);
            resetProgress();
            return;
        }

        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player == null || minecraft.level == null || minecraft.gameMode == null
            || !(player.getVehicle() instanceof AbstractHorse horse)
            || !horse.isAlive() || !horse.isTamed() || !horse.isSaddled()) {
            releaseInputs(minecraft);
            BaritoneFeatureController.releaseMountedHorseTravel();
            resetProgress();
            return;
        }

        if (minecraft.gui.screen() != null || SurvivalController.isCriticalHealthMode()) {
            releaseInputs(minecraft);
            return;
        }

        if (jumpCooldownTicks > 0) jumpCooldownTicks--;
        if (BaritoneFeatureController.handleMountedWaypointArrival(minecraft)) {
            releaseInputs(minecraft);
            resetProgress();
            return;
        }

        BlockPos target = BaritoneFeatureController.getMountedWaypointTarget();
        if (target == null) {
            releaseInputs(minecraft);
            BaritoneFeatureController.releaseMountedHorseTravel();
            resetProgress();
            return;
        }

        Vec3 destination = new Vec3(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D);
        Vec3 difference = destination.subtract(horse.position());
        double horizontalDistanceSquared = difference.x * difference.x + difference.z * difference.z;
        if (horizontalDistanceSquared <= ARRIVAL_DISTANCE_SQUARED) {
            setMovementKeys(minecraft, false, false);
            setStatus("Horse waiting for waypoint arrival");
            return;
        }

        float targetYaw = (float) (Math.atan2(-difference.x, difference.z) * 180.0D / Math.PI);
        float yawDifference = wrapDegrees(targetYaw - player.getYRot());
        float yawStep = Math.max(-YAW_TURN_LIMIT, Math.min(YAW_TURN_LIMIT, yawDifference));
        player.setYRot(player.getYRot() + yawStep);
        player.setYHeadRot(player.getYRot());

        if (Math.abs(yawDifference) > 45.0F) {
            setMovementKeys(minecraft, false, false);
            return;
        }

        double yawRadians = Math.toRadians(player.getYRot());
        double forwardX = -Math.sin(yawRadians);
        double forwardZ = Math.cos(yawRadians);
        BlockPos ahead = BlockPos.containing(
            horse.getX() + forwardX * LOOKAHEAD_DISTANCE,
            horse.getY() + 0.1D,
            horse.getZ() + forwardZ * LOOKAHEAD_DISTANCE
        );

        if (!minecraft.level.hasChunkAt(ahead) || !minecraft.level.hasChunkAt(ahead.below())) {
            pauseAtObstacle(minecraft, "Horse route paused at an unloaded chunk boundary.");
            return;
        }

        BlockState aheadState = minecraft.level.getBlockState(ahead);
        BlockState aboveState = minecraft.level.getBlockState(ahead.above());
        BlockState upperState = minecraft.level.getBlockState(ahead.above(2));
        BlockState floorState = minecraft.level.getBlockState(ahead.below());

        if (isUnsafe(aheadState) || isUnsafe(floorState)) {
            pauseAtObstacle(minecraft, "Horse route paused before a hazardous block.");
            return;
        }

        boolean blocked = !isPassable(minecraft, ahead, aheadState);
        if (blocked) {
            if (!canJumpObstacle(minecraft, ahead, aheadState, aboveState, upperState)) {
                pauseAtObstacle(minecraft, "Horse route paused at an obstacle. Move around it or dismount to resume on foot.");
                return;
            }

            if (jumpCooldownTicks > 0) {
                setMovementKeys(minecraft, true, false);
                updateStallWatchdog(horse);
                return;
            }

            if (jumpChargeTicks < JUMP_CHARGE_TICKS) {
                jumpChargeTicks++;
                setMovementKeys(minecraft, false, true);
                setStatus("Horse charging a short jump");
                return;
            }

            jumpChargeTicks = 0;
            jumpCooldownTicks = JUMP_COOLDOWN_TICKS;
            setMovementKeys(minecraft, true, false);
            setStatus("Horse jumping over a low obstacle");
        } else {
            jumpChargeTicks = 0;
            if (!isSafeSupport(minecraft, ahead.below(), floorState)) {
                pauseAtObstacle(minecraft, "Horse route paused before an unsupported drop.");
                return;
            }
            setMovementKeys(minecraft, true, false);
            setStatus("Riding toward waypoint " + format(target));
        }

        updateStallWatchdog(horse);
    }

    private static boolean canJumpObstacle(Minecraft minecraft, BlockPos position, BlockState obstacle,
        BlockState above, BlockState upper) {
        if (obstacle.hasBlockEntity() || !obstacle.getFluidState().isEmpty()
            || obstacle.getBlock() instanceof FallingBlock || !obstacle.isSolidRender()
            || obstacle.getCollisionShape(minecraft.level, position).isEmpty()
            || obstacle.getCollisionShape(minecraft.level, position).bounds().maxY > 1.0D) {
            return false;
        }

        return isPassable(minecraft, position.above(), above)
            && isPassable(minecraft, position.above(2), upper);
    }

    private static boolean isSafeSupport(Minecraft minecraft, BlockPos position, BlockState state) {
        return !state.getCollisionShape(minecraft.level, position).isEmpty()
            && state.getFluidState().isEmpty()
            && !state.hasBlockEntity()
            && !(state.getBlock() instanceof FallingBlock)
            && !isUnsafe(state);
    }

    private static boolean isPassable(Minecraft minecraft, BlockPos position, BlockState state) {
        return minecraft.level.hasChunkAt(position)
            && state.getCollisionShape(minecraft.level, position).isEmpty()
            && state.getFluidState().isEmpty();
    }

    private static boolean isUnsafe(BlockState state) {
        return state.hasBlockEntity()
            || state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
            || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.CACTUS)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE)
            || state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.POWDER_SNOW)
            || state.is(Blocks.POINTED_DRIPSTONE)
            || state.is(Blocks.TNT)
            || state.is(Blocks.RESPAWN_ANCHOR);
    }

    private static void updateStallWatchdog(AbstractHorse horse) {
        Vec3 currentPosition = horse.position();
        if (lastHorsePosition == null || currentPosition.distanceToSqr(lastHorsePosition) >= 0.01D) {
            lastHorsePosition = currentPosition;
            stuckTicks = 0;
            return;
        }

        if (++stuckTicks >= STUCK_TIMEOUT_TICKS) {
            Minecraft minecraft = Minecraft.getInstance();
            releaseInputs(minecraft);
            BaritoneFeatureController.reportMountedWaypointStatus(
                "Horse route stalled. Dismount to let Baritone continue on foot, or move the horse around the obstruction."
            );
            BaritoneFeatureController.releaseMountedHorseTravel();
            resetProgress();
        }
    }

    private static void pauseAtObstacle(Minecraft minecraft, String message) {
        setMovementKeys(minecraft, false, false);
        jumpChargeTicks = 0;
        setStatus(message + " Manual steering is released; dismount to continue with Baritone on foot.");
        BaritoneFeatureController.releaseMountedHorseTravel();
    }

    private static void setMovementKeys(Minecraft minecraft, boolean forward, boolean jump) {
        if (!ownsInputs) {
            previousForwardKeyDown = minecraft.options.keyUp.isDown();
            previousJumpKeyDown = minecraft.options.keyJump.isDown();
            previousSprintKeyDown = minecraft.options.keySprint.isDown();
            ownsInputs = true;
        }

        minecraft.options.keyUp.setDown(forward);
        minecraft.options.keyJump.setDown(jump);
        minecraft.options.keySprint.setDown(false);
        lastForwardKeyDown = forward;
        lastJumpKeyDown = jump;
        lastSprintKeyDown = false;

        if (ownedInputHandler == null) {
            try {
                ownedInputHandler = BaritoneAPI.getProvider().getPrimaryBaritone().getInputOverrideHandler();
                previousForwardForced = ownedInputHandler.isInputForcedDown(Input.MOVE_FORWARD);
                previousJumpForced = ownedInputHandler.isInputForcedDown(Input.JUMP);
                previousBackForced = ownedInputHandler.isInputForcedDown(Input.MOVE_BACK);
                previousLeftForced = ownedInputHandler.isInputForcedDown(Input.MOVE_LEFT);
                previousRightForced = ownedInputHandler.isInputForcedDown(Input.MOVE_RIGHT);
                previousSprintForced = ownedInputHandler.isInputForcedDown(Input.SPRINT);
            } catch (RuntimeException ignored) {
                ownedInputHandler = null;
            }
        }

        if (ownedInputHandler == null) return;

        try {
            ownedInputHandler.setInputForceState(Input.MOVE_FORWARD, forward);
            ownedInputHandler.setInputForceState(Input.JUMP, jump);
            ownedInputHandler.setInputForceState(Input.MOVE_BACK, false);
            ownedInputHandler.setInputForceState(Input.MOVE_LEFT, false);
            ownedInputHandler.setInputForceState(Input.MOVE_RIGHT, false);
            ownedInputHandler.setInputForceState(Input.SPRINT, false);
            lastForwardForced = forward;
            lastJumpForced = jump;
            lastBackForced = false;
            lastLeftForced = false;
            lastRightForced = false;
            lastSprintForced = false;
        } catch (RuntimeException ignored) {
            // Vanilla keybinds remain available if Baritone is not initialized.
        }
    }

    private static void setStatus(String value) {
        if (!value.equals(lastStatus)) {
            lastStatus = value;
            BaritoneFeatureController.reportMountedWaypointStatus(value);
        }
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) wrapped -= 360.0F;
        if (wrapped < -180.0F) wrapped += 360.0F;
        return wrapped;
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static void releaseInputs(Minecraft minecraft) {
        if (!ownsInputs) return;
        ownsInputs = false;

        if (minecraft != null) {
            if (minecraft.options.keyUp.isDown() == lastForwardKeyDown) {
                minecraft.options.keyUp.setDown(previousForwardKeyDown);
            }
            if (minecraft.options.keyJump.isDown() == lastJumpKeyDown) {
                minecraft.options.keyJump.setDown(previousJumpKeyDown);
            }
            if (minecraft.options.keySprint.isDown() == lastSprintKeyDown) {
                minecraft.options.keySprint.setDown(previousSprintKeyDown);
            }
        }

        if (ownedInputHandler != null) {
            try {
                if (ownedInputHandler.isInputForcedDown(Input.MOVE_FORWARD) == lastForwardForced) {
                    ownedInputHandler.setInputForceState(Input.MOVE_FORWARD, previousForwardForced);
                }
                if (ownedInputHandler.isInputForcedDown(Input.JUMP) == lastJumpForced) {
                    ownedInputHandler.setInputForceState(Input.JUMP, previousJumpForced);
                }
                if (ownedInputHandler.isInputForcedDown(Input.MOVE_BACK) == lastBackForced) {
                    ownedInputHandler.setInputForceState(Input.MOVE_BACK, previousBackForced);
                }
                if (ownedInputHandler.isInputForcedDown(Input.MOVE_LEFT) == lastLeftForced) {
                    ownedInputHandler.setInputForceState(Input.MOVE_LEFT, previousLeftForced);
                }
                if (ownedInputHandler.isInputForcedDown(Input.MOVE_RIGHT) == lastRightForced) {
                    ownedInputHandler.setInputForceState(Input.MOVE_RIGHT, previousRightForced);
                }
                if (ownedInputHandler.isInputForcedDown(Input.SPRINT) == lastSprintForced) {
                    ownedInputHandler.setInputForceState(Input.SPRINT, previousSprintForced);
                }
            } catch (RuntimeException ignored) {
                // The primary Baritone may already be shutting down.
            }
        }

        ownedInputHandler = null;
    }

    private static void resetProgress() {
        jumpChargeTicks = 0;
        jumpCooldownTicks = 0;
        stuckTicks = 0;
        lastHorsePosition = null;
        lastStatus = "";
    }

    /** Releases horse movement keys when the player disconnects or stops automation. */
    public static void reset(Minecraft minecraft) {
        releaseInputs(minecraft);
        resetProgress();
    }
}
