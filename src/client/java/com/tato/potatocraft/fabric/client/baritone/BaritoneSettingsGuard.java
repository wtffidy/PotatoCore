package com.tato.potatocraft.fabric.client.baritone;

import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import com.tato.potatocraft.fabric.client.ClientConfig;

import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/** Applies temporary, conservative Baritone settings and restores the user's exact configuration. */
public final class BaritoneSettingsGuard {
    private static boolean captured;
    private static long profileRevision;
    private static boolean previousAllowSprint;
    private static boolean previousAllowBreak;
    private static boolean previousAllowPlace;
    private static boolean previousAllowParkour;
    private static boolean previousAllowParkourAscend;
    private static boolean previousAllowParkourPlace;
    private static boolean previousAllowDownward;
    private static boolean previousAllowDiagonalDescend;
    private static boolean previousAllowOvershootDiagonalDescend;
    private static boolean previousAllowWaterBucketFall;
    private static boolean previousStrictLiquidCheck;
    private static boolean previousAssumeWalkOnLava;
    private static boolean previousMineScanDroppedItems;
    private static boolean previousExploreForBlocks;
    private static boolean previousAllowInventory;
    private static boolean previousAssumeExternalAutoTool;
    private static boolean previousAutoTool;
    private static boolean previousBuildInLayers;
    private static boolean previousAvoidUpdatingFallingBlocks;
    private static Rotation previousBuildSchematicRotation;
    private static boolean previousAllowPlaceInFluidsSource;
    private static boolean previousAllowPlaceInFluidsFlow;
    private static int previousMineGoalUpdateInterval;
    private static boolean previousForceInternalMining;
    private static int previousMineMaxOreLocationsCount;
    private static int previousMaxFallHeightNoWater;
    private static int previousCostVerificationLookahead;
    private static double previousBacktrackCostFavoringCoefficient;
    private static double previousBlockPlacementPenalty;
    private static boolean previousCancelOnGoalInvalidation;
    private static long previousMineDropLoiterDuration;
    private static List<Block> previousBlocksToAvoid = List.of();
    private static List<Item> previousAcceptableThrowawayItems = List.of();
    private static List<Block> previousBlocksToDisallowBreaking = List.of();
    private static TemporaryNavigationSnapshot temporaryNavigationSnapshot;

    private BaritoneSettingsGuard() {
    }

    /** Returns the revision of the active guarded Baritone profile or its restoration. */
    public static long getProfileRevision() {
        return profileRevision;
    }

    /**
     * Restores any finished inventory-trip navigation snapshot before active work resumes.
     * The task profile remains captured so the user's original settings are restored on stop.
     */
    private static Settings prepareActiveWorkProfile() {
        restoreTemporaryNavigationProfile();
        return capture();
    }

    /** Keeps the MineProcess permission enabled while a guarded mining task owns Baritone. */
    public static void ensureMiningPermissions() {
        Settings settings = prepareActiveWorkProfile();
        settings.allowBreak.value = true;
    }

    /** Keeps Baritone's farm process able to harvest and replant crops. */
    public static void ensureFarmingPermissions() {
        Settings settings = prepareActiveWorkProfile();
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.autoTool.value = false;
        settings.assumeExternalAutoTool.value = false;
    }

    /** Keeps bounded excavation able to clear blocks and place its tracked scaffolding. */
    public static void ensureExcavationPermissions() {
        Settings settings = prepareActiveWorkProfile();
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
    }

    /** Keeps active tree harvesting able to chop logs and place tracked scaffolding. */
    public static void ensureForestryPermissions() {
        Settings settings = prepareActiveWorkProfile();
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.allowParkour.value = true;
        settings.allowParkourAscend.value = true;
        settings.allowParkourPlace.value = true;
        settings.allowInventory.value = true;
    }

    /** Keeps Builder's delegated mine and placement work enabled without loosening block filters. */
    public static void ensureBuilderPermissions() {
        Settings settings = prepareActiveWorkProfile();
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.allowInventory.value = true;
    }

