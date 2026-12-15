package com.tato.potatocraft.fabric.client.gathering;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.ClaimProtectionTracker;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;

import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Iterator;
import java.util.Set;

/**
 * Tracks only block changes made while a PotatoCraft gathering process owns the interaction.
 * Records are verified against the live world before any later cleanup action is attempted.
 */
public final class AutomationBlockTracker {
    private static final int MAX_TRACKED_BLOCKS = 512;
    private static final int MAX_SHAFT_DEPTH = 4;
    private static final Set<String> SAFE_COVER_BLOCKS = Set.of(
        "cobblestone", "cobbled_deepslate", "stone", "deepslate", "dirt", "coarse_dirt",
        "rooted_dirt", "netherrack", "blackstone", "tuff", "andesite", "granite", "diorite"
    );
    private static final Map<BlockPos, BlockState> forestryScaffolds = new LinkedHashMap<>();
    private static final Map<BlockPos, BlockState> miningHoles = new LinkedHashMap<>();
    private static BlockPos pendingBreak;
    private static BlockState pendingBreakState;
    private static BlockPos pendingPlacement;
    private static BlockState pendingPlacementState;
    private static final Map<BlockPos, Integer> pendingScaffoldConfirmations = new LinkedHashMap<>();
    private static ClientLevel trackedLevel;
    private static BlockPos pendingHoleRepair;
    private static long pendingHoleRepairDenialCount;
    private static int pendingHoleRepairWaitTicks;
    private static BlockPos pendingScaffoldCleanup;
    private static long pendingScaffoldCleanupDenialCount;
    private static int pendingScaffoldCleanupWaitTicks;

    private AutomationBlockTracker() {
    }

    public static void beforeBreak(BlockPos position, BlockState state) {
        Minecraft minecraft = Minecraft.getInstance();
        ensureWorld(minecraft);
        if (minecraft.player == null || minecraft.level == null || state.isAir()) return;
        if ((AutonomousGatheringController.isMiningActive() || BaritoneFeatureController.isMiningFeatureActive())
            && isBaritoneInputForced(Input.CLICK_LEFT)) {
            pendingBreak = position.immutable();
            pendingBreakState = state;
        }
    }

    public static void afterBreak(BlockPos position, boolean succeeded) {
        if (pendingBreak == null || !pendingBreak.equals(position)) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (succeeded && minecraft.level != null && minecraft.level.getBlockState(position).isAir()) {
            miningHoles.put(position.immutable(), pendingBreakState);
            trim(miningHoles);
        }
        pendingBreak = null;
        pendingBreakState = null;
    }

    public static void beforePlace(BlockPos position, BlockState state) {
        Minecraft minecraft = Minecraft.getInstance();
        ensureWorld(minecraft);
        if (minecraft.player == null || minecraft.level == null || !state.isAir()) return;
        if ((TreeHarvestController.isRunning() || BaritoneFeatureController.isBoundedClearingActive())
            && isBaritoneInputForced(Input.CLICK_RIGHT)) {
            pendingPlacement = position.immutable();
            pendingPlacementState = state;
        }
    }

    public static void afterPlace(BlockPos position, boolean succeeded) {
        if (pendingPlacement == null || !pendingPlacement.equals(position)) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (succeeded && minecraft.level != null) {
            BlockState placed = minecraft.level.getBlockState(position);
            if (!placed.isAir()) {
                forestryScaffolds.put(position.immutable(), placed);
                trim(forestryScaffolds);
            } else {
                pendingScaffoldConfirmations.put(position.immutable(), 40);
            }
        }
        pendingPlacement = null;
        pendingPlacementState = null;
    }

    /** Returns true while a block is still the exact temporary scaffold placed by automation. */
    public static boolean isTrackedScaffold(BlockPos position, BlockState current) {
        if (position == null || current == null) return false;
        BlockState tracked = forestryScaffolds.get(position);
        if (tracked == null) return false;
        if (!tracked.equals(current)) {
            forestryScaffolds.remove(position);
            return false;
        }
        return true;
    }

