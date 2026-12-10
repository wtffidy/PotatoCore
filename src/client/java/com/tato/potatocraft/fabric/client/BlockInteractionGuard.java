package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Shared reach and line-of-sight validation for PotatoCraft's direct block interactions.
 * Baritone-managed processes retain Baritone's own selected-block and reachable-rotation checks.
 */
public final class BlockInteractionGuard {
    private static final double FACE_EPSILON = 0.002D;
    private static final double[] FACE_GRID = { 0.15D, 0.50D, 0.85D };
    private static final double FALLBACK_REACH_DISTANCE = 4.5D;

    private BlockInteractionGuard() {
    }

    /**
     * Finds the nearest visible point on any face of a target block within the active block reach.
     * Returns null when the target is unloaded, empty, out of reach, or occluded.
     */
    public static TargetHit findVisibleHit(Minecraft minecraft, BlockPos target) {
        return findVisibleHit(minecraft, target, null);
    }

    /**
     * Finds a visible hit on one required face. This is used when the placement face matters,
     * such as placing a scaffold block into a specific side of a hole.
     */
    public static TargetHit findVisibleHit(Minecraft minecraft, BlockPos target, Direction requiredFace) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || target == null || !minecraft.level.hasChunkAt(target)
            || minecraft.level.getBlockState(target).isAir()) {
            return null;
        }

        Vec3 eyePosition = minecraft.player.getEyePosition();
        double reachDistance = getBlockReachDistance();
        double reachDistanceSquared = reachDistance * reachDistance;
        TargetHit bestHit = null;
        double bestDistanceSquared = Double.MAX_VALUE;

        Direction[] faces = requiredFace == null ? Direction.values() : new Direction[] { requiredFace };
        for (Direction face : faces) {
            for (double firstOffset : FACE_GRID) {
                for (double secondOffset : FACE_GRID) {
                    Vec3 aimPoint = getFacePoint(target, face, firstOffset, secondOffset);
                    double distanceSquared = eyePosition.distanceToSqr(aimPoint);
                    if (distanceSquared > reachDistanceSquared || distanceSquared >= bestDistanceSquared) {
                        continue;
                    }

                    BlockHitResult hit = minecraft.level.clip(new ClipContext(
                        eyePosition,
                        aimPoint,
                        ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.NONE,
                        minecraft.player
                    ));
                    if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)
                        || (requiredFace != null && hit.getDirection() != requiredFace)) {
                        continue;
                    }

                    bestDistanceSquared = distanceSquared;
                    bestHit = new TargetHit(hit, aimPoint);
                }
            }
        }

        return bestHit;
    }

    /**
     * Finds a visible source-fluid hit inside block reach. Used to retrieve placed water safely.
     */
    public static TargetHit findVisibleFluidHit(Minecraft minecraft, BlockPos target) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || target == null || !minecraft.level.hasChunkAt(target)) {
            return null;
        }

        net.minecraft.world.level.material.FluidState fluidState = minecraft.level.getFluidState(target);
        if (fluidState.isEmpty() || !fluidState.isSource()) return null;

        Vec3 eyePosition = minecraft.player.getEyePosition();
        double reachDistanceSquared = getBlockReachDistance() * getBlockReachDistance();
        TargetHit bestHit = null;
        double bestDistanceSquared = Double.MAX_VALUE;
        double[] horizontalOffsets = { 0.20D, 0.50D, 0.80D };
        double[] verticalOffsets = { 0.20D, 0.45D, 0.70D, 0.85D };

        // Test points inside the fluid volume. Sampling only the block's outer top face can
        // miss water because a source fluid's surface is below the top of its block cell.
        for (double xOffset : horizontalOffsets) {
            for (double yOffset : verticalOffsets) {
                for (double zOffset : horizontalOffsets) {
                    Vec3 aimPoint = new Vec3(
                        target.getX() + xOffset,
                        target.getY() + yOffset,
                        target.getZ() + zOffset
                    );
                    double distanceSquared = eyePosition.distanceToSqr(aimPoint);
                    if (distanceSquared > reachDistanceSquared || distanceSquared >= bestDistanceSquared) {
                        continue;
                    }

                    BlockHitResult hit = minecraft.level.clip(new ClipContext(
                        eyePosition,
                        aimPoint,
                        ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.SOURCE_ONLY,
                        minecraft.player
                    ));
                    if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)) {
                        continue;
                    }

                    bestDistanceSquared = distanceSquared;
                    bestHit = new TargetHit(hit, aimPoint);
                }
            }
        }

        return bestHit;
    }

    /**
     * Checks the nearest point on the target block's outline against the active reach distance.
     * Use alongside a raycast-selected target when a caller already owns the camera rotation.
     */
    public static boolean isWithinReach(Minecraft minecraft, BlockPos target) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || target == null || !minecraft.level.hasChunkAt(target)) {
            return false;
        }

        net.minecraft.world.phys.shapes.VoxelShape shape = minecraft.level.getBlockState(target)
            .getShape(minecraft.level, target);
        if (shape.isEmpty()) return false;

        net.minecraft.world.phys.AABB bounds = shape.bounds();
        double minX = target.getX() + bounds.minX;
        double minY = target.getY() + bounds.minY;
        double minZ = target.getZ() + bounds.minZ;
        double maxX = target.getX() + bounds.maxX;
        double maxY = target.getY() + bounds.maxY;
        double maxZ = target.getZ() + bounds.maxZ;
        Vec3 eye = minecraft.player.getEyePosition();
        double deltaX = eye.x - Math.max(minX, Math.min(maxX, eye.x));
        double deltaY = eye.y - Math.max(minY, Math.min(maxY, eye.y));
        double deltaZ = eye.z - Math.max(minZ, Math.min(maxZ, eye.z));
        double reachDistance = getBlockReachDistance();
        return deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ <= reachDistance * reachDistance;
    }

    /** Returns the reach distance used by Baritone's player controller, with a safe vanilla fallback. */
    public static double getBlockReachDistance() {
        try {
            double reachDistance = BaritoneAPI.getProvider().getPrimaryBaritone()
                .getPlayerContext().playerController().getBlockReachDistance();
            if (Double.isFinite(reachDistance) && reachDistance > 0.0D) {
                return reachDistance;
            }
        } catch (RuntimeException ignored) {
            // Baritone may be unavailable during world startup or shutdown.
        }

        return FALLBACK_REACH_DISTANCE;
    }

    private static Vec3 getFacePoint(BlockPos target, Direction face, double firstOffset, double secondOffset) {
        double x = target.getX() + 0.50D;
        double y = target.getY() + 0.50D;
        double z = target.getZ() + 0.50D;

        switch (face) {
            case DOWN -> {
                x = target.getX() + firstOffset;
                y = target.getY() + FACE_EPSILON;
                z = target.getZ() + secondOffset;
            }
            case UP -> {
                x = target.getX() + firstOffset;
                y = target.getY() + 1.0D - FACE_EPSILON;
                z = target.getZ() + secondOffset;
            }
            case NORTH -> {
                x = target.getX() + firstOffset;
                y = target.getY() + secondOffset;
                z = target.getZ() + FACE_EPSILON;
            }
            case SOUTH -> {
                x = target.getX() + firstOffset;
                y = target.getY() + secondOffset;
                z = target.getZ() + 1.0D - FACE_EPSILON;
            }
            case WEST -> {
                x = target.getX() + FACE_EPSILON;
                y = target.getY() + secondOffset;
                z = target.getZ() + firstOffset;
            }
            case EAST -> {
                x = target.getX() + 1.0D - FACE_EPSILON;
                y = target.getY() + secondOffset;
                z = target.getZ() + firstOffset;
            }
        }

        return new Vec3(x, y, z);
    }

    public record TargetHit(BlockHitResult hit, Vec3 aimPoint) {
    }
}