    /** Applies conservative movement and liquid handling for ordinary Baritone travel. */
    public static void applyNavigationProfile() {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyNavigationSettings(
            settings,
            previousCostVerificationLookahead,
            previousBlocksToAvoid,
            previousBlocksToDisallowBreaking
        );
        settings.maxFallHeightNoWater.value = Math.min(previousMaxFallHeightNoWater, 3);
        profileRevision++;
    }

    private static void applyNavigationSettings(Settings settings, int costLookahead, List<Block> existingAvoid,
        List<Block> existingDisallowBreaking) {
        settings.allowBreak.value = false;
        settings.allowPlace.value = false;
        settings.allowDownward.value = false;
        settings.allowParkour.value = false;
        settings.allowParkourAscend.value = false;
        settings.allowParkourPlace.value = false;
        settings.allowDiagonalDescend.value = false;
        settings.allowOvershootDiagonalDescend.value = false;
        settings.allowWaterBucketFall.value = false;
        // Revalidate the route farther ahead so a movement near a changed liquid edge is abandoned early.
        settings.costVerificationLookahead.value = Math.max(costLookahead, 10);
        // Preserve the user's strict-liquid setting. Baritone documents it for modded
        // fluid physics; forcing it on can make ordinary vanilla routes unnecessarily restrictive.
        settings.assumeWalkOnLava.value = false;
        settings.allowPlaceInFluidsSource.value = false;
        settings.allowPlaceInFluidsFlow.value = false;

        List<Block> blocksToAvoid = new ArrayList<>(existingAvoid);
        addIfMissing(blocksToAvoid, Blocks.LAVA);
        addIfMissing(blocksToAvoid, Blocks.MAGMA_BLOCK);
        addIfMissing(blocksToAvoid, Blocks.CACTUS);
        addIfMissing(blocksToAvoid, Blocks.CAMPFIRE);
        addIfMissing(blocksToAvoid, Blocks.SOUL_CAMPFIRE);
        addIfMissing(blocksToAvoid, Blocks.FIRE);
        addIfMissing(blocksToAvoid, Blocks.SOUL_FIRE);
        addIfMissing(blocksToAvoid, Blocks.WITHER_ROSE);
        addIfMissing(blocksToAvoid, Blocks.SWEET_BERRY_BUSH);
        addIfMissing(blocksToAvoid, Blocks.POWDER_SNOW);
        addIfMissing(blocksToAvoid, Blocks.POINTED_DRIPSTONE);
        addIfMissing(blocksToAvoid, Blocks.RESPAWN_ANCHOR);
        addIfMissing(blocksToAvoid, Blocks.TNT);
        addIfMissing(blocksToAvoid, Blocks.END_PORTAL);
        addIfMissing(blocksToAvoid, Blocks.END_GATEWAY);
        addIfMissing(blocksToAvoid, Blocks.END_PORTAL_FRAME);
        addIfMissing(blocksToAvoid, Blocks.NETHER_PORTAL);
        addIfMissing(blocksToAvoid, Blocks.REINFORCED_DEEPSLATE);
        settings.blocksToAvoid.value = blocksToAvoid;

        List<Block> blocksToDisallowBreaking = new ArrayList<>(existingDisallowBreaking);
        addIfMissing(blocksToDisallowBreaking, Blocks.LAVA);
        addIfMissing(blocksToDisallowBreaking, Blocks.MAGMA_BLOCK);
        addIfMissing(blocksToDisallowBreaking, Blocks.CACTUS);
        addIfMissing(blocksToDisallowBreaking, Blocks.CAMPFIRE);
        addIfMissing(blocksToDisallowBreaking, Blocks.SOUL_CAMPFIRE);
        addIfMissing(blocksToDisallowBreaking, Blocks.FIRE);
        addIfMissing(blocksToDisallowBreaking, Blocks.SOUL_FIRE);
        addIfMissing(blocksToDisallowBreaking, Blocks.WITHER_ROSE);
        addIfMissing(blocksToDisallowBreaking, Blocks.SWEET_BERRY_BUSH);
        addIfMissing(blocksToDisallowBreaking, Blocks.POWDER_SNOW);
        addIfMissing(blocksToDisallowBreaking, Blocks.POINTED_DRIPSTONE);
        addIfMissing(blocksToDisallowBreaking, Blocks.RESPAWN_ANCHOR);
        addIfMissing(blocksToDisallowBreaking, Blocks.TNT);
        addIfMissing(blocksToDisallowBreaking, Blocks.END_PORTAL);
        addIfMissing(blocksToDisallowBreaking, Blocks.END_GATEWAY);
        addIfMissing(blocksToDisallowBreaking, Blocks.END_PORTAL_FRAME);
        addIfMissing(blocksToDisallowBreaking, Blocks.NETHER_PORTAL);
        addIfMissing(blocksToDisallowBreaking, Blocks.REINFORCED_DEEPSLATE);
        settings.blocksToDisallowBreaking.value = blocksToDisallowBreaking;
    }
    /** Applies throttled, non-shaft mining on top of the conservative navigation profile. */
    public static void applyMiningProfile(boolean allowSprint) {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyNavigationProfile();
        settings.allowSprint.value = allowSprint;
        settings.allowBreak.value = true;
        settings.allowPlace.value = false;
        settings.assumeExternalAutoTool.value = ClientConfig.autoToolSwitchEnabled;
        settings.allowDownward.value = true;

        settings.exploreForBlocks.value = true;
        // Refresh the target set frequently so newly exposed nearby blocks replace stale distant goals.
        settings.mineGoalUpdateInterval.value = 5;
        settings.mineMaxOreLocationsCount.value = 64;
        // Mine from an adjacent reachable position instead of pathing into the target block.
        settings.forceInternalMining.value = false;
        settings.mineScanDroppedItems.value = true;
        // Keep the path alive after the ore disappears so Baritone can collect its drop.
        settings.cancelOnGoalInvalidation.value = false;
        settings.mineDropLoiterDurationMSThanksLouca.value = Math.max(
            settings.mineDropLoiterDurationMSThanksLouca.value,
            1000L
        );
        // Do not let the previous route outweigh a clear one-block detour around hazards.
        settings.backtrackCostFavoringCoefficient.value = 1.0D;
        settings.maxFallHeightNoWater.value = Math.min(previousMaxFallHeightNoWater, 3);

        List<Block> protectedBlocks = new ArrayList<>(settings.blocksToAvoid.value);
        addIfMissing(protectedBlocks, Blocks.SPAWNER);
        addIfMissing(protectedBlocks, Blocks.TRIAL_SPAWNER);
        addIfMissing(protectedBlocks, Blocks.VAULT);
        settings.blocksToAvoid.value = protectedBlocks;

        List<Block> unbreakableTargets = new ArrayList<>(settings.blocksToDisallowBreaking.value);
        addIfMissing(unbreakableTargets, Blocks.SPAWNER);
        addIfMissing(unbreakableTargets, Blocks.TRIAL_SPAWNER);
        addIfMissing(unbreakableTargets, Blocks.VAULT);
        settings.blocksToDisallowBreaking.value = unbreakableTargets;
        profileRevision++;
    }