    /** Attempts to recover tracked forestry blocks after a tree has been harvested. */
    public static boolean tickForestryCleanup(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || minecraft.gui.screen() != null
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) return false;
        ensureWorld(minecraft);
        confirmPendingScaffolds(minecraft);
        if (pendingScaffoldCleanup != null) {
            if (ClaimProtectionTracker.getDenialCount() > pendingScaffoldCleanupDenialCount) {
                forestryScaffolds.remove(pendingScaffoldCleanup);
                TreeHarvestController.clearCleanupTarget(pendingScaffoldCleanup);
                pendingScaffoldCleanup = null;
                pendingScaffoldCleanupWaitTicks = 0;
                return true;
            }
            if (!minecraft.level.hasChunkAt(pendingScaffoldCleanup)
                || minecraft.level.getBlockState(pendingScaffoldCleanup).isAir()) {
                forestryScaffolds.remove(pendingScaffoldCleanup);
                TreeHarvestController.clearCleanupTarget(pendingScaffoldCleanup);
                pendingScaffoldCleanup = null;
                pendingScaffoldCleanupWaitTicks = 0;
                return true;
            }
            if (pendingScaffoldCleanupWaitTicks-- > 0) return true;
            pendingScaffoldCleanup = null;
        }
        if (forestryScaffolds.isEmpty()) return false;

        Map.Entry<BlockPos, BlockState> entry = forestryScaffolds.entrySet().iterator().next();
        BlockPos position = entry.getKey();
        BlockState expected = entry.getValue();
        if (!minecraft.level.hasChunkAt(position) || !minecraft.level.getBlockState(position).equals(expected)) {
            forestryScaffolds.remove(position);
            return true;
        }

        if (minecraft.player.distanceToSqr(Vec3.atCenterOf(position)) > 25.0D) {
            TreeHarvestController.setCleanupTarget(position);
            return true;
        }

        if (minecraft.player.blockPosition().equals(position)
            || minecraft.player.blockPosition().equals(position.above())
            || !minecraft.level.getBlockState(position.above()).getCollisionShape(minecraft.level, position.above()).isEmpty()
            || !minecraft.level.getBlockState(position).getFluidState().isEmpty()) {
            forestryScaffolds.remove(position);
            return true;
        }

        BlockInteractionGuard.TargetHit cleanupHit = BlockInteractionGuard.findVisibleHit(minecraft, position);
        if (cleanupHit == null) {
            TreeHarvestController.setCleanupTarget(position);
            return true;
        }

        minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, cleanupHit.aimPoint());
        pendingScaffoldCleanup = position;
        pendingScaffoldCleanupDenialCount = ClaimProtectionTracker.getDenialCount();
        pendingScaffoldCleanupWaitTicks = 40;
        minecraft.gameMode.destroyBlock(position);
        if (minecraft.level.getBlockState(position).isAir()) {
            forestryScaffolds.remove(position);
            TreeHarvestController.clearCleanupTarget(position);
            pendingScaffoldCleanup = null;
        }
        return true;
    }

    private static void confirmPendingScaffolds(Minecraft minecraft) {
        if (pendingScaffoldConfirmations.isEmpty()) return;

        Iterator<Map.Entry<BlockPos, Integer>> iterator = pendingScaffoldConfirmations.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, Integer> entry = iterator.next();
            BlockPos position = entry.getKey();
            if (!minecraft.level.hasChunkAt(position)) {
                iterator.remove();
                continue;
            }

            BlockState placed = minecraft.level.getBlockState(position);
            if (!placed.isAir()) {
                forestryScaffolds.put(position.immutable(), placed);
                trim(forestryScaffolds);
                iterator.remove();
                continue;
            }

            int remainingTicks = entry.getValue() - 1;
            if (remainingTicks <= 0) {
                iterator.remove();
            } else {
                entry.setValue(remainingTicks);
            }
        }
    }

    /** Returns whether verified mining openings still need cleanup. */
    public static boolean hasPendingMiningHoleRepairs() {
        return pendingHoleRepair != null || !miningHoles.isEmpty();
    }

    /** Covers only tracked openings with a verified four-block-or-deeper drop below them. */
    public static void tickMiningHoleRepair(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gameMode == null || minecraft.gui.screen() != null
            || ThreatHandlingController.hasCurrentThreat()
            || SurvivalController.isCriticalHealthMode()) return;
        ensureWorld(minecraft);
        if (pendingHoleRepair != null) {
            if (ClaimProtectionTracker.getDenialCount() > pendingHoleRepairDenialCount) {
                miningHoles.remove(pendingHoleRepair);
                pendingHoleRepair = null;
                pendingHoleRepairWaitTicks = 0;
            } else if (!minecraft.level.hasChunkAt(pendingHoleRepair)
                || !minecraft.level.getBlockState(pendingHoleRepair).isAir()) {
                miningHoles.remove(pendingHoleRepair);
                pendingHoleRepair = null;
                pendingHoleRepairWaitTicks = 0;
            } else if (pendingHoleRepairWaitTicks-- > 0) {
                return;
            } else {
                pendingHoleRepair = null;
            }
        }
        if (miningHoles.isEmpty()) return;

        for (Map.Entry<BlockPos, BlockState> entry : miningHoles.entrySet()) {
            BlockPos hole = entry.getKey();
            if (!minecraft.level.hasChunkAt(hole) || !minecraft.level.getBlockState(hole).isAir()) {
                miningHoles.remove(hole);
                return;
            }
            double horizontalDistanceSquared = minecraft.player.getX() - (hole.getX() + 0.5D);
            double horizontalZDistance = minecraft.player.getZ() - (hole.getZ() + 0.5D);
            horizontalDistanceSquared = horizontalDistanceSquared * horizontalDistanceSquared
                + horizontalZDistance * horizontalZDistance;
            int verticalDistance = minecraft.player.getBlockY() - hole.getY();
            if (horizontalDistanceSquared > 2.25D || verticalDistance < 1 || verticalDistance > MAX_SHAFT_DEPTH
                || !hasDeepDrop(minecraft, hole)) continue;
            if (placeCover(minecraft, hole)) {
                pendingHoleRepair = hole;
                pendingHoleRepairDenialCount = ClaimProtectionTracker.getDenialCount();
                pendingHoleRepairWaitTicks = 40;
                return;
            }
        }
    }

    private static boolean hasDeepDrop(Minecraft minecraft, BlockPos hole) {
        int airDepth = 0;
        for (int offset = 1; offset <= MAX_SHAFT_DEPTH; offset++) {
            BlockPos below = hole.below(offset);
            if (!minecraft.level.hasChunkAt(below)) return false;
            BlockState state = minecraft.level.getBlockState(below);
            if (!state.isAir() && state.getFluidState().isEmpty()) return false;
            airDepth++;
        }
        return airDepth >= MAX_SHAFT_DEPTH;
    }

    private static boolean placeCover(Minecraft minecraft, BlockPos hole) {
        Inventory inventory = minecraft.player.getInventory();
        int originalSelectedSlot = inventory.getSelectedSlot();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!(stack.getItem() instanceof BlockItem blockItem)) continue;

            String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (!SAFE_COVER_BLOCKS.contains(itemPath)) continue;

            BlockState cover = blockItem.getBlock().defaultBlockState();
            if (!cover.isSolidRender() || !cover.getFluidState().isEmpty()
                || cover.hasBlockEntity()
                || cover.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) continue;
            if (slot >= 9 && !(minecraft.player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu)) continue;

            BlockPos support = null;
            Direction face = null;
            for (Direction direction : Direction.values()) {
                BlockPos candidate = hole.relative(direction);
                if (!minecraft.level.hasChunkAt(candidate)) continue;
                BlockState supportState = minecraft.level.getBlockState(candidate);
                if (!supportState.hasBlockEntity() && supportState.isSolidRender()
                    && supportState.getFluidState().isEmpty()
                    && !supportState.is(net.minecraft.world.level.block.Blocks.CACTUS)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.CAMPFIRE)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.SOUL_CAMPFIRE)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.FIRE)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.WITHER_ROSE)
                    && !supportState.is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)) {
                    support = candidate;
                    face = direction.getOpposite();
                    break;
                }
            }
            if (support == null || face == null) continue;

            BlockInteractionGuard.TargetHit supportHit = BlockInteractionGuard.findVisibleHit(minecraft, support, face);
            if (supportHit == null) continue;

            int interactionSlot = slot;
            boolean borrowedSlot = slot >= 9;
            ItemStack candidateSnapshot = stack.copy();
            ItemStack displaced = ItemStack.EMPTY;
            if (borrowedSlot) {
                interactionSlot = HotbarSlotPolicy.reserveEmptySlot(minecraft.player, "mining-hole-repair");
                if (interactionSlot < 0) continue;
                displaced = inventory.getItem(interactionSlot).copy();
                minecraft.gameMode.handleContainerInput(
                    minecraft.player.inventoryMenu.containerId, slot, interactionSlot,
                    net.minecraft.world.inventory.ContainerInput.SWAP, minecraft.player);
                ItemStack currentInteractionStack = inventory.getItem(interactionSlot);
                if (!ItemStack.isSameItemSameComponents(currentInteractionStack, candidateSnapshot)
                    || currentInteractionStack.getCount() != candidateSnapshot.getCount()) {
                    HotbarSlotPolicy.release("mining-hole-repair");
                    continue;
                }
            }

            try {
                inventory.setSelectedSlot(interactionSlot);
                minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, supportHit.aimPoint());
                minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND, supportHit.hit());
            } finally {
                if (borrowedSlot) {
                    ItemStack currentSource = inventory.getItem(slot);
                    ItemStack currentHotbar = inventory.getItem(interactionSlot);
                    if (ItemStackSnapshotMatcher.matches(currentSource, displaced)
                        && (currentHotbar.isEmpty() || currentHotbar.getItem() == candidateSnapshot.getItem())) {
                        minecraft.gameMode.handleContainerInput(
                            minecraft.player.inventoryMenu.containerId, slot, interactionSlot,
                            net.minecraft.world.inventory.ContainerInput.SWAP, minecraft.player);
                    }
                    if (inventory.getSelectedSlot() == interactionSlot) inventory.setSelectedSlot(originalSelectedSlot);
                    HotbarSlotPolicy.release("mining-hole-repair");
                } else if (inventory.getSelectedSlot() == interactionSlot) {
                    inventory.setSelectedSlot(originalSelectedSlot);
                }
            }

            return true;
        }
        return false;
    }

    private static boolean isBaritoneInputForced(Input input) {
        try {
            return BaritoneAPI.getProvider().getPrimaryBaritone()
                .getInputOverrideHandler().isInputForcedDown(input);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static <T> void trim(Map<BlockPos, T> tracked) {
        while (tracked.size() > MAX_TRACKED_BLOCKS) {
            BlockPos first = tracked.keySet().iterator().next();
            tracked.remove(first);
        }
    }

    private static void ensureWorld(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null || trackedLevel == minecraft.level) return;
        clear();
        trackedLevel = minecraft.level;
    }

    public static void clear() {
        forestryScaffolds.clear();
        miningHoles.clear();
        pendingHoleRepair = null;
        pendingHoleRepairWaitTicks = 0;
        pendingScaffoldCleanup = null;
        pendingScaffoldCleanupWaitTicks = 0;
        pendingBreak = null;
        pendingBreakState = null;
        pendingPlacement = null;
        pendingPlacementState = null;
        pendingScaffoldConfirmations.clear();
        trackedLevel = null;
    }
}
