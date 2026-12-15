package com.tato.potatocraft.fabric.client.automation;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import baritone.api.utils.IInputOverrideHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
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
    private static final int UNLOADED_CHUNK_ADVANCE_PULSE_TICKS = 4;
    private static final int UNLOADED_CHUNK_WAIT_PULSE_TICKS = 2;
    private static int unloadedChunkPulseTicks;
    private static int jumpChargeTicks;
    private static int jumpCooldownTicks;
    private static int stuckTicks;
    private static boolean ownsInputs;
    private static IInputOverrideHandler ownedInputHandler;
    private static boolean previousForwardKeyDown;
    private static boolean previousJumpKeyDown;
    private static boolean previousLeftKeyDown;
    private static boolean previousRightKeyDown;
    private static boolean previousSprintKeyDown;
    private static boolean lastForwardKeyDown;
    private static boolean lastJumpKeyDown;
    private static boolean lastLeftKeyDown;
    private static boolean lastRightKeyDown;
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
    private static BlockPos lastExplorationTarget;
    private static boolean explorationVehiclePaused;
    private static String lastStatus = "";

    private HorseWaypointController() {
    }

    /** Steers a mounted horse toward the active waypoint while avoiding unsafe gaps and obstacles. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gui.screen() != null
            || DeathRecoveryController.isRunning()
            || AutoClutchController.isClutchPending()
            || SurvivalController.isCriticalHealthMode()
            || ThreatHandlingController.isRetreating()) {
            releaseInputs(minecraft);
            return;
        }

        if (BaritoneFeatureController.isMountedExplorationVehicleActive()) {
            tickMountedExplorationVehicle(minecraft);
            return;
        }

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

    /** Steers an already-mounted horse or boat toward Baritone's current unexplored chunk goal. */
    private static void tickMountedExplorationVehicle(Minecraft minecraft) {
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        Entity vehicle = player == null ? null : player.getVehicle();
        if (player == null || minecraft.level == null || minecraft.gameMode == null || vehicle == null) {
            releaseInputs(minecraft);
            return;
        }

        BlockPos target = BaritoneFeatureController.getMountedExplorationTarget(minecraft);
        if (target == null) {
            setMovementKeys(minecraft, false, false);
            setStatus("Mounted exploration is waiting for Baritone to select an unexplored chunk.");
            return;
        }

        if (!target.equals(lastExplorationTarget)) {
            lastExplorationTarget = target.immutable();
            explorationVehiclePaused = false;
            unloadedChunkPulseTicks = 0;
            stuckTicks = 0;
            lastHorsePosition = vehicle.position();
        }
        if (explorationVehiclePaused) {
            setMovementKeys(minecraft, false, false);
            return;
        }

        if (vehicle instanceof AbstractHorse horse && horse.isAlive() && horse.isTamed() && horse.isSaddled()) {
            steerExplorationHorse(minecraft, player, horse, target);
            return;
        }

        String vehiclePath = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();
        if (vehiclePath != null && vehiclePath.toLowerCase(java.util.Locale.ROOT).contains("boat")) {
            steerExplorationBoat(minecraft, player, vehicle, target);
            return;
        }

        releaseInputs(minecraft);
        setStatus("Mounted exploration supports saddled horses and boats. Dismount to continue on foot.");
    }

    private static void steerExplorationHorse(Minecraft minecraft, LocalPlayer player, AbstractHorse horse, BlockPos target) {
        if (jumpCooldownTicks > 0) jumpCooldownTicks--;

        Vec3 difference = new Vec3(target.getX() + 0.5D, horse.getY(), target.getZ() + 0.5D).subtract(horse.position());
        double horizontalDistanceSquared = difference.x * difference.x + difference.z * difference.z;
        if (horse.blockPosition().getX() == target.getX() && horse.blockPosition().getZ() == target.getZ()) {
            setMovementKeys(minecraft, false, false);
            setStatus("Exploring on horseback. Waiting for the next unexplored chunk.");
            lastHorsePosition = horse.position();
            stuckTicks = 0;
            return;
        }

        float targetYaw = (float) (Math.atan2(-difference.x, difference.z) * 180.0D / Math.PI);
        float yawDifference = wrapDegrees(targetYaw - player.getYRot());
        float yawStep = Math.max(-YAW_TURN_LIMIT, Math.min(YAW_TURN_LIMIT, yawDifference));
        player.setYRot(player.getYRot() + yawStep);
        player.setYHeadRot(player.getYRot());
        horse.setYRot(player.getYRot());
        horse.setYHeadRot(player.getYRot());
        horse.setYBodyRot(player.getYRot());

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
            BlockPos currentSupport = horse.blockPosition().below();
            if (!minecraft.level.hasChunkAt(horse.blockPosition())
                || !minecraft.level.hasChunkAt(currentSupport)
                || !isSafeSupport(minecraft, currentSupport, minecraft.level.getBlockState(currentSupport))) {
                pauseMountedExploration(minecraft, "Horse exploration paused because its current support cannot be verified.");
                return;
            }

            // Exploration goals lead into terrain that is not loaded yet. Pulse forward
            // only from a verified safe support, then wait briefly for the next chunk.
            if (unloadedChunkPulseTicks < UNLOADED_CHUNK_ADVANCE_PULSE_TICKS) {
                unloadedChunkPulseTicks++;
                setMovementKeys(minecraft, true, false);
                setStatus("Horse exploration advancing carefully to load the next chunk.");
            } else {
                unloadedChunkPulseTicks++;
                setMovementKeys(minecraft, false, false);
                setStatus("Horse exploration waiting for the next chunk to load.");
                if (unloadedChunkPulseTicks >= UNLOADED_CHUNK_ADVANCE_PULSE_TICKS + UNLOADED_CHUNK_WAIT_PULSE_TICKS) {
                    unloadedChunkPulseTicks = 0;
                }
            }
            updateExplorationStallWatchdog(horse, "Horse");
            return;
        }
        unloadedChunkPulseTicks = 0;

        BlockState aheadState = minecraft.level.getBlockState(ahead);
        BlockState aboveState = minecraft.level.getBlockState(ahead.above());
        BlockState upperState = minecraft.level.getBlockState(ahead.above(2));
        BlockState floorState = minecraft.level.getBlockState(ahead.below());
        if (isUnsafe(aheadState) || isUnsafe(floorState)) {
            pauseMountedExploration(minecraft, "Horse exploration paused before a hazardous block.");
            return;
        }

        if (!isPassable(minecraft, ahead, aheadState)) {
            if (!canJumpObstacle(minecraft, ahead, aheadState, aboveState, upperState)) {
                pauseMountedExploration(minecraft, "Horse exploration paused at an obstacle. Dismount to continue with on-foot pathfinding.");
                return;
            }

            if (jumpCooldownTicks > 0) {
                setMovementKeys(minecraft, true, false);
                updateExplorationStallWatchdog(horse, "Horse");
                return;
            }

            if (jumpChargeTicks < JUMP_CHARGE_TICKS) {
                jumpChargeTicks++;
                setMovementKeys(minecraft, false, true);
                setStatus("Horse exploring and charging a short jump");
                return;
            }

            jumpChargeTicks = 0;
            jumpCooldownTicks = JUMP_COOLDOWN_TICKS;
            setMovementKeys(minecraft, true, false);
        } else {
            jumpChargeTicks = 0;
            if (!isSafeSupport(minecraft, ahead.below(), floorState)) {
                pauseMountedExploration(minecraft, "Horse exploration paused before an unsupported drop.");
                return;
            }
            setMovementKeys(minecraft, true, false);
            setStatus("Exploring on horseback toward " + format(target));
        }

        updateExplorationStallWatchdog(horse, "Horse");
    }

    private static void steerExplorationBoat(Minecraft minecraft, LocalPlayer player, Entity boat, BlockPos target) {
        Vec3 difference = new Vec3(target.getX() + 0.5D, boat.getY(), target.getZ() + 0.5D).subtract(boat.position());
        double horizontalDistanceSquared = difference.x * difference.x + difference.z * difference.z;
        if (boat.blockPosition().getX() == target.getX() && boat.blockPosition().getZ() == target.getZ()) {
            setMovementKeys(minecraft, false, false);
            setStatus("Exploring by boat. Waiting for the next unexplored water route.");
            lastHorsePosition = boat.position();
            stuckTicks = 0;
            return;
        }

        float targetYaw = (float) (Math.atan2(-difference.x, difference.z) * 180.0D / Math.PI);
        float yawDifference = wrapDegrees(targetYaw - boat.getYRot());
        boolean steerLeft = yawDifference > 5.0F;
        boolean steerRight = yawDifference < -5.0F;

        if (Math.abs(yawDifference) > 35.0F) {
            setVehicleMovementKeys(minecraft, false, false, steerLeft, steerRight);
            return;
        }

        double yawRadians = Math.toRadians(boat.getYRot());
        double forwardX = -Math.sin(yawRadians);
        double forwardZ = Math.cos(yawRadians);
        BlockPos ahead = BlockPos.containing(
            boat.getX() + forwardX * 3.0D,
            boat.getY(),
            boat.getZ() + forwardZ * 3.0D
        );
        if (!minecraft.level.hasChunkAt(ahead) || !minecraft.level.hasChunkAt(ahead.below())) {
            pauseMountedExploration(minecraft, "Boat exploration paused at an unloaded chunk boundary.");
            return;
        }

        BlockState aheadState = minecraft.level.getBlockState(ahead);
        if (aheadState.hasBlockEntity() || isUnsafe(aheadState)
            || !aheadState.getCollisionShape(minecraft.level, ahead).isEmpty()) {
            pauseMountedExploration(minecraft, "Boat exploration paused before a blocked or hazardous waterway.");
            return;
        }

        boolean waterAhead = minecraft.level.getFluidState(ahead).is(FluidTags.WATER)
            || minecraft.level.getFluidState(ahead.below()).is(FluidTags.WATER)
;
        if (!waterAhead) {
            pauseMountedExploration(minecraft, "Boat exploration reached the shoreline. Dismount to continue exploring on land.");
            return;
        }

        setVehicleMovementKeys(minecraft, true, false, steerLeft, steerRight);
        setStatus("Exploring by boat toward " + format(target));
        updateExplorationStallWatchdog(boat, "Boat");
    }

    private static void pauseMountedExploration(Minecraft minecraft, String message) {
        setMovementKeys(minecraft, false, false);
        explorationVehiclePaused = true;
        setStatus(message);
        BaritoneFeatureController.reportMountedExplorationStatus(message);
    }

    private static void updateExplorationStallWatchdog(Entity vehicle, String vehicleName) {
        Vec3 currentPosition = vehicle.position();
        if (lastHorsePosition == null || currentPosition.distanceToSqr(lastHorsePosition) >= 0.01D) {
            lastHorsePosition = currentPosition;
            stuckTicks = 0;
            return;
        }

        if (++stuckTicks >= STUCK_TIMEOUT_TICKS) {
            setMovementKeys(Minecraft.getInstance(), false, false);
            explorationVehiclePaused = true;
            setStatus(vehicleName + " exploration stalled. Dismount to continue with Baritone on foot.");
            BaritoneFeatureController.reportMountedExplorationStatus(lastStatus);
        }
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
        setVehicleMovementKeys(minecraft, forward, jump, false, false);
    }

    private static void setVehicleMovementKeys(Minecraft minecraft, boolean forward, boolean jump, boolean left, boolean right) {
        if (!ownsInputs) {
            previousForwardKeyDown = minecraft.options.keyUp.isDown();
            previousJumpKeyDown = minecraft.options.keyJump.isDown();
            previousLeftKeyDown = minecraft.options.keyLeft.isDown();
            previousRightKeyDown = minecraft.options.keyRight.isDown();
            previousSprintKeyDown = minecraft.options.keySprint.isDown();
            ownsInputs = true;
        }

        minecraft.options.keyUp.setDown(forward);
        minecraft.options.keyJump.setDown(jump);
        minecraft.options.keyLeft.setDown(left);
        minecraft.options.keyRight.setDown(right);
        minecraft.options.keySprint.setDown(false);
        lastForwardKeyDown = forward;
        lastJumpKeyDown = jump;
        lastLeftKeyDown = left;
        lastRightKeyDown = right;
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
            ownedInputHandler.setInputForceState(Input.MOVE_LEFT, left);
            ownedInputHandler.setInputForceState(Input.MOVE_RIGHT, right);
            ownedInputHandler.setInputForceState(Input.SPRINT, false);
            lastForwardForced = forward;
            lastJumpForced = jump;
            lastBackForced = false;
            lastLeftForced = left;
            lastRightForced = right;
            lastSprintForced = false;
        } catch (RuntimeException ignored) {
            // Vanilla keybinds remain available if Baritone is not initialized.
        }
    }

    private static void setStatus(String value) {
        if (!value.equals(lastStatus)) {
            lastStatus = value;
            BaritoneFeatureController.reportMountedWaypointStatus(value);
            BaritoneFeatureController.reportMountedExplorationStatus(value);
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
            if (minecraft.options.keyLeft.isDown() == lastLeftKeyDown) {
                minecraft.options.keyLeft.setDown(previousLeftKeyDown);
            }
            if (minecraft.options.keyRight.isDown() == lastRightKeyDown) {
                minecraft.options.keyRight.setDown(previousRightKeyDown);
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
        unloadedChunkPulseTicks = 0;
        stuckTicks = 0;
        lastHorsePosition = null;
        lastExplorationTarget = null;
        explorationVehiclePaused = false;
        unloadedChunkPulseTicks = 0;
        lastStatus = "";
    }

    /** Releases horse movement keys when the player disconnects or stops automation. */
    public static void reset(Minecraft minecraft) {
        releaseInputs(minecraft);
        resetProgress();
    }
}