    /**
     * Applies a local-only forestry profile.
     * Tree discovery is local, but the forestry controller can travel between unexplored chunks.
     */
    public static void applyForestryProfile(boolean allowSprint) {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyMiningProfile(allowSprint);

        // Forestry must be able to reach logs above the player. Baritone's
        // controlled parkour-ascend placement is the only profile allowed to
        // place temporary climbing blocks; AutomationBlockTracker records and
        // later recovers those verified placements.
        settings.allowPlace.value = true;
        settings.allowParkour.value = true;
        settings.allowParkourAscend.value = true;
        settings.allowParkourPlace.value = true;

        // Make scaffold routes competitive with long detours around the tree.
        // Baritone's default placement penalty is intentionally high to conserve blocks.
        settings.blockPlacementPenalty.value = Math.min(settings.blockPlacementPenalty.value, 1.0D);
        // Allow Baritone to move an eligible throwaway stack from the main inventory
        // when the hotbar does not already contain one.
        settings.allowInventory.value = true;
        addForestryThrowawayItems(settings);

        // Tree exploration is driven explicitly by the forestry controller; Baritone's
        // generic ore-exploration fallback remains disabled.
        settings.allowDownward.value = false;
        settings.exploreForBlocks.value = false;
        profileRevision++;
    }

