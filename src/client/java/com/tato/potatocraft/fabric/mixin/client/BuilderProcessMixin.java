package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Pair;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.gathering.AutomationBlockTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Makes bounded clearing break the nearest reachable block and hold that target
 * until it is removed, rather than selecting the first block in X/Y/Z scan order.
 */
@Mixin(targets = "baritone.process.BuilderProcess", remap = false)
public abstract class BuilderProcessMixin {
    @Unique
    private static final double POTATOCRAFT_PREFERRED_BREAK_DISTANCE_SQUARED = 12.25D;

    @Unique
    private BlockPos potatoCraft$lockedClearTarget;

    @Inject(method = "toBreakNearPlayer", at = @At("HEAD"), cancellable = true, remap = false)
    private void potatoCraft$preferNearestReachableClearTarget(@Coerce Object calculationContext,
        CallbackInfoReturnable<Optional<Pair<BetterBlockPos, Rotation>>> callback) {
        if (!BaritoneFeatureController.isBoundedClearingActive()) {
            potatoCraft$lockedClearTarget = null;
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            potatoCraft$lockedClearTarget = null;
            callback.setReturnValue(Optional.empty());
            return;
        }

        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        baritone.api.utils.IPlayerContext playerContext = baritone.getPlayerContext();
        BuilderCalculationContextInvoker context = (BuilderCalculationContextInvoker) calculationContext;
        double reachDistance = playerContext.playerController().getBlockReachDistance();

        if (potatoCraft$lockedClearTarget != null
            && potatoCraft$needsClearing(context, minecraft, potatoCraft$lockedClearTarget)
            && minecraft.player.position().distanceToSqr(Vec3.atCenterOf(potatoCraft$lockedClearTarget))
                <= POTATOCRAFT_PREFERRED_BREAK_DISTANCE_SQUARED) {
            Optional<Rotation> lockedRotation = RotationUtils.reachable(playerContext, potatoCraft$lockedClearTarget, reachDistance);
            if (lockedRotation.isPresent()) {
                callback.setReturnValue(Optional.of(new Pair<>(
                    new BetterBlockPos(
                        potatoCraft$lockedClearTarget.getX(),
                        potatoCraft$lockedClearTarget.getY(),
                        potatoCraft$lockedClearTarget.getZ()
                    ),
                    lockedRotation.get()
                )));
                return;
            }
        }
        potatoCraft$lockedClearTarget = null;

        BetterBlockPos center = playerContext.playerFeet();
        BlockPos pathStart = playerContext.playerFeet();
        int minimumY = BaritoneAPI.getSettings().breakFromAbove.value ? -1 : 0;
        List<BlockPos> candidates = new ArrayList<>(32);

        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = minimumY; dy <= 5; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    int x = center.getX() + dx;
                    int y = center.getY() + dy;
                    int z = center.getZ() + dz;
                    if (dy == -1 && pathStart != null
                        && x == pathStart.getX() && z == pathStart.getZ()) {
                        continue;
                    }

                    BlockPos position = new BlockPos(x, y, z);
                    if (potatoCraft$needsClearing(context, minecraft, position)) {
                        candidates.add(position);
                    }
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(
            position -> minecraft.player.position().distanceToSqr(Vec3.atCenterOf(position))
        ));

        for (BlockPos candidate : candidates) {
            if (minecraft.player.position().distanceToSqr(Vec3.atCenterOf(candidate))
                > POTATOCRAFT_PREFERRED_BREAK_DISTANCE_SQUARED) {
                continue;
            }

            Optional<Rotation> rotation = RotationUtils.reachable(playerContext, candidate, reachDistance);
            if (rotation.isEmpty()) continue;

            potatoCraft$lockedClearTarget = candidate.immutable();
            callback.setReturnValue(Optional.of(new Pair<>(
                new BetterBlockPos(candidate.getX(), candidate.getY(), candidate.getZ()),
                rotation.get()
            )));
            return;
        }

        callback.setReturnValue(Optional.empty());
    }

    @Unique
    private boolean potatoCraft$needsClearing(BuilderCalculationContextInvoker context,
        Minecraft minecraft, BlockPos position) {
        if (position == null || !minecraft.level.hasChunkAt(position)) return false;

        BlockState current = minecraft.level.getBlockState(position);
        // Temporary climbing blocks are deliberate footholds, not excavation targets.
        // Letting BuilderProcess clear them causes the place-break-replace loop.
        if (AutomationBlockTracker.isTrackedScaffold(position, current)) return false;
        if (current.isAir()
            || !current.getFluidState().isEmpty()
            || current.hasBlockEntity()
            || current.getBlock() instanceof FallingBlock
            || current.getDestroySpeed(minecraft.level, position) < 0.0F
            || current.is(Blocks.BEDROCK)
            || current.is(Blocks.BARRIER)
            || current.is(Blocks.REINFORCED_DEEPSLATE)
            || current.is(Blocks.END_PORTAL)
            || current.is(Blocks.END_GATEWAY)
            || current.is(Blocks.NETHER_PORTAL)
            || current.is(Blocks.RESPAWN_ANCHOR)
            || current.is(Blocks.TNT)) {
            return false;
        }

        BlockState desired = context.potatoCraft$getSchematic(
            position.getX(),
            position.getY(),
            position.getZ(),
            current
        );
        return desired != null && desired.isAir();
    }
}