    /** Keeps long-distance forest discovery in travel-only mode. */
    public static void applyForestryExplorationMode() {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = BaritoneAPI.getSettings();
        settings.allowSprint.value = true;
        settings.allowBreak.value = false;
        settings.allowPlace.value = false;
        settings.allowParkour.value = false;
        settings.allowParkourAscend.value = false;
        settings.allowParkourPlace.value = false;
        settings.allowInventory.value = false;
        profileRevision++;
    }

    /** Re-enables controlled climbing and tracked scaffolding only after a tree is selected. */
    public static void applyForestryHarvestingMode() {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = BaritoneAPI.getSettings();
        settings.allowSprint.value = !ClientConfig.miningPrecisionMode;
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.allowParkour.value = true;
        settings.allowParkourAscend.value = true;
        settings.allowParkourPlace.value = true;
        settings.blockPlacementPenalty.value = Math.min(settings.blockPlacementPenalty.value, 1.0D);
        settings.allowInventory.value = true;
        addForestryThrowawayItems(settings);
        profileRevision++;
    }

    /** Allows bounded excavation to climb to elevated targets using tracked temporary scaffold blocks. */
    public static void applyExcavationProfile(boolean allowSprint) {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyMiningProfile(allowSprint);
        settings.allowPlace.value = true;
        settings.allowParkour.value = true;
        settings.allowParkourAscend.value = true;
        settings.allowParkourPlace.value = true;
        settings.blockPlacementPenalty.value = Math.min(settings.blockPlacementPenalty.value, 1.0D);
        settings.allowInventory.value = true;
        profileRevision++;
    }

    /** Applies conservative crop-farming navigation and its configured inventory refill option. */
    public static void applyFarmProfile(boolean allowSprint, boolean allowInventory) {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyNavigationProfile();
        settings.allowSprint.value = allowSprint;
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.allowInventory.value = allowInventory;
        settings.autoTool.value = false;
        settings.assumeExternalAutoTool.value = false;
        settings.mineGoalUpdateInterval.value = 40;
        profileRevision++;
    }

    /** Enables Builder inventory pulls while keeping fluid placement disabled. */
    public static void applyBuilderProfile() {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        Settings settings = capture();
        applyNavigationProfile();
        settings.allowBreak.value = true;
        settings.allowPlace.value = true;
        settings.allowInventory.value = true;
        settings.buildSchematicRotation.value = Rotation.valueOf(ClientConfig.builderRotation);
        settings.buildInLayers.value = true;
        settings.avoidUpdatingFallingBlocks.value = true;
        profileRevision++;
    }

    /** Temporarily applies safe routing without losing the active mining/farming profile. */
    public static void applyTemporaryNavigationProfile() {
        // Never disable breaking while a MineProcess is still active. Callers must
        // pause their owned gathering task first; unmanaged Baritone mining is left alone.
        baritone.api.IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone.getMineProcess().isActive() || baritone.getFarmProcess().isActive()) {
            throw new IllegalStateException("Cannot apply temporary navigation while Baritone mining or farming is active.");
        }

        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        restoreTemporaryNavigationProfile();
        Settings settings = BaritoneAPI.getSettings();
        temporaryNavigationSnapshot = new TemporaryNavigationSnapshot(settings);
        applyNavigationSettings(
            settings,
            settings.costVerificationLookahead.value,
            settings.blocksToAvoid.value,
            settings.blocksToDisallowBreaking.value
        );
        settings.maxFallHeightNoWater.value = Math.min(temporaryNavigationSnapshot.maxFallHeightNoWater, 3);
        profileRevision++;
    }

    /** Restores the exact active Baritone profile that was in place before temporary routing. */
    public static void restoreTemporaryNavigationProfile() {
        if (temporaryNavigationSnapshot == null) return;
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();

        try {
            temporaryNavigationSnapshot.restore(BaritoneAPI.getSettings());
        } catch (RuntimeException ignored) {
            // Baritone may already be shutting down.
        } finally {
            temporaryNavigationSnapshot = null;
            profileRevision++;
        }
    }

    /** Restores every Baritone setting changed by this guard to its pre-task value. */
    public static void restore() {
        ThreatHandlingController.releaseCombatMovementProfileForProfileChange();
        restoreTemporaryNavigationProfile();
        if (!captured) {
            return;
        }

        try {
            Settings settings = BaritoneAPI.getSettings();
            settings.allowSprint.value = previousAllowSprint;
            settings.allowBreak.value = previousAllowBreak;
            settings.allowPlace.value = previousAllowPlace;
            settings.allowParkour.value = previousAllowParkour;
            settings.allowParkourAscend.value = previousAllowParkourAscend;
            settings.allowParkourPlace.value = previousAllowParkourPlace;
            settings.allowDownward.value = previousAllowDownward;
            settings.allowDiagonalDescend.value = previousAllowDiagonalDescend;
            settings.allowOvershootDiagonalDescend.value = previousAllowOvershootDiagonalDescend;
            settings.allowWaterBucketFall.value = previousAllowWaterBucketFall;
            settings.strictLiquidCheck.value = previousStrictLiquidCheck;
            settings.assumeWalkOnLava.value = previousAssumeWalkOnLava;
            settings.mineScanDroppedItems.value = previousMineScanDroppedItems;
            settings.exploreForBlocks.value = previousExploreForBlocks;
            settings.allowInventory.value = previousAllowInventory;
            settings.assumeExternalAutoTool.value = previousAssumeExternalAutoTool;
            settings.autoTool.value = previousAutoTool;
            settings.buildInLayers.value = previousBuildInLayers;
            settings.avoidUpdatingFallingBlocks.value = previousAvoidUpdatingFallingBlocks;
            settings.buildSchematicRotation.value = previousBuildSchematicRotation;
            settings.allowPlaceInFluidsSource.value = previousAllowPlaceInFluidsSource;
            settings.allowPlaceInFluidsFlow.value = previousAllowPlaceInFluidsFlow;
            settings.mineGoalUpdateInterval.value = previousMineGoalUpdateInterval;
            settings.forceInternalMining.value = previousForceInternalMining;
            settings.mineMaxOreLocationsCount.value = previousMineMaxOreLocationsCount;
            settings.backtrackCostFavoringCoefficient.value = previousBacktrackCostFavoringCoefficient;
            settings.blockPlacementPenalty.value = previousBlockPlacementPenalty;
            settings.cancelOnGoalInvalidation.value = previousCancelOnGoalInvalidation;
            settings.mineDropLoiterDurationMSThanksLouca.value = previousMineDropLoiterDuration;
            settings.maxFallHeightNoWater.value = previousMaxFallHeightNoWater;
            settings.costVerificationLookahead.value = previousCostVerificationLookahead;
            settings.blocksToAvoid.value = new ArrayList<>(previousBlocksToAvoid);
            settings.blocksToDisallowBreaking.value = new ArrayList<>(previousBlocksToDisallowBreaking);
            settings.acceptableThrowawayItems.value = new ArrayList<>(previousAcceptableThrowawayItems);
        } catch (RuntimeException ignored) {
            // Baritone settings may be unavailable during world shutdown.
        }

        captured = false;
        profileRevision++;
    }

    private static final class TemporaryNavigationSnapshot {
        private final boolean allowBreak;
        private final boolean allowPlace;
        private final boolean allowDownward;
        private final boolean allowParkour;
        private final boolean allowParkourAscend;
        private final boolean allowParkourPlace;
        private final boolean allowDiagonalDescend;
        private final boolean allowOvershootDiagonalDescend;
        private final boolean allowWaterBucketFall;
        private final boolean assumeWalkOnLava;
        private final boolean allowPlaceInFluidsSource;
        private final boolean allowPlaceInFluidsFlow;
        private final int costVerificationLookahead;
        private final double backtrackCostFavoringCoefficient;
        private final boolean cancelOnGoalInvalidation;
        private final long mineDropLoiterDuration;
        private final int maxFallHeightNoWater;
        private final List<Block> blocksToAvoid;
        private final List<Block> blocksToDisallowBreaking;

        private TemporaryNavigationSnapshot(Settings settings) {
            allowBreak = settings.allowBreak.value;
            allowPlace = settings.allowPlace.value;
            allowDownward = settings.allowDownward.value;
            allowParkour = settings.allowParkour.value;
            allowParkourAscend = settings.allowParkourAscend.value;
            allowParkourPlace = settings.allowParkourPlace.value;
            allowDiagonalDescend = settings.allowDiagonalDescend.value;
            allowOvershootDiagonalDescend = settings.allowOvershootDiagonalDescend.value;
            allowWaterBucketFall = settings.allowWaterBucketFall.value;
            assumeWalkOnLava = settings.assumeWalkOnLava.value;
            allowPlaceInFluidsSource = settings.allowPlaceInFluidsSource.value;
            allowPlaceInFluidsFlow = settings.allowPlaceInFluidsFlow.value;
            costVerificationLookahead = settings.costVerificationLookahead.value;
            backtrackCostFavoringCoefficient = settings.backtrackCostFavoringCoefficient.value;
            cancelOnGoalInvalidation = settings.cancelOnGoalInvalidation.value;
            mineDropLoiterDuration = settings.mineDropLoiterDurationMSThanksLouca.value;
            maxFallHeightNoWater = settings.maxFallHeightNoWater.value;
            blocksToAvoid = new ArrayList<>(settings.blocksToAvoid.value);
            blocksToDisallowBreaking = new ArrayList<>(settings.blocksToDisallowBreaking.value);
        }

        private void restore(Settings settings) {
            settings.allowBreak.value = allowBreak;
            settings.allowPlace.value = allowPlace;
            settings.allowDownward.value = allowDownward;
            settings.allowParkour.value = allowParkour;
            settings.allowParkourAscend.value = allowParkourAscend;
            settings.allowParkourPlace.value = allowParkourPlace;
            settings.allowDiagonalDescend.value = allowDiagonalDescend;
            settings.allowOvershootDiagonalDescend.value = allowOvershootDiagonalDescend;
            settings.allowWaterBucketFall.value = allowWaterBucketFall;
            settings.assumeWalkOnLava.value = assumeWalkOnLava;
            settings.allowPlaceInFluidsSource.value = allowPlaceInFluidsSource;
            settings.allowPlaceInFluidsFlow.value = allowPlaceInFluidsFlow;
            settings.costVerificationLookahead.value = costVerificationLookahead;
            settings.backtrackCostFavoringCoefficient.value = backtrackCostFavoringCoefficient;
            settings.cancelOnGoalInvalidation.value = cancelOnGoalInvalidation;
            settings.mineDropLoiterDurationMSThanksLouca.value = mineDropLoiterDuration;
            settings.maxFallHeightNoWater.value = maxFallHeightNoWater;
            settings.blocksToAvoid.value = new ArrayList<>(blocksToAvoid);
            settings.blocksToDisallowBreaking.value = new ArrayList<>(blocksToDisallowBreaking);
        }
    }

    private static Settings capture() {
        Settings settings = BaritoneAPI.getSettings();
        if (captured) {
            return settings;
        }

        previousAllowSprint = settings.allowSprint.value;
        previousAllowBreak = settings.allowBreak.value;
        previousAllowPlace = settings.allowPlace.value;
        previousAllowParkour = settings.allowParkour.value;
        previousAllowParkourAscend = settings.allowParkourAscend.value;
        previousAllowParkourPlace = settings.allowParkourPlace.value;
        previousAllowDownward = settings.allowDownward.value;
        previousAllowDiagonalDescend = settings.allowDiagonalDescend.value;
        previousAllowOvershootDiagonalDescend = settings.allowOvershootDiagonalDescend.value;
        previousAllowWaterBucketFall = settings.allowWaterBucketFall.value;
        previousStrictLiquidCheck = settings.strictLiquidCheck.value;
        previousAssumeWalkOnLava = settings.assumeWalkOnLava.value;
        previousMineScanDroppedItems = settings.mineScanDroppedItems.value;
        previousExploreForBlocks = settings.exploreForBlocks.value;
        previousAllowInventory = settings.allowInventory.value;
        previousAssumeExternalAutoTool = settings.assumeExternalAutoTool.value;
        previousAutoTool = settings.autoTool.value;
        previousBuildInLayers = settings.buildInLayers.value;
        previousAvoidUpdatingFallingBlocks = settings.avoidUpdatingFallingBlocks.value;
        previousBuildSchematicRotation = settings.buildSchematicRotation.value;
        previousAllowPlaceInFluidsSource = settings.allowPlaceInFluidsSource.value;
        previousAllowPlaceInFluidsFlow = settings.allowPlaceInFluidsFlow.value;
        previousMineGoalUpdateInterval = settings.mineGoalUpdateInterval.value;
        previousForceInternalMining = settings.forceInternalMining.value;
        previousMineMaxOreLocationsCount = settings.mineMaxOreLocationsCount.value;
        previousBacktrackCostFavoringCoefficient = settings.backtrackCostFavoringCoefficient.value;
        previousBlockPlacementPenalty = settings.blockPlacementPenalty.value;
        previousCancelOnGoalInvalidation = settings.cancelOnGoalInvalidation.value;
        previousMineDropLoiterDuration = settings.mineDropLoiterDurationMSThanksLouca.value;
        previousMaxFallHeightNoWater = settings.maxFallHeightNoWater.value;
        previousCostVerificationLookahead = settings.costVerificationLookahead.value;
        previousBlocksToAvoid = new ArrayList<>(settings.blocksToAvoid.value);
        previousBlocksToDisallowBreaking = new ArrayList<>(settings.blocksToDisallowBreaking.value);
        previousAcceptableThrowawayItems = new ArrayList<>(settings.acceptableThrowawayItems.value);
        captured = true;
        return settings;
    }

    /**
     * Prioritizes easy-to-recover blocks for temporary tree scaffolding.
     * Baritone only places items listed in acceptableThrowawayItems; the original
     * list is retained after these preferred forestry materials.
     */
    private static void addForestryThrowawayItems(Settings settings) {
        List<Item> items = new ArrayList<>();
        for (Item item : new Item[] {
            Blocks.DIRT.asItem(),
            Blocks.SCAFFOLDING.asItem(),
            Blocks.COARSE_DIRT.asItem(),
            Blocks.ROOTED_DIRT.asItem(),
            Blocks.OAK_LEAVES.asItem(),
            Blocks.SPRUCE_LEAVES.asItem(),
            Blocks.BIRCH_LEAVES.asItem(),
            Blocks.JUNGLE_LEAVES.asItem(),
            Blocks.ACACIA_LEAVES.asItem(),
            Blocks.DARK_OAK_LEAVES.asItem(),
            Blocks.MANGROVE_LEAVES.asItem(),
            Blocks.CHERRY_LEAVES.asItem(),
            Blocks.AZALEA_LEAVES.asItem(),
            Blocks.FLOWERING_AZALEA_LEAVES.asItem(),
            Blocks.COBBLESTONE.asItem(),
            Blocks.COBBLED_DEEPSLATE.asItem(),
            Blocks.NETHERRACK.asItem(),
            Blocks.STONE.asItem(),
            Blocks.DEEPSLATE.asItem(),
            Blocks.TUFF.asItem(),
            Blocks.ANDESITE.asItem(),
            Blocks.DIORITE.asItem(),
            Blocks.GRANITE.asItem(),
            Blocks.BLACKSTONE.asItem()
        }) {
            if (!items.contains(item)) items.add(item);
        }

        for (Item item : settings.acceptableThrowawayItems.value) {
            if (!items.contains(item)) items.add(item);
        }

        settings.acceptableThrowawayItems.value = items;
    }

    private static void addIfMissing(List<Block> blocks, Block block) {
        if (!blocks.contains(block)) {
            blocks.add(block);
        }
    }
}
