package com.tato.potatocraft.fabric.client;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;


import com.tato.potatocraft.fabric.client.integration.jei.AutoCraftController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;

import com.tato.potatocraft.fabric.client.integration.jei.SchematicMaterialPlanner;

import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.inventory.InventorySellController;
import com.tato.potatocraft.fabric.client.gathering.GatheringInventoryCleanup;

import com.tato.potatocraft.fabric.client.inventory.ItemPickupFilterController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.utils.input.Input;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWorldData;
import baritone.api.cache.Waypoint;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.schematic.ISchematicSystem;
import baritone.api.schematic.format.ISchematicFormat;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;

/** Coordinates Baritone features beyond gathering: building, exploration, and waypoints. */
public final class BaritoneFeatureController {
    private static final int MATERIAL_GATHER_SCAN_INTERVAL_TICKS = 40;
    private static final long MAX_SCHEMATIC_VOLUME = 1_000_000L;
    private static final long MAX_EXCAVATION_SCAN_VOLUME = 262_144L;
    private static BlockPos excavationCornerA;
    private static BlockPos excavationCornerB;
    private static String excavationDimension;
    private static String boundedMiningDimension;
    private static int boundedSafetyCheckTicks;
    private static BlockPos explorationOrigin;
    private static GoalComposite mountedExplorationGoal;
    private static IBaritone registeredExplorationVehicleBaritone;
    private static ExplorationVehicleProcess explorationVehicleProcess;
    private static List<String> activeWaypointRoute = List.of();
    private static int activeWaypointRouteIndex;
    private static IWaypoint activeWaypointRouteTarget;
    private static IWaypoint activeWaypointTarget;
    private static boolean activeWaypointHorseTravel;
    private static boolean navigationDeathResumePending;
    private static ExcavationRegion tunnelRegion;
    private static final int MATERIAL_GATHER_MAX_TARGET_LOCATIONS = 64;
    private static String status = "Idle";
    private static String activeFeature = "";
    private static List<ExcavationRegion> branchMiningRegions = List.of();
    private static int branchMiningIndex;
    private static List<MaterialGatherTask> materialGatherTasks = List.of();
    private static int materialGatherIndex;
    private static int materialGatherTargetCount;
    private static BlockOptionalMetaLookup materialGatherLookup;
    private static int materialGatherStartingCount;
    private static int materialGatheredBeforeDump;
    private static boolean materialGatherDumpResumePending;
    private static boolean materialGatherSpacePausePending;
    private static boolean materialGatherDeathResumePending;
    private static SchematicMaterialPlanner.Plan materialPlan;
    private static IBaritone registeredGatherSafetyBaritone;
    private static GatherSafetyProcess gatherSafetyProcess;
    private static int autoEatRetryTicks;
    private static int originalEatingSelectedSlot = -1;
    private static int swappedFoodInventorySlot = -1;
    private static int swappedFoodHotbarSlot = -1;
    private static ItemStack displacedEatingHotbarItem = ItemStack.EMPTY;
    private static ItemStack selectedEatingFoodSnapshot = ItemStack.EMPTY;
    private static PlayerIdentitySnapshot eatingSwapOwner;
    private static InteractionHand eatingHand = InteractionHand.MAIN_HAND;
    private static int eatingFoodStartCount = -1;
    private static int eatingItemsConsumed;
    private static boolean autoEatPauseRequested;
    private static boolean autoEatWantsFood;
    private static boolean eatingItemStarted;
    private static int eatingSwapPendingTicks;
    private static int eatingSwapWaitTicks;
    private static final int EATING_SWAP_CONFIRM_TICKS = 6;
    private static final int EATING_AUTOMATION_RESUME_TICKS = 40;
    private static final int HEALING_FOOD_THRESHOLD = 18;
    private static final int AUTO_EAT_RETRY_TICKS = 100;
    private static final Set<String> UNSAFE_GATHER_FOOD_IDS = Set.of(
        "rotten_flesh",
        "spider_eye",
        "poisonous_potato",
        "pufferfish",
        "raw_chicken",
        "chorus_fruit",
        "suspicious_stew",
        "golden_apple",
        "enchanted_golden_apple"
    );

    private BaritoneFeatureController() {
    }

    /** Captures one corner of a bounded excavation region in the current dimension. */
    public static boolean setExcavationCorner(Minecraft minecraft, boolean firstCorner) {
        if (!hasWorld(minecraft)) return false;
        BlockPos position = minecraft.player.blockPosition().immutable();
        String currentDimension = minecraft.level.dimension().toString();
        if (excavationDimension != null && !excavationDimension.equals(currentDimension)) {
            excavationCornerA = null;
            excavationCornerB = null;
        }
        excavationDimension = currentDimension;
        if (firstCorner) excavationCornerA = position;
        else excavationCornerB = position;
        status = "Excavation corner " + (firstCorner ? "A" : "B") + " set to "
            + position.getX() + ", " + position.getY() + ", " + position.getZ();
        return true;
    }

    /** Sets one excavation corner from manually entered X, Y, Z coordinates. */
    public static boolean setExcavationCornerCoordinates(Minecraft minecraft, boolean firstCorner, String coordinates) {
        if (!hasWorld(minecraft)) return false;

        BlockPos position = parseBlockCoordinates(coordinates);
        if (position == null) {
            status = "Enter three integer coordinates in X, Y, Z order.";
            return false;
        }
        if (position.getY() < minecraft.level.getMinY() || position.getY() >= minecraft.level.getMaxY()) {
            status = "Excavation corner Y is outside this world's build height.";
            return false;
        }

        String currentDimension = minecraft.level.dimension().toString();
        if (excavationDimension != null && !excavationDimension.equals(currentDimension)) {
            excavationCornerA = null;
            excavationCornerB = null;
        }
        excavationDimension = currentDimension;
        if (firstCorner) excavationCornerA = position;
        else excavationCornerB = position;

        status = "Excavation corner " + (firstCorner ? "A" : "B") + " set to " + formatBlockPosition(position);
        return true;
    }

    /** Parses exactly three signed integer coordinates in X, Y, Z order. */
    private static BlockPos parseBlockCoordinates(String coordinates) {
        if (coordinates == null || coordinates.isBlank()) return null;

        String normalized = coordinates.trim()
            .replace("(", "")
            .replace(")", "")
            .replace("[", "")
            .replace("]", "");
        String[] parts = normalized.split("[,\\s]+");
        if (parts.length != 3) return null;

        try {
            return new BlockPos(
                Integer.parseInt(parts[0]),
                Integer.parseInt(parts[1]),
                Integer.parseInt(parts[2])
            );
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String formatBlockPosition(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    /** Prevents manually entered extreme coordinates from overflowing preview dimensions. */
    private static int safeDimension(long dimension) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, dimension));
    }

    /** Cycles between the supported safe block filters. */
    public static void cycleExcavationFilter() {
        ClientConfig.excavationFilter = switch (ClientConfig.excavationFilter) {
            case "stone" -> "soil";
            case "soil" -> "all_safe";
            default -> "stone";
        };
        ClientConfig.save();
    }

    public static String getExcavationFilterLabel() {
        return switch (ClientConfig.excavationFilter) {
            case "stone" -> "Stone";
            case "soil" -> "Soil, sand and gravel";
            default -> "All safe blocks";
        };
    }

    /** Clears both selected excavation corners and their dimension binding. */
    public static void clearExcavationCorners() {
        excavationCornerA = null;
        excavationCornerB = null;
        excavationDimension = null;
        status = "Excavation corners cleared.";
    }

    public static String getExcavationCornerLabel(boolean firstCorner) {
        BlockPos position = firstCorner ? excavationCornerA : excavationCornerB;
        return position == null ? "Not set" : position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    /** Returns the saved corner coordinates for the manual excavation inputs. */
    public static String getExcavationCornerCoordinates(boolean firstCorner) {
        BlockPos position = firstCorner ? excavationCornerA : excavationCornerB;
        return position == null ? "" : formatBlockPosition(position);
    }

    /** Identifies the bounded clear-area features for Baritone's nearest-break-target mixin. */
    public static boolean isBoundedClearingActive() {
        return "Excavation".equals(activeFeature)
            || "Tunnel".equals(activeFeature)
            || "Branch mining".equals(activeFeature);
    }

    /** Validates the selected cuboid without loading chunks or touching the world. */
    public static ExcavationPreview getExcavationPreview(Minecraft minecraft) {
        if (!hasWorld(minecraft)) return new ExcavationPreview(false, status, 0, 0, 0, 0);
        if (excavationCornerA == null || excavationCornerB == null) {
            return new ExcavationPreview(false, "Set both excavation corners first.", 0, 0, 0, 0);
        }
        if (excavationDimension == null || !excavationDimension.equals(minecraft.level.dimension().toString())) {
            return new ExcavationPreview(false, "Excavation corners belong to another dimension. Set both corners again.", 0, 0, 0, 0);
        }

        int minX = Math.min(excavationCornerA.getX(), excavationCornerB.getX());
        int minY = Math.min(excavationCornerA.getY(), excavationCornerB.getY());
        int minZ = Math.min(excavationCornerA.getZ(), excavationCornerB.getZ());
        int maxX = Math.max(excavationCornerA.getX(), excavationCornerB.getX());
        int maxY = Math.max(excavationCornerA.getY(), excavationCornerB.getY());
        int maxZ = Math.max(excavationCornerA.getZ(), excavationCornerB.getZ());
        long widthLong = (long) maxX - minX + 1L;
        long heightLong = (long) maxY - minY + 1L;
        long lengthLong = (long) maxZ - minZ + 1L;
        int width = safeDimension(widthLong);
        int height = safeDimension(heightLong);
        int length = safeDimension(lengthLong);
        boolean exceedsAxisLimit = widthLong > MAX_EXCAVATION_SCAN_VOLUME
            || heightLong > MAX_EXCAVATION_SCAN_VOLUME
            || lengthLong > MAX_EXCAVATION_SCAN_VOLUME;
        long volume = exceedsAxisLimit ? MAX_EXCAVATION_SCAN_VOLUME + 1L : widthLong * heightLong * lengthLong;
        if (exceedsAxisLimit || volume > MAX_EXCAVATION_SCAN_VOLUME) {
            return new ExcavationPreview(false, "Region exceeds the 262,144-cell scan safety limit.", 0, width, height, length);
        }
        if (minY < minecraft.level.getMinY() || maxY >= minecraft.level.getMaxY()) {
            return new ExcavationPreview(false, "Region crosses the world build-height boundary.", 0, width, height, length);
        }

        int blocks = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos position = new BlockPos(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)) {
                        return new ExcavationPreview(false, "Region contains unloaded chunks. Move closer and preview again.", blocks,
                            maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
                    }
                    BlockState state = minecraft.level.getBlockState(position);
                    if (state.isAir()) continue;
                    if (!isAllowedExcavationBlock(minecraft, position, state)) {
                        String blockName = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                        return new ExcavationPreview(false, "Blocked by " + blockName + " at " + x + ", " + y + ", " + z,
                            blocks, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
                    }
                    blocks++;
                }
            }
        }

        return new ExcavationPreview(true, "Preview valid: " + blocks + " blocks can be removed.", blocks,
            maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
    }

    /** Refuses filtered excavation until a target-constrained process can enforce the selected filter. */
    public static boolean startExcavation(Minecraft minecraft) {
        if (!hasWorld(minecraft)) return false;
        if (excavationCornerA == null || excavationCornerB == null) {
            status = "Set both excavation corners before starting.";
            return false;
        }
        if (excavationDimension == null || !excavationDimension.equals(minecraft.level.dimension().toString())) {
            status = "Excavation corners belong to another dimension. Set both corners again.";
            return false;
        }
        if (countEmptyInventorySlots(minecraft) < 2) {
            status = "Excavation needs at least two empty inventory slots.";
            return false;
        }

        BlockPos playerSupport = minecraft.player.blockPosition().below();
        if (isWithinRegion(playerSupport, excavationCornerA, excavationCornerB)
            && !minecraft.level.getBlockState(playerSupport).isAir()) {
            status = "Excavation rejected: move off the selected region's floor before starting.";
            return false;
        }

        String safetyIssue = getRegionSafetyIssue(minecraft, excavationCornerA, excavationCornerB, true);
        if (safetyIssue != null) {
            status = "Excavation rejected: " + safetyIssue;
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyExcavationProfile(!ClientConfig.miningPrecisionMode);
            IBaritone baritone = primary();
            baritone.getBuilderProcess().clearArea(excavationCornerA, excavationCornerB);
            if (!baritone.getBuilderProcess().isActive()) {
                baritone.getPathingBehavior().cancelEverything();
                BaritoneSettingsGuard.restore();
                status = "Baritone rejected excavation. Check block-breaking permissions and server protection.";
                return false;
            }

            activeFeature = "Excavation";
            status = "Excavating selected region";
            boundedSafetyCheckTicks = 0;
            return true;
        } catch (RuntimeException exception) {
            try {
                IBaritone baritone = primary();
                baritone.getBuilderProcess().onLostControl();
                baritone.getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Preserve the original start failure.
            }
            BaritoneSettingsGuard.restore();
            status = "Could not start excavation: " + message(exception);
            return false;
        }
    }

    private static boolean isAllowedExcavationBlock(Minecraft minecraft, BlockPos position, BlockState state) {
        if (!isAllowedSafeTerrainBlock(minecraft, position, state)) return false;

        return switch (ClientConfig.excavationFilter) {
            case "stone" -> state.is(BlockTags.BASE_STONE_OVERWORLD);
            case "soil" -> state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL);
            default -> !state.is(Blocks.BEDROCK) && !state.is(Blocks.BARRIER);
        };
    }

    private static boolean isAllowedSafeTerrainBlock(Minecraft minecraft, BlockPos position, BlockState state) {
        return !state.hasBlockEntity()
            && !(state.getBlock() instanceof FallingBlock)
            && state.getFluidState().isEmpty()
            && state.getDestroySpeed(minecraft.level, position) >= 0.0F
            && !state.is(Blocks.BEDROCK)
            && !state.is(Blocks.BARRIER)
            && !state.is(Blocks.RESPAWN_ANCHOR)
            && !state.is(Blocks.TNT)
            && !state.is(Blocks.END_PORTAL)
            && !state.is(Blocks.END_GATEWAY)
            && !state.is(Blocks.NETHER_PORTAL)
            && !state.is(Blocks.CACTUS)
            && !state.is(Blocks.MAGMA_BLOCK)
            && !state.is(Blocks.CAMPFIRE)
            && !state.is(Blocks.SOUL_CAMPFIRE)
            && !state.is(Blocks.FIRE)
            && !state.is(Blocks.SOUL_FIRE)
            && !state.is(Blocks.WITHER_ROSE)
            && !state.is(Blocks.SWEET_BERRY_BUSH)
            && !state.is(Blocks.POWDER_SNOW)
            && !state.is(Blocks.POINTED_DRIPSTONE);
    }

    /** Returns a safety failure without loading chunks, or null when the entire bounded region is safe. */
    private static boolean isWithinRegion(BlockPos position, BlockPos first, BlockPos second) {
        return position.getX() >= Math.min(first.getX(), second.getX())
            && position.getX() <= Math.max(first.getX(), second.getX())
            && position.getY() >= Math.min(first.getY(), second.getY())
            && position.getY() <= Math.max(first.getY(), second.getY())
            && position.getZ() >= Math.min(first.getZ(), second.getZ())
            && position.getZ() <= Math.max(first.getZ(), second.getZ());
    }

    private static String getRegionSafetyIssue(Minecraft minecraft, BlockPos first, BlockPos second, boolean configuredFilter) {
        if (minecraft == null || minecraft.level == null || first == null || second == null) return "World or region is unavailable.";
        int minX = Math.min(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ());
        int maxX = Math.max(first.getX(), second.getX());
        int maxY = Math.max(first.getY(), second.getY());
        int maxZ = Math.max(first.getZ(), second.getZ());
        long width = (long) maxX - minX + 1L;
        long height = (long) maxY - minY + 1L;
        long length = (long) maxZ - minZ + 1L;
        if (width > MAX_EXCAVATION_SCAN_VOLUME
            || height > MAX_EXCAVATION_SCAN_VOLUME
            || length > MAX_EXCAVATION_SCAN_VOLUME
            || width * height * length > MAX_EXCAVATION_SCAN_VOLUME) {
            return "Region exceeds the 262,144-cell scan safety limit.";
        }
        if (minY < minecraft.level.getMinY() || maxY >= minecraft.level.getMaxY()) return "Region crosses the world build-height boundary.";

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos position = new BlockPos(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)) return "Region contains unloaded chunks.";
                    BlockState state = minecraft.level.getBlockState(position);
                    if (state.isAir()) continue;
                    boolean allowed = configuredFilter
                        ? isAllowedExcavationBlock(minecraft, position, state)
                        : isAllowedSafeTerrainBlock(minecraft, position, state);
                    if (!allowed) {
                        return "Unsafe block " + BuiltInRegistries.BLOCK.getKey(state.getBlock())
                            + " at " + x + ", " + y + ", " + z + ".";
                    }
                }
            }
        }
        return null;
    }

    public record ExcavationPreview(boolean valid, String message, int blockCount, int width, int height, int length) {
    }

    /** Starts exploring outward from the player's current X/Z position. */
    public static boolean startExploring(Minecraft minecraft) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyNavigationProfile();
            IBaritone baritone = primary();
            BlockPos position = minecraft.player.blockPosition();
            explorationOrigin = position;
            mountedExplorationGoal = null;
            ensureExplorationVehicleProcess(baritone);
            baritone.getExploreProcess().explore(position.getX(), position.getZ());
            activeFeature = "Exploration";
            status = "Exploring within " + ClientConfig.explorationRadius + " blocks of "
                + position.getX() + ", " + position.getZ();
            return true;
        } catch (RuntimeException exception) {
            explorationOrigin = null;
            BaritoneSettingsGuard.restore();
            status = "Could not start exploration: " + message(exception);
            return false;
        }
    }

    /** Adjusts the soft horizontal exploration radius. */
    public static void adjustExplorationRadius(int amount) {
        ClientConfig.explorationRadius = Math.max(32, Math.min(2048, ClientConfig.explorationRadius + amount));
        ClientConfig.save();
    }

    /** Adds an existing world waypoint to the saved travel route. */
    public static boolean addWaypointToRoute(String name) {
        if (name == null || name.isBlank()) {
            status = "Enter a waypoint name before adding it to the route.";
            return false;
        }
        IWaypoint waypoint = resolveWaypointInput(name.trim());
        if (waypoint == null) {
            status = "Waypoint not found or coordinates could not be saved: " + name;
            return false;
        }
        List<String> route = getSavedWaypointRoute();
        if (route.stream().anyMatch(value -> value.equalsIgnoreCase(waypoint.getName()))) {
            status = waypoint.getName() + " is already in the route.";
            return false;
        }
        route = new ArrayList<>(route);
        route.add(waypoint.getName());
        ClientConfig.waypointRoute = String.join("\n", route);
        ClientConfig.save();
        status = "Added " + waypoint.getName() + " to the route.";
        return true;
    }

    /** Resolves a saved waypoint name or creates a persistent waypoint from X, Y, Z input. */
    private static IWaypoint resolveWaypointInput(String input) {
        BlockPos coordinates = parseBlockCoordinates(input);
        if (coordinates == null) {
            return getWaypoints().stream()
                .filter(value -> value.getName().equalsIgnoreCase(input))
                .max(Comparator.comparingLong(IWaypoint::getCreationTimestamp))
                .orElse(null);
        }

        try {
            IWorldData world = primary().getWorldProvider().getCurrentWorld();
            if (world == null) {
                status = "World waypoint storage is unavailable.";
                return null;
            }

            IWaypoint existing = world.getWaypoints().getAllWaypoints().stream()
                .filter(value -> value.getLocation().equals(coordinates))
                .findFirst()
                .orElse(null);
            if (existing != null) return existing;

            String baseName = "Coordinates " + formatBlockPosition(coordinates);
            String waypointName = baseName;
            Set<String> existingNames = world.getWaypoints().getAllWaypoints().stream()
                .map(IWaypoint::getName)
                .collect(java.util.stream.Collectors.toSet());
            int suffix = 2;
            while (existingNames.contains(waypointName)) {
                waypointName = baseName + " (" + suffix++ + ")";
            }

            IWaypoint waypoint = new Waypoint(
                waypointName,
                IWaypoint.Tag.USER,
                new BetterBlockPos(coordinates.getX(), coordinates.getY(), coordinates.getZ())
            );
            world.getWaypoints().addWaypoint(waypoint);
            status = "Saved coordinate waypoint: " + waypointName;
            return waypoint;
        } catch (RuntimeException exception) {
            status = "Could not save coordinate waypoint: " + message(exception);
            return null;
        }
    }

    /** Attempts to mount the nearest nearby tamed, saddled horse before waypoint travel. */
    private static boolean tryMountNearbyHorse(Minecraft minecraft) {
        if (!ClientConfig.waypointUseHorseEnabled || minecraft == null || minecraft.player == null
            || minecraft.level == null || minecraft.gameMode == null || minecraft.player.isPassenger()
            || minecraft.gui.screen() != null) {
            return false;
        }

        LocalPlayer player = minecraft.player;
        AbstractHorse horse = minecraft.level.getEntitiesOfClass(
                AbstractHorse.class,
                player.getBoundingBox().inflate(8.0D),
                candidate -> candidate.isAlive()
                    && candidate.isTamed()
                    && candidate.isSaddled()
                    && candidate.getPassengers().isEmpty()
                    && player.hasLineOfSight(candidate)
                    && player.distanceToSqr(candidate) <= 64.0D
            )
            .stream()
            .min(Comparator.comparingDouble(player::distanceToSqr))
            .orElse(null);
        if (horse == null) return false;

        int selectedSlot = player.getInventory().getSelectedSlot();
        int emptySlot = player.getInventory().getItem(selectedSlot).isEmpty()
            ? selectedSlot
            : findEmptyHotbarSlot(player);
        if (emptySlot < 0) {
            status = "Nearby horse found, but mounting needs an empty hotbar slot.";
            return false;
        }

        try {
            player.getInventory().setSelectedSlot(emptySlot);
            minecraft.gameMode.interact(
                player,
                horse,
                new EntityHitResult(horse, horse.getBoundingBox().getCenter()),
                InteractionHand.MAIN_HAND
            );
            return player.getVehicle() == horse;
        } finally {
            player.getInventory().setSelectedSlot(selectedSlot);
        }
    }

    private static int findEmptyHotbarSlot(LocalPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).isEmpty()) return slot;
        }
        return -1;
    }

    /** Updates the activity status while the mounted waypoint controller owns movement. */
    public static void reportMountedWaypointStatus(String message) {
        if (isMountedHorseWaypointTravelActive() && message != null && !message.isBlank()) {
            status = message;
        }
    }

    /** True while a waypoint task is intentionally navigating with a mounted horse. */
    public static boolean isMountedHorseWaypointTravelActive() {
        return activeWaypointHorseTravel
            && ("Waypoint travel".equals(activeFeature) || "Waypoint route".equals(activeFeature));
    }

    /** Stops manual horse steering but leaves the selected waypoint available for on-foot Baritone travel. */
    public static void releaseMountedHorseTravel() {
        activeWaypointHorseTravel = false;
    }

    /** Returns the current destination while mounted waypoint travel owns movement. */
    public static BlockPos getMountedWaypointTarget() {
        if (!isMountedHorseWaypointTravelActive()) return null;
        IWaypoint target = "Waypoint route".equals(activeFeature)
            ? activeWaypointRouteTarget
            : activeWaypointTarget;
        return target == null ? null : target.getLocation();
    }

    /** Advances or completes the waypoint task when a mounted horse reaches its destination. */
    public static boolean handleMountedWaypointArrival(Minecraft minecraft) {
        if (!isMountedHorseWaypointTravelActive() || minecraft == null || minecraft.player == null) return false;

        BlockPos target = getMountedWaypointTarget();
        if (target == null) {
            finishMountedWaypointTravel("Horse travel stopped: waypoint target is unavailable.");
            return true;
        }

        double horizontalDistanceSquared = minecraft.player.distanceToSqr(
            target.getX() + 0.5D,
            minecraft.player.getY(),
            target.getZ() + 0.5D
        );
        if (horizontalDistanceSquared > 6.25D
            || Math.abs(minecraft.player.getY() - (target.getY() + 0.5D)) > 4.0D) {
            return false;
        }

        if ("Waypoint route".equals(activeFeature)) {
            activeWaypointRouteIndex++;
            if (activeWaypointRouteIndex < activeWaypointRoute.size() && startNextWaypointInRoute()) {
                status = "Horse reached waypoint. " + status;
                return true;
            }
            finishMountedWaypointTravel("Horse completed the waypoint route.");
            return true;
        }

        finishMountedWaypointTravel("Horse reached " + activeWaypointTarget.getName() + ".");
        return true;
    }

    /** Releases the temporary mounted-navigation task without dismounting the player. */
    private static void finishMountedWaypointTravel(String finalStatus) {
        try {
            IBaritone baritone = primary();
            baritone.getCustomGoalProcess().onLostControl();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // The horse can remain mounted even if Baritone is unavailable during shutdown.
        }

        activeFeature = "";
        activeWaypointTarget = null;
        activeWaypointRouteTarget = null;
        activeWaypointRoute = List.of();
        activeWaypointRouteIndex = 0;
        activeWaypointHorseTravel = false;
        BaritoneSettingsGuard.restore();
        status = finalStatus;
    }

    /** True while Exploration is active and the player is riding a supported horse or boat. */
    public static boolean isMountedExplorationVehicleActive() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!"Exploration".equals(activeFeature) || minecraft.player == null || !minecraft.player.isPassenger()) {
            return false;
        }

        Entity vehicle = minecraft.player.getVehicle();
        if (vehicle instanceof AbstractHorse) return true;
        return isBoatVehicle(vehicle);
    }

    /** Returns the nearest live Baritone exploration chunk goal for mounted steering. */
    public static BlockPos getMountedExplorationTarget(Minecraft minecraft) {
        if (!isMountedExplorationVehicleActive() || minecraft == null || minecraft.player == null) return null;

        GoalComposite composite = mountedExplorationGoal;
        if (composite == null) return null;

        GoalXZ nearestGoal = null;
        double nearestDistanceSquared = Double.MAX_VALUE;
        for (Goal goal : composite.goals()) {
            if (!(goal instanceof GoalXZ target)) continue;
            double dx = target.getX() + 0.5D - minecraft.player.getX();
            double dz = target.getZ() + 0.5D - minecraft.player.getZ();
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared < nearestDistanceSquared) {
                nearestDistanceSquared = distanceSquared;
                nearestGoal = target;
            }
        }

        return nearestGoal == null
            ? null
            : new BlockPos(nearestGoal.getX(), minecraft.player.getBlockY(), nearestGoal.getZ());
    }

    /** Updates the exploration status while mounted steering temporarily owns movement. */
    public static void reportMountedExplorationStatus(String message) {
        if ("Exploration".equals(activeFeature) && message != null && !message.isBlank()) {
            status = message;
        }
    }

    private static boolean isBoatVehicle(Entity vehicle) {
        if (vehicle == null) return false;
        String entityPath = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();
        return entityPath != null && entityPath.toLowerCase(Locale.ROOT).contains("boat");
    }

    private static void ensureExplorationVehicleProcess(IBaritone baritone) {
        if (baritone == null || registeredExplorationVehicleBaritone == baritone && explorationVehicleProcess != null) {
            return;
        }

        registeredExplorationVehicleBaritone = baritone;
        explorationVehicleProcess = new ExplorationVehicleProcess(baritone);
        baritone.getPathingControlManager().registerProcess(explorationVehicleProcess);
    }

    /** Keeps Baritone's real chunk-selection logic active while pausing its on-foot movement on vehicles. */
    private static final class ExplorationVehicleProcess implements IBaritoneProcess {
        private final IBaritone baritone;

        private ExplorationVehicleProcess(IBaritone baritone) {
            this.baritone = baritone;
        }

        @Override
        public boolean isActive() {
            return isMountedExplorationVehicleActive() && baritone.getExploreProcess().isActive();
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            PathingCommand exploreCommand = baritone.getExploreProcess().onTick(false, isSafeToCancel);
            if (exploreCommand == null || exploreCommand.goal == null) {
                mountedExplorationGoal = null;
            } else if (exploreCommand.goal instanceof GoalComposite composite) {
                mountedExplorationGoal = composite;
            } else if (exploreCommand.goal instanceof GoalXZ goal) {
                mountedExplorationGoal = new GoalComposite(goal);
            } else {
                mountedExplorationGoal = null;
            }

            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // Baritone's ExploreProcess must remain active so it can resume on foot after dismounting.
        }

        @Override
        public double priority() {
            return 10.0D;
        }

        @Override
        public String displayName0() {
            return "Mounted exploration";
        }
    }

    /** Returns the persisted waypoint route as readable names. */
    public static List<String> getSavedWaypointRoute() {
        if (ClientConfig.waypointRoute == null || ClientConfig.waypointRoute.isBlank()) return List.of();
        return java.util.Arrays.stream(ClientConfig.waypointRoute.split("\\R"))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .distinct()
            .toList();
    }

    public static String getWaypointRouteLabel() {
        List<String> route = getSavedWaypointRoute();
        return route.isEmpty() ? "No route saved" : String.join(" -> ", route);
    }

    public static void clearWaypointRoute() {
        ClientConfig.waypointRoute = "";
        activeWaypointRoute = List.of();
        activeWaypointRouteIndex = 0;
        activeWaypointRouteTarget = null;
        if (activeFeature.equals("Waypoint route")) stop();
        ClientConfig.save();
        status = "Waypoint route cleared.";
    }

    /** Starts travelling through each saved waypoint in order. */
    public static boolean startWaypointRoute() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!hasWorld(minecraft)) return false;

        List<String> route = getSavedWaypointRoute();
        if (route.isEmpty()) {
            status = "Add at least one waypoint to the route first.";
            return false;
        }
        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyNavigationProfile();
            if (ClientConfig.waypointUseHorseEnabled) tryMountNearbyHorse(minecraft);
            activeWaypointHorseTravel = minecraft.player.getVehicle() instanceof AbstractHorse;
            activeWaypointRoute = route;
            activeWaypointRouteIndex = 0;
            if (!startNextWaypointInRoute()) {
                activeWaypointRoute = List.of();
                BaritoneSettingsGuard.restore();
                return false;
            }
            return true;
        } catch (RuntimeException exception) {
            activeWaypointRoute = List.of();
            BaritoneSettingsGuard.restore();
            status = "Could not start waypoint route: " + message(exception);
            return false;
        }
    }

    private static boolean startNextWaypointInRoute() {
        if (activeWaypointRouteIndex < 0 || activeWaypointRouteIndex >= activeWaypointRoute.size()) return false;
        String name = activeWaypointRoute.get(activeWaypointRouteIndex);
        activeWaypointRouteTarget = getWaypoints().stream()
            .filter(value -> value.getName().equalsIgnoreCase(name))
            .max(Comparator.comparingLong(IWaypoint::getCreationTimestamp))
            .orElse(null);
        if (activeWaypointRouteTarget == null) {
            status = "Route stopped: waypoint no longer exists: " + name;
            return false;
        }
        primary().getCustomGoalProcess().setGoalAndPath(new GoalBlock(activeWaypointRouteTarget.getLocation()));
        activeFeature = "Waypoint route";
        status = "Route waypoint " + (activeWaypointRouteIndex + 1) + "/" + activeWaypointRoute.size()
            + ": " + activeWaypointRouteTarget.getName();
        return true;
    }

    /** Starts a bounded, straight tunnel in the direction the player is facing. */
    public static boolean startTunnel(Minecraft minecraft, int height, int width, int depth) {
        if (!hasWorld(minecraft)) {
            return false;
        }
        if (height < 2 || height > 6 || width < 1 || width > 5 || depth < 1 || depth > 64
            || (long) height * width * depth > 4096L) {
            status = "Tunnel dimensions are outside the safe limits (2-6 high, 1-5 wide, 1-64 deep; 4,096 blocks max).";
            return false;
        }
        if (countEmptyInventorySlots(minecraft) < 2) {
            status = "Tunnel mining needs at least two empty inventory slots.";
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyExcavationProfile(!ClientConfig.miningPrecisionMode);
            BlockPos origin = minecraft.player.blockPosition();
            boundedMiningDimension = minecraft.level.dimension().toString();
            boundedSafetyCheckTicks = 0;
            Direction facing = minecraft.player.getDirection();
            int halfWidth = (width - 1) / 2;
            int extraWidth = (width - 1) % 2;
            BlockPos first;
            BlockPos second;
            switch (facing) {
                case EAST -> {
                    first = new BlockPos(origin.getX(), origin.getY(), origin.getZ() - halfWidth);
                    second = new BlockPos(origin.getX() + depth - 1, origin.getY() + height - 1, origin.getZ() + halfWidth + extraWidth);
                }
                case WEST -> {
                    first = new BlockPos(origin.getX(), origin.getY(), origin.getZ() + halfWidth + extraWidth);
                    second = new BlockPos(origin.getX() - depth + 1, origin.getY() + height - 1, origin.getZ() - halfWidth);
                }
                case NORTH -> {
                    first = new BlockPos(origin.getX() - halfWidth, origin.getY(), origin.getZ());
                    second = new BlockPos(origin.getX() + halfWidth + extraWidth, origin.getY() + height - 1, origin.getZ() - depth + 1);
                }
                case SOUTH -> {
                    first = new BlockPos(origin.getX() + halfWidth + extraWidth, origin.getY(), origin.getZ());
                    second = new BlockPos(origin.getX() - halfWidth, origin.getY() + height - 1, origin.getZ() + depth - 1);
                }
                default -> throw new IllegalStateException("Unsupported facing direction");
            }

            int minY = Math.min(first.getY(), second.getY());
            int maxY = Math.max(first.getY(), second.getY());
            if (minY < minecraft.level.getMinY() || maxY >= minecraft.level.getMaxY()) {
                BaritoneSettingsGuard.restore();
                status = "Tunnel would cross the world's build-height boundary.";
                return false;
            }

            String safetyIssue = getRegionSafetyIssue(minecraft, first, second, false);
            if (safetyIssue != null) {
                BaritoneSettingsGuard.restore();
                status = "Tunnel rejected: " + safetyIssue;
                return false;
            }

            IBaritone baritone = primary();
            baritone.getBuilderProcess().clearArea(first, second);
            if (!baritone.getBuilderProcess().isActive()) {
                baritone.getPathingBehavior().cancelEverything();
                BaritoneSettingsGuard.restore();
                status = "Baritone rejected the tunnel. Check block-breaking permissions.";
                return false;
            }

            tunnelRegion = new ExcavationRegion(first, second);
            activeFeature = "Tunnel";
            status = "Tunnelling " + height + "x" + width + "x" + depth + " toward " + facing.getName();
            return true;
        } catch (RuntimeException exception) {
            try {
                IBaritone baritone = primary();
                baritone.getBuilderProcess().onLostControl();
                baritone.getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Keep the original start failure as the reported error.
            }
            BaritoneSettingsGuard.restore();
            status = "Could not start tunnel: " + message(exception);
            return false;
        }
    }

    /** Starts a bounded set of parallel branch-mining lanes using Baritone's clear-area process. */
    public static boolean startBranchMining(Minecraft minecraft, int height, int depth, int branchCount, int spacing) {
        if (!hasWorld(minecraft)) {
            return false;
        }
        if (height < 2 || height > 4 || depth < 8 || depth > 48
            || branchCount < 2 || branchCount > 5 || spacing < 3 || spacing > 8
            || (long) height * (depth * branchCount + spacing * (branchCount - 1) + 1L) > 4096L) {
            status = "Branch dimensions are outside the safe limits.";
            return false;
        }
        if (countEmptyInventorySlots(minecraft) < 2) {
            status = "Branch mining needs at least two empty inventory slots.";
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
            BlockPos origin = minecraft.player.blockPosition();
            Direction facing = minecraft.player.getDirection();
            List<ExcavationRegion> regions = new java.util.ArrayList<>(branchCount + 1);
            int crosscutLength = spacing * (branchCount - 1) + 1;
            BlockPos crosscutFirst;
            BlockPos crosscutSecond;
            switch (facing) {
                case EAST -> {
                    crosscutFirst = new BlockPos(origin.getX(), origin.getY(), origin.getZ());
                    crosscutSecond = new BlockPos(origin.getX(), origin.getY() + height - 1, origin.getZ() + crosscutLength - 1);
                }
                case WEST -> {
                    crosscutFirst = new BlockPos(origin.getX(), origin.getY(), origin.getZ() - crosscutLength + 1);
                    crosscutSecond = new BlockPos(origin.getX(), origin.getY() + height - 1, origin.getZ());
                }
                case NORTH -> {
                    crosscutFirst = new BlockPos(origin.getX() - crosscutLength + 1, origin.getY(), origin.getZ());
                    crosscutSecond = new BlockPos(origin.getX(), origin.getY() + height - 1, origin.getZ());
                }
                case SOUTH -> {
                    crosscutFirst = new BlockPos(origin.getX(), origin.getY(), origin.getZ());
                    crosscutSecond = new BlockPos(origin.getX() + crosscutLength - 1, origin.getY() + height - 1, origin.getZ());
                }
                default -> throw new IllegalStateException("Unsupported facing direction");
            }
            regions.add(new ExcavationRegion(crosscutFirst, crosscutSecond));
            for (int branch = 0; branch < branchCount; branch++) {
                int lateralOffset = branch * spacing;
                BlockPos first;
                BlockPos second;
                switch (facing) {
                    case EAST -> {
                        first = new BlockPos(origin.getX(), origin.getY(), origin.getZ() + lateralOffset);
                        second = new BlockPos(origin.getX() + depth - 1, origin.getY() + height - 1, origin.getZ() + lateralOffset);
                    }
                    case WEST -> {
                        first = new BlockPos(origin.getX(), origin.getY(), origin.getZ() - lateralOffset);
                        second = new BlockPos(origin.getX() - depth + 1, origin.getY() + height - 1, origin.getZ() - lateralOffset);
                    }
                    case NORTH -> {
                        first = new BlockPos(origin.getX() - lateralOffset, origin.getY(), origin.getZ());
                        second = new BlockPos(origin.getX() - lateralOffset, origin.getY() + height - 1, origin.getZ() - depth + 1);
                    }
                    case SOUTH -> {
                        first = new BlockPos(origin.getX() + lateralOffset, origin.getY(), origin.getZ());
                        second = new BlockPos(origin.getX() + lateralOffset, origin.getY() + height - 1, origin.getZ() + depth - 1);
                    }
                    default -> throw new IllegalStateException("Unsupported facing direction");
                }
                regions.add(new ExcavationRegion(first, second));
            }

            int minY = origin.getY();
            int maxY = minY + height - 1;
            if (minY < minecraft.level.getMinY() || maxY >= minecraft.level.getMaxY()) {
                BaritoneSettingsGuard.restore();
                status = "Branch mining would cross the world's build-height boundary.";
                return false;
            }

            boundedMiningDimension = minecraft.level.dimension().toString();
            boundedSafetyCheckTicks = 0;
            branchMiningRegions = List.copyOf(regions);
            branchMiningIndex = 0;
            if (!startNextBranchMiningLane()) {
                branchMiningRegions = List.of();
                branchMiningIndex = 0;
                BaritoneSettingsGuard.restore();
                return false;
            }
            activeFeature = "Branch mining";
            status = "Branch mining segment 1/" + branchMiningRegions.size();
            return true;
        } catch (RuntimeException exception) {
            try {
                IBaritone baritone = primary();
                baritone.getBuilderProcess().onLostControl();
                baritone.getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Keep the original start failure as the reported error.
            }
            branchMiningRegions = List.of();
            branchMiningIndex = 0;
            BaritoneSettingsGuard.restore();
            status = "Could not start branch mining: " + message(exception);
            return false;
        }
    }

    private static boolean startNextBranchMiningLane() {
        if (branchMiningIndex < 0 || branchMiningIndex >= branchMiningRegions.size()) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || boundedMiningDimension == null
            || !boundedMiningDimension.equals(minecraft.level.dimension().toString())) {
            status = "Branch mining stopped: dimension changed.";
            return false;
        }
        ExcavationRegion region = branchMiningRegions.get(branchMiningIndex);
        String safetyIssue = getRegionSafetyIssue(minecraft, region.first(), region.second(), false);
        if (safetyIssue != null) {
            status = "Branch lane rejected: " + safetyIssue;
            return false;
        }
        IBaritone baritone = primary();
        baritone.getBuilderProcess().clearArea(region.first(), region.second());
        if (!baritone.getBuilderProcess().isActive()) {
            status = "Baritone rejected branch lane " + (branchMiningIndex + 1) + ".";
            return false;
        }
        return true;
    }

    private static boolean shouldCheckBoundedRegionSafety() {
        if (++boundedSafetyCheckTicks < 20) return false;
        boundedSafetyCheckTicks = 0;
        return true;
    }

    private static int countEmptyInventorySlots(Minecraft minecraft) {
        if (minecraft.player == null) {
            return 0;
        }
        net.minecraft.world.entity.player.Inventory inventory = minecraft.player.getInventory();
        int emptySlots = 0;
        for (int slot = 0; slot < Math.min(36, inventory.getContainerSize()); slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                emptySlots++;
            }
        }
        return emptySlots;
    }

    private record ExcavationRegion(BlockPos first, BlockPos second) {
    }

    /** Follows other visible players using Baritone's follow process. */
    public static boolean startFollowingPlayers(Minecraft minecraft) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyNavigationProfile();
            IBaritone baritone = primary();
            baritone.getFollowProcess().follow(entity -> entity instanceof Player target && target != minecraft.player);
            activeFeature = "Follow players";
            status = "Following nearby players";
            return true;
        } catch (RuntimeException exception) {
            BaritoneSettingsGuard.restore();
            status = "Could not start following: " + message(exception);
            return false;
        }
    }

    /** Collects nearby dropped item stacks through Baritone's pickup process. */
    public static boolean startCollectingItems(Minecraft minecraft) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        try {
            prepareForFeatureStart();
            BaritoneSettingsGuard.applyNavigationProfile();
            IBaritone baritone = primary();
            baritone.getFollowProcess().pickup(ItemPickupFilterController::shouldPickup);
            activeFeature = "Item pickup";
            status = "Collecting nearby dropped items (filter: " + ClientConfig.itemPickupFilter + ")";
            return true;
        } catch (RuntimeException exception) {
            BaritoneSettingsGuard.restore();
            status = "Could not start item pickup: " + message(exception);
            return false;
        }
    }

    private static void prepareForFeatureStart() {
        AutonomousGatheringController.stop();
        stop();
    }

    /** Returns the local schematic directory, creating it when necessary. */
    public static Path getSchematicDirectory(Minecraft minecraft) {
        Path directory = minecraft.gameDirectory.toPath().resolve("schematics");
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            status = "Could not create schematic folder: " + message(exception);
        }
        return directory;
    }

    /** Lists files whose extensions are registered by this Baritone build. */
    public static List<Path> getAvailableSchematics(Minecraft minecraft) {
        Path directory = getSchematicDirectory(minecraft);
        List<String> extensions = BaritoneAPI.getProvider().getSchematicSystem().getFileExtensions().stream()
            .map(value -> value.toLowerCase(Locale.ROOT))
            .toList();

        try (Stream<Path> files = Files.list(directory)) {
            return files
                .filter(Files::isRegularFile)
                .filter(path -> {
                    String fileName = path.getFileName().toString();
                    int extensionIndex = fileName.lastIndexOf('.');
                    return extensionIndex >= 0
                        && extensions.contains(fileName.substring(extensionIndex + 1).toLowerCase(Locale.ROOT));
                })
                .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                .toList();
        } catch (IOException exception) {
            status = "Could not read schematic folder: " + message(exception);
            return List.of();
        }
    }

    /** Parses a schematic and calculates its dimensions and inventory material requirements. */
    public static SchematicPreview previewSchematic(Minecraft minecraft, String schematicPath) {
        if (minecraft.player == null || schematicPath == null || schematicPath.isBlank()) {
            return new SchematicPreview(false, "Select a schematic first", 0, 0, 0, 0, List.of());
        }

        try {
            Path requestedPath = Path.of(schematicPath.trim());
            Path resolvedPath = requestedPath.isAbsolute()
                ? requestedPath.normalize()
                : getSchematicDirectory(minecraft).resolve(requestedPath).normalize();
            File schematicFile = resolvedPath.toFile();
            if (!schematicFile.isFile()) {
                return new SchematicPreview(false, "File not found", 0, 0, 0, 0, List.of());
            }

            ISchematicFormat format = BaritoneAPI.getProvider().getSchematicSystem().getByFile(schematicFile).orElse(null);
            if (format == null) {
                return new SchematicPreview(false, "Unsupported schematic format", 0, 0, 0, 0, List.of());
            }

            baritone.api.schematic.IStaticSchematic schematic;
            try (InputStream input = new FileInputStream(schematicFile)) {
                schematic = format.parse(input);
            }

            long volume = (long) schematic.widthX() * schematic.heightY() * schematic.lengthZ();
            if (volume > MAX_SCHEMATIC_VOLUME) {
                return new SchematicPreview(false, "Preview limited to 1,000,000 blocks; use a smaller schematic", schematic.widthX(), schematic.heightY(), schematic.lengthZ(), volume, List.of());
            }

            Map<Item, Integer> requiredItems = new HashMap<>();
            int totalBlocks = 0;
            for (int y = 0; y < schematic.heightY(); y++) {
                for (int z = 0; z < schematic.lengthZ(); z++) {
                    for (int x = 0; x < schematic.widthX(); x++) {
                        BlockState state = schematic.getDirect(x, y, z);
                        if (state == null || state.isAir()) {
                            continue;
                        }

                        Item item = state.getBlock().asItem();
                        if (item == null || item == net.minecraft.world.item.Items.AIR) {
                            continue;
                        }

                        requiredItems.merge(item, 1, Integer::sum);
                        totalBlocks++;
                    }
                }
            }

            List<MaterialRequirement> materials = requiredItems.entrySet().stream()
                .map(entry -> {
                    int available = minecraft.player.getInventory().countItem(entry.getKey());
                    int required = entry.getValue();
                    return new MaterialRequirement(
                        new net.minecraft.world.item.ItemStack(entry.getKey()).getHoverName().getString(),
                        entry.getKey(),
                        required,
                        available,
                        Math.max(0, required - available)
                    );
                })
                .sorted(Comparator.comparingInt(MaterialRequirement::missing).reversed()
                    .thenComparing(Comparator.comparingInt(MaterialRequirement::required).reversed()))
                .toList();

            return new SchematicPreview(
                true,
                "Preview ready",
                schematic.widthX(),
                schematic.heightY(),
                schematic.lengthZ(),
                totalBlocks,
                materials
            );
        } catch (IOException | RuntimeException exception) {
            return new SchematicPreview(false, "Could not preview schematic: " + message(exception), 0, 0, 0, 0, List.of());
        }
    }

    public record MaterialRequirement(String name, Item item, int required, int available, int missing) {
    }

    private record MaterialGatherTask(String name, Item item, Block[] targets, int quantity) {
    }

    /** Plans schematic ingredients through JEI, then mines directly obtainable raw block materials. */
    public static boolean startGatheringMissingMaterials(Minecraft minecraft, String schematicPath) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        SchematicPreview preview = previewSchematic(minecraft, schematicPath);
        if (!preview.valid()) {
            status = preview.message();
            return false;
        }

        List<SchematicMaterialPlanner.Target> targets = preview.materials().stream()
            .filter(material -> material.missing() > 0)
            .map(material -> new SchematicMaterialPlanner.Target(material.item(), material.missing()))
            .toList();
        materialPlan = SchematicMaterialPlanner.create(minecraft, targets);
        if (!materialPlan.jeiAvailable()) {
            status = materialPlan.status();
            return false;
        }

        List<MaterialGatherTask> tasks = materialPlan.gatherMaterials().stream()
            .map(material -> {
                Block[] blocks = BuiltInRegistries.BLOCK.stream()
                    .filter(block -> block.asItem() == material.item())
                    .filter(block -> !block.defaultBlockState().isAir())
                    .toArray(Block[]::new);
                return blocks.length == 0
                    ? null
                    : new MaterialGatherTask(new net.minecraft.world.item.ItemStack(material.item()).getHoverName().getString(), material.item(), blocks, material.quantity());
            })
            .filter(task -> task != null)
            .toList();

        if (tasks.isEmpty()) {
            if (ClientConfig.builderAutoCraftEnabled && !materialPlan.craftingSteps().isEmpty()) {
                prepareForFeatureStart();
                activeFeature = "Auto crafting";
                boolean started = AutoCraftController.start(materialPlan.craftingSteps());
                status = started ? AutoCraftController.getStatus() : "Could not start automatic crafting";
                return started;
            }

            int craftingSteps = materialPlan.craftingSteps().size();
            int unresolved = materialPlan.unresolved().size();
            status = craftingSteps == 0 && unresolved == 0
                ? "All schematic materials are already in your inventory"
                : "JEI plan ready: " + craftingSteps + " crafting steps, " + unresolved + " unresolved items";
            return false;
        }

        prepareForFeatureStart();
        materialGatherTasks = tasks;
        materialGatherIndex = 0;
        activeFeature = "Material gathering";
        status = "Preparing raw materials from the JEI recipe plan";
        return startNextMaterialGatherTask(minecraft);
    }

    /** Returns the most recent JEI material plan for display in the Builder tab. */
    public static SchematicMaterialPlanner.Plan getMaterialPlan() {
        return materialPlan;
    }

    private static boolean startNextMaterialGatherTask(Minecraft minecraft) {
        while (materialGatherIndex < materialGatherTasks.size()) {
            MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
            if (task.quantity() <= 0) {
                materialGatherIndex++;
                continue;
            }
            try {
                IBaritone baritone = primary();
                baritone.getPathingBehavior().cancelEverything();
                applyMaterialGatherSettings();
                ensureGatherSafetyProcess(baritone);
                BlockOptionalMetaLookup lookup = new BlockOptionalMetaLookup(task.targets());
                int currentCount = countMatchingItems(minecraft, lookup);
                materialGatherTargetCount = currentCount + task.quantity();
                materialGatherLookup = lookup;
                materialGatherStartingCount = currentCount;
                materialGatheredBeforeDump = 0;
                materialGatherDumpResumePending = false;
                materialGatherSpacePausePending = false;
                baritone.getMineProcess().mine(materialGatherTargetCount, lookup);
                if (!baritone.getMineProcess().isActive()) {
                    throw new IllegalStateException("Baritone rejected the material mining task.");
                }
                status = "Gathering " + task.name() + " (" + currentCount + "/" + materialGatherTargetCount + " items)";
                return true;
            } catch (RuntimeException exception) {
                try {
                    primary().getMineProcess().cancel();
                } catch (RuntimeException ignored) {
                    // Preserve the original task-start error.
                }
                status = "Could not gather " + task.name() + ": " + message(exception);
                materialGatherIndex++;
            }
        }

        materialGatherTasks = List.of();
        materialGatherIndex = 0;
        materialGatherTargetCount = 0;
        materialGatherLookup = null;
        activeFeature = "";
        autoEatPauseRequested = false;
        restoreEatingSelection(Minecraft.getInstance());
        BaritoneSettingsGuard.restore();
        int craftingSteps = materialPlan == null ? 0 : materialPlan.craftingSteps().size();
        int unresolved = materialPlan == null ? 0 : materialPlan.unresolved().size();
        if (ClientConfig.builderAutoCraftEnabled && materialPlan != null && !materialPlan.craftingSteps().isEmpty()) {
            activeFeature = "Auto crafting";
            boolean started = AutoCraftController.start(materialPlan.craftingSteps());
            status = started ? AutoCraftController.getStatus() : "Could not start automatic crafting";
            return started;
        }

        activeFeature = "";
        status = "Raw gathering finished. " + craftingSteps + " crafting steps remain; " + unresolved + " items need another source.";
        return false;
    }

    public record SchematicPreview(boolean valid, String message, int width, int height, int length, long totalBlocks, List<MaterialRequirement> materials) {
    }

    /** Resumes a Builder process that paused while searching for usable materials or a placement route. */
    public static boolean resumeBuilding() {
        try {
            IBaritone baritone = primary();
            if (!baritone.getBuilderProcess().isActive() || !baritone.getBuilderProcess().isPaused()) {
                status = "Builder is not paused";
                return false;
            }

            baritone.getBuilderProcess().resume();
            status = "Resuming Builder";
            return true;
        } catch (RuntimeException exception) {
            status = "Could not resume Builder: " + message(exception);
            return false;
        }
    }

    /** Validates the Baritone format and volume before allowing a build to start. */
    private static String validateSchematicForBuild(File schematicFile) throws IOException {
        ISchematicFormat format = BaritoneAPI.getProvider().getSchematicSystem().getByFile(schematicFile).orElse(null);
        if (format == null) {
            return "Unsupported schematic format";
        }

        try (InputStream input = new FileInputStream(schematicFile)) {
            baritone.api.schematic.IStaticSchematic schematic = format.parse(input);
            int width = schematic.widthX();
            int height = schematic.heightY();
            int length = schematic.lengthZ();
            if (width <= 0 || height <= 0 || length <= 0) {
                return "Schematic has invalid dimensions";
            }

            long volume = (long) width * height * length;
            if (volume > MAX_SCHEMATIC_VOLUME) {
                return "Build limited to " + MAX_SCHEMATIC_VOLUME + " schematic blocks";
            }
        }

        return null;
    }

    /** Saves the current block position as the persistent origin for schematic builds. */
    public static boolean setBuilderOrigin(Minecraft minecraft) {
        if (!hasWorld(minecraft)) return false;
        BlockPos position = minecraft.player.blockPosition();
        ClientConfig.builderOriginX = position.getX();
        ClientConfig.builderOriginY = position.getY();
        ClientConfig.builderOriginZ = position.getZ();
        ClientConfig.builderOriginDimension = minecraft.level.dimension().toString();
        ClientConfig.builderOriginSet = true;
        ClientConfig.save();
        status = "Builder origin saved at " + position.getX() + ", " + position.getY() + ", " + position.getZ();
        return true;
    }

    /** Returns the saved build origin or indicates that the player position will be used. */
    public static String getBuilderOriginLabel(Minecraft minecraft) {
        if (!ClientConfig.builderOriginSet) return "Player position (not saved)";
        if (minecraft == null || minecraft.level == null
            || !ClientConfig.builderOriginDimension.equals(minecraft.level.dimension().toString())) return "Saved origin belongs to another dimension";
        return ClientConfig.builderOriginX + ", " + ClientConfig.builderOriginY + ", " + ClientConfig.builderOriginZ;
    }

    /** Cycles through Baritone-supported schematic rotations. */
    public static void cycleBuilderRotation() {
        List<String> rotations = List.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90");
        int index = rotations.indexOf(ClientConfig.builderRotation);
        ClientConfig.builderRotation = rotations.get((index + 1) % rotations.size());
        ClientConfig.save();
    }

    /** Starts building a supported Baritone schematic at the configured origin. */
    public static boolean startBuilding(Minecraft minecraft, String schematicPath) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        if (schematicPath == null || schematicPath.isBlank()) {
            status = "Enter a schematic file path";
            return false;
        }

        try {
            Path requestedPath = Path.of(schematicPath.trim());
            Path resolvedPath = requestedPath.isAbsolute()
                ? requestedPath.normalize()
                : getSchematicDirectory(minecraft).resolve(requestedPath).normalize();
            File schematic = resolvedPath.toFile();

            if (!schematic.isFile()) {
                status = "Schematic not found: " + schematic.getPath();
                return false;
            }

            String validationError = validateSchematicForBuild(schematic);
            if (validationError != null) {
                status = validationError;
                return false;
            }

            BlockPos origin = minecraft.player.blockPosition();
            if (ClientConfig.builderOriginSet) {
                if (!ClientConfig.builderOriginDimension.equals(minecraft.level.dimension().toString())) {
                    status = "Saved builder origin is in another dimension. Set the origin again here.";
                    return false;
                }
                origin = new BlockPos(ClientConfig.builderOriginX, ClientConfig.builderOriginY, ClientConfig.builderOriginZ);
            }

            prepareForFeatureStart();
            BaritoneSettingsGuard.applyBuilderProfile();
            IBaritone baritone = primary();
            boolean accepted = baritone.getBuilderProcess().build(schematic.getName(), schematic, origin);
            if (!accepted) {
                BaritoneSettingsGuard.restore();
                status = "Baritone could not load that schematic format";
                return false;
            }

            activeFeature = "Builder";
            status = "Building " + schematic.getName() + " (inventory access enabled)";
            return true;
        } catch (IOException exception) {
            BaritoneSettingsGuard.restore();
            status = "Could not read builder schematic: " + message(exception);
            return false;
        } catch (RuntimeException exception) {
            BaritoneSettingsGuard.restore();
            status = "Could not start builder: " + message(exception);
            return false;
        }
    }

    /** Saves the player's current position as a persistent Baritone user waypoint. */
    public static boolean saveCurrentWaypoint(Minecraft minecraft, String name) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        if (name == null || name.isBlank()) {
            status = "Enter a waypoint name";
            return false;
        }

        try {
            BlockPos position = minecraft.player.blockPosition();
            IWaypoint waypoint = new Waypoint(
                name.trim(),
                IWaypoint.Tag.USER,
                new BetterBlockPos(position.getX(), position.getY(), position.getZ())
            );
            IWorldData world = primary().getWorldProvider().getCurrentWorld();
            if (world == null) {
                status = "World waypoint storage is unavailable";
                return false;
            }
            world.getWaypoints().addWaypoint(waypoint);
            status = "Saved waypoint: " + waypoint.getName();
            return true;
        } catch (RuntimeException exception) {
            status = "Could not save waypoint: " + message(exception);
            return false;
        }
    }

    /** Deletes every saved waypoint with the supplied name and removes it from the saved route. */
    public static boolean deleteWaypoint(String name) {
        if (name == null || name.isBlank()) {
            status = "Enter the waypoint name to delete.";
            return false;
        }

        try {
            IWorldData world = primary().getWorldProvider().getCurrentWorld();
            if (world == null) {
                status = "World waypoint storage is unavailable.";
                return false;
            }

            String targetName = name.trim();
            List<IWaypoint> matches = world.getWaypoints().getAllWaypoints().stream()
                .filter(waypoint -> waypoint.getName().equalsIgnoreCase(targetName))
                .toList();
            if (matches.isEmpty()) {
                status = "Waypoint not found: " + targetName;
                return false;
            }

            for (IWaypoint waypoint : matches) {
                world.getWaypoints().removeWaypoint(waypoint);
            }

            List<String> route = new ArrayList<>(getSavedWaypointRoute());
            route.removeIf(value -> value.equalsIgnoreCase(targetName));
            ClientConfig.waypointRoute = String.join("\n", route);
            if ((activeWaypointRouteTarget != null && activeWaypointRouteTarget.getName().equalsIgnoreCase(targetName))
                || (activeWaypointTarget != null && activeWaypointTarget.getName().equalsIgnoreCase(targetName))) {
                stop();
            }
            ClientConfig.save();
            status = "Deleted " + matches.size() + " waypoint(s) named " + targetName + ".";
            return true;
        } catch (RuntimeException exception) {
            status = "Could not delete waypoint: " + message(exception);
            return false;
        }
    }

    /** Counts automatically generated death markers for the waypoint cleanup control. */
    public static int getDeathWaypointCount() {
        return getWaypoints().stream()
            .filter(BaritoneFeatureController::isDeathWaypoint)
            .mapToInt(waypoint -> 1)
            .sum();
    }

    /** Deletes all generated death markers without touching user-created waypoints. */
    public static int deleteDeathWaypoints() {
        try {
            IWorldData world = primary().getWorldProvider().getCurrentWorld();
            if (world == null) {
                status = "World waypoint storage is unavailable.";
                return 0;
            }

            List<IWaypoint> deathWaypoints = world.getWaypoints().getAllWaypoints().stream()
                .filter(BaritoneFeatureController::isDeathWaypoint)
                .toList();
            if (deathWaypoints.isEmpty()) {
                status = "No death waypoints to delete.";
                return 0;
            }

            for (IWaypoint waypoint : deathWaypoints) {
                world.getWaypoints().removeWaypoint(waypoint);
            }

            List<String> route = new ArrayList<>(getSavedWaypointRoute());
            route.removeIf(name -> deathWaypoints.stream().anyMatch(waypoint ->
                waypoint.getName().equalsIgnoreCase(name)));
            ClientConfig.waypointRoute = String.join("\n", route);

            if ((activeWaypointTarget != null && isDeathWaypoint(activeWaypointTarget))
                || (activeWaypointRouteTarget != null && isDeathWaypoint(activeWaypointRouteTarget))) {
                stop();
            }

            ClientConfig.save();
            status = "Deleted " + deathWaypoints.size() + " death waypoint(s).";
            return deathWaypoints.size();
        } catch (RuntimeException exception) {
            status = "Could not delete death waypoints: " + message(exception);
            return 0;
        }
    }

    private static boolean isDeathWaypoint(IWaypoint waypoint) {
        if (waypoint == null || waypoint.getName() == null) return false;
        String name = waypoint.getName().trim().toLowerCase(Locale.ROOT);
        return name.equals("death") || name.startsWith("death ") || name.startsWith("death[");
    }

    /** Starts pathing to a named saved waypoint. */
    public static boolean travelToWaypoint(String name) {
        if (name == null || name.isBlank()) {
            status = "Enter a waypoint name or X, Y, Z coordinates";
            return false;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (!hasWorld(minecraft)) {
            status = "Join a world before starting waypoint travel.";
            return false;
        }

        try {
            IWaypoint waypoint = resolveWaypointInput(name.trim());

            if (waypoint == null) {
                status = "Waypoint not found: " + name;
                return false;
            }

            prepareForFeatureStart();
            BaritoneSettingsGuard.applyNavigationProfile();
            if (ClientConfig.waypointUseHorseEnabled) tryMountNearbyHorse(minecraft);
            activeWaypointHorseTravel = minecraft.player.getVehicle() instanceof AbstractHorse;
            IBaritone baritone = primary();
            baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(waypoint.getLocation()));
            activeWaypointTarget = waypoint;
            activeFeature = "Waypoint travel";
            status = "Travelling to " + waypoint.getName();
            return true;
        } catch (RuntimeException exception) {
            BaritoneSettingsGuard.restore();
            status = "Could not travel to waypoint: " + message(exception);
            return false;
        }
    }

    public static List<IWaypoint> getWaypoints() {
        try {
            IWorldData world = primary().getWorldProvider().getCurrentWorld();
            if (world == null) {
                return List.of();
            }

            return world.getWaypoints().getAllWaypoints().stream()
                .sorted(Comparator.comparingLong(IWaypoint::getCreationTimestamp).reversed())
                .toList();
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    public static void tick(Minecraft minecraft) {
        if (isMountedHorseWaypointTravelActive()) return;

        if (ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()) {
            if (!activeFeature.isBlank() || materialGatherDumpResumePending
                || navigationDeathResumePending || materialGatherDeathResumePending) {
                stopAutoEating(minecraft);
                status = "Automation paused while survival protection handles nearby threats.";
            }
            return;
        }

        if (navigationDeathResumePending && minecraft != null && minecraft.player != null
            && minecraft.level != null && !DeathRecoveryController.isRunning()) {
            navigationDeathResumePending = false;
            try {
                switch (activeFeature) {
                    case "Waypoint travel", "Waypoint route", "Exploration", "Follow players", "Item pickup" ->
                        BaritoneSettingsGuard.applyNavigationProfile();
                    case "Excavation", "Tunnel", "Branch mining" ->
                        BaritoneSettingsGuard.applyExcavationProfile(!ClientConfig.miningPrecisionMode);
                    case "Builder" -> BaritoneSettingsGuard.applyBuilderProfile();
                    case "Auto crafting" -> {
                        BaritoneSettingsGuard.restore();
                        status = "Resuming automatic crafting after death";
                        return;
                    }
                    default -> {
                        BaritoneSettingsGuard.restore();
                        status = "Could not resume unsupported feature state after death: " + activeFeature;
                        activeFeature = "";
                        return;
                    }
                }

                IBaritone baritone = primary();
                switch (activeFeature) {
                    case "Waypoint travel" -> {
                        if (activeWaypointTarget != null) {
                            baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(activeWaypointTarget.getLocation()));
                            status = "Resuming waypoint travel to " + activeWaypointTarget.getName();
                        } else {
                            activeFeature = "";
                            status = "Waypoint travel could not resume because its saved target is unavailable.";
                        }
                    }
                    case "Waypoint route" -> {
                        if (!startNextWaypointInRoute()) {
                            activeFeature = "";
                        }
                    }
                    case "Exploration" -> {
                        BlockPos position = minecraft.player.blockPosition();
                        baritone.getExploreProcess().explore(position.getX(), position.getZ());
                        status = "Resuming exploration from " + position.getX() + ", " + position.getZ();
                    }
                    case "Follow players" -> {
                        baritone.getFollowProcess().follow(entity -> entity instanceof Player target && target != minecraft.player);
                        status = "Resuming player following";
                    }
                    case "Item pickup" -> {
                        baritone.getFollowProcess().pickup(ItemPickupFilterController::shouldPickup);
                        status = "Resuming dropped-item collection";
                    }
                    case "Excavation", "Tunnel", "Branch mining", "Builder" -> {
                        // These native feature processes retain their bounded objectives through death.
                        status = "Resuming " + activeFeature + " after death";
                    }
                    default -> {
                        status = "Could not resume unsupported feature state after death: " + activeFeature;
                        activeFeature = "";
                    }
                }
                if (activeFeature.isBlank()) BaritoneSettingsGuard.restore();
            } catch (RuntimeException exception) {
                status = "Could not resume " + activeFeature + " after death: " + message(exception);
                activeFeature = "";
                BaritoneSettingsGuard.restore();
            }
            return;
        }

        if (materialGatherDeathResumePending && minecraft != null && minecraft.player != null
            && minecraft.level != null && !DeathRecoveryController.isRunning()) {
            materialGatherDeathResumePending = false;
            if (activeFeature.equals("Material gathering")) {
                status = "Resuming material gathering after death";
                startNextMaterialGatherTask(minecraft);
                return;
            }
        }

        if (InventoryDumpController.isRunning() || InventorySellController.isRunning()) {
            return;
        }
        if (materialGatherSpacePausePending) {
            Item gatherItem = materialGatherIndex >= 0 && materialGatherIndex < materialGatherTasks.size()
                ? materialGatherTasks.get(materialGatherIndex).item()
                : null;
            if (minecraft != null && minecraft.player != null && minecraft.gui.screen() == null
                && gatherItem != null && hasInventorySpace(minecraft, gatherItem)) {
                materialGatherSpacePausePending = false;
                resumeMaterialGatherAfterDump(minecraft);
            } else {
                status = "Builder gathering paused: waiting for a usable inventory slot or dump chest.";
            }
            return;
        }
        if (materialGatherDumpResumePending) {
            resumeMaterialGatherAfterDump(minecraft);
            return;
        }
        if (activeFeature.isBlank()) {
            if (!autoEatPauseRequested && (minecraft.player == null || !minecraft.player.isUsingItem())) {
                restoreEatingSelection(minecraft);
            }
            return;
        }

        try {
            // Builder delegates block removal to MineProcess. Keep both mining and
            // placement permissions active while preserving the profile's protected-block lists.
            switch (activeFeature) {
                case "Builder" -> BaritoneSettingsGuard.ensureBuilderPermissions();
                case "Excavation", "Tunnel", "Branch mining" ->
                    BaritoneSettingsGuard.ensureExcavationPermissions();
                case "Material gathering" -> BaritoneSettingsGuard.ensureMiningPermissions();
                default -> {
                }
            }

            IBaritone baritone = primary();
            if (SurvivalController.isCriticalHealthMode()) stopAutoEating(minecraft);
            else updateAutoEating(minecraft, baritone);
            if (activeFeature.equals("Exploration")) {
                ensureExplorationVehicleProcess(baritone);
                if (minecraft.player == null || explorationOrigin == null) {
                    baritone.getExploreProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    explorationOrigin = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Exploration stopped: player or origin unavailable.";
                    return;
                }
                double radius = ClientConfig.explorationRadius;
                double deltaX = minecraft.player.getX() - explorationOrigin.getX() - 0.5;
                double deltaZ = minecraft.player.getZ() - explorationOrigin.getZ() - 0.5;
                if (deltaX * deltaX + deltaZ * deltaZ >= radius * radius) {
                    baritone.getExploreProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    explorationOrigin = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Exploration radius reached (" + ClientConfig.explorationRadius + " blocks).";
                    return;
                }
            }
            if (activeFeature.equals("Waypoint route")) {
                if (minecraft.player == null || activeWaypointRouteTarget == null) {
                    baritone.getPathingBehavior().cancelEverything();
                    activeWaypointRoute = List.of();
                    activeWaypointRouteTarget = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Waypoint route stopped: player or target unavailable.";
                    return;
                }
                if (baritone.getCustomGoalProcess().isActive()) return;
                double distance = minecraft.player.blockPosition().distSqr(activeWaypointRouteTarget.getLocation());
                if (distance > 9.0) {
                    String missedWaypoint = activeWaypointRouteTarget.getName();
                    activeWaypointRoute = List.of();
                    activeWaypointRouteTarget = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Route stopped before reaching " + missedWaypoint + ".";
                    return;
                }
                activeWaypointRouteIndex++;
                if (activeWaypointRouteIndex >= activeWaypointRoute.size()) {
                    activeWaypointRoute = List.of();
                    activeWaypointRouteTarget = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Waypoint route completed.";
                    return;
                }
                if (!startNextWaypointInRoute()) {
                    activeWaypointRoute = List.of();
                    activeWaypointRouteTarget = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                }
                return;
            }
            if (activeFeature.equals("Auto crafting")) {
                AutoCraftController.tick(minecraft);
                if (!AutoCraftController.isRunning()) {
                    activeFeature = "";
                    status = AutoCraftController.getStatus();
                }
                return;
            }

            if (activeFeature.equals("Material gathering")) {
                Item gatherItem = materialGatherIndex >= 0 && materialGatherIndex < materialGatherTasks.size()
                    ? materialGatherTasks.get(materialGatherIndex).item()
                    : null;
                if (minecraft.player == null) {
                    baritone.getMineProcess().cancel();
                    baritone.getPathingBehavior().cancelEverything();
                    materialGatherTasks = List.of();
                    materialGatherIndex = 0;
                    activeFeature = "";
                    autoEatPauseRequested = false;
                    restoreEatingSelection(minecraft);
                    BaritoneSettingsGuard.restore();
                    status = "Gathering stopped because the player is unavailable.";
                    return;
                }

                if (minecraft.gui.screen() == null && gatherItem != null && !hasInventorySpace(minecraft, gatherItem)
                    && !autoEatPauseRequested && !minecraft.player.isUsingItem()) {
                    pauseMaterialGatherForInventorySpace(minecraft);
                    if (ClientConfig.miningAutoDropJunkEnabled
                        && InventorySellController.start(minecraft, "Builder gathering", ClientConfig.miningTrashItemIds)) {
                        status = InventorySellController.getStatus();
                        return;
                    }

                    int droppedStacks = GatheringInventoryCleanup.dropConfiguredTrash(
                        minecraft,
                        ClientConfig.miningAutoDropJunkEnabled,
                        ClientConfig.miningTrashItemIds
                    );
                    if (droppedStacks > 0 && hasInventorySpace(minecraft, gatherItem)) {
                        materialGatherSpacePausePending = false;
                        resumeMaterialGatherAfterDump(minecraft);
                        status = "Builder gathering cleared " + droppedStacks + " configured junk stack(s); continuing.";
                        return;
                    }

                    status = "Builder gathering paused: waiting for sell, storage, or a free slot.";
                    return;
                }

                if (baritone.getMineProcess().isActive()) {
                    if (materialGatherIndex < materialGatherTasks.size()) {
                        MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
                        int currentCount = countMatchingItems(minecraft, materialGatherLookup);
                        int gatheredCount = materialGatheredBeforeDump + Math.max(0, currentCount - materialGatherStartingCount);
                        status = "Gathering " + task.name() + " (" + (materialGatherIndex + 1) + "/"
                            + materialGatherTasks.size() + "): " + gatheredCount + "/" + task.quantity() + " items";
                    }
                    return;
                }

                if (materialGatherIndex >= 0 && materialGatherIndex < materialGatherTasks.size()) {
                    MaterialGatherTask finishedTask = materialGatherTasks.get(materialGatherIndex);
                    int currentCount = countMatchingItems(minecraft, materialGatherLookup);
                    if (currentCount < materialGatherTargetCount) {
                        int targetCount = materialGatherTargetCount;
                        materialGatherTasks = List.of();
                        materialGatherIndex = 0;
                        materialGatherTargetCount = 0;
                        materialGatherLookup = null;
                        activeFeature = "";
                        stopAutoEating(minecraft);
                        BaritoneSettingsGuard.restore();
                        status = "Gathering " + finishedTask.name() + " stopped early: " + currentCount + "/"
                            + targetCount + " items. Check target access, drops, and pathing.";
                        return;
                    }
                }

                materialGatherIndex++;
                startNextMaterialGatherTask(minecraft);
                return;
            }

            if (activeFeature.equals("Excavation")) {
                if (minecraft.player == null || minecraft.level == null
                    || excavationDimension == null
                    || !excavationDimension.equals(minecraft.level.dimension().toString())
                    || countEmptyInventorySlots(minecraft) < 2) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = minecraft.player == null || minecraft.level == null
                        ? "Excavation stopped: player or world unavailable."
                        : excavationDimension == null || !excavationDimension.equals(minecraft.level.dimension().toString())
                            ? "Excavation stopped: dimension changed. Set both corners again."
                            : "Excavation stopped: fewer than two empty inventory slots remain.";
                    return;
                }
                if (shouldCheckBoundedRegionSafety()) {
                    String safetyIssue = getRegionSafetyIssue(minecraft, excavationCornerA, excavationCornerB, true);
                    if (safetyIssue != null) {
                        baritone.getBuilderProcess().onLostControl();
                        baritone.getPathingBehavior().cancelEverything();
                        activeFeature = "";
                        BaritoneSettingsGuard.restore();
                        status = "Excavation stopped: " + safetyIssue;
                        return;
                    }
                }
                if (baritone.getBuilderProcess().isPaused()) {
                    status = "Excavation paused. Check claim permissions, inventory, and pathing.";
                    return;
                }
                if (baritone.getBuilderProcess().isActive()) {
                    status = "Excavating selected region";
                    return;
                }
                activeFeature = "";
                BaritoneSettingsGuard.restore();
                status = "Excavation finished";
                return;
            }

            if (activeFeature.equals("Tunnel")) {
                if (minecraft.player == null) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Tunnel stopped: player unavailable.";
                    return;
                }
                if (countEmptyInventorySlots(minecraft) < 2) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Tunnel stopped: fewer than two empty inventory slots remain.";
                    return;
                }
                if (tunnelRegion == null || boundedMiningDimension == null
                    || !boundedMiningDimension.equals(minecraft.level.dimension().toString())
                    || (shouldCheckBoundedRegionSafety()
                        && getRegionSafetyIssue(minecraft, tunnelRegion.first(), tunnelRegion.second(), false) != null)) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    tunnelRegion = null;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Tunnel stopped because its selected region is no longer safe or loaded.";
                    return;
                }
                if (baritone.getBuilderProcess().isPaused()) {
                    status = "Tunnel paused. Check block permissions, inventory, and pathing.";
                    return;
                }
                if (baritone.getBuilderProcess().isActive()) {
                    status = "Tunnel in progress";
                    return;
                }
                activeFeature = "";
                BaritoneSettingsGuard.restore();
                status = "Tunnel finished";
                return;
            }

            if (activeFeature.equals("Branch mining")) {
                if (minecraft.player == null) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    branchMiningRegions = List.of();
                    branchMiningIndex = 0;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Branch mining stopped: player unavailable.";
                    return;
                }
                if (countEmptyInventorySlots(minecraft) < 2) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    branchMiningRegions = List.of();
                    branchMiningIndex = 0;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Branch mining stopped: fewer than two empty inventory slots remain.";
                    return;
                }
                if (branchMiningIndex < 0 || branchMiningIndex >= branchMiningRegions.size()
                    || boundedMiningDimension == null
                    || !boundedMiningDimension.equals(minecraft.level.dimension().toString())
                    || (shouldCheckBoundedRegionSafety()
                        && getRegionSafetyIssue(minecraft, branchMiningRegions.get(branchMiningIndex).first(),
                            branchMiningRegions.get(branchMiningIndex).second(), false) != null)) {
                    baritone.getBuilderProcess().onLostControl();
                    baritone.getPathingBehavior().cancelEverything();
                    branchMiningRegions = List.of();
                    branchMiningIndex = 0;
                    activeFeature = "";
                    BaritoneSettingsGuard.restore();
                    status = "Branch mining stopped because its current lane is no longer safe or loaded.";
                    return;
                }
                if (baritone.getBuilderProcess().isPaused()) {
                    status = "Branch segment " + (branchMiningIndex + 1) + "/" + branchMiningRegions.size()
                        + " paused. Check block permissions and pathing.";
                    return;
                }
                if (baritone.getBuilderProcess().isActive()) {
                    status = "Branch mining segment " + (branchMiningIndex + 1) + "/" + branchMiningRegions.size();
                    return;
                }
                branchMiningIndex++;
                if (branchMiningIndex < branchMiningRegions.size()) {
                    if (!startNextBranchMiningLane()) {
                        baritone.getPathingBehavior().cancelEverything();
                        branchMiningRegions = List.of();
                        branchMiningIndex = 0;
                        activeFeature = "";
                        BaritoneSettingsGuard.restore();
                        status = "Branch mining stopped: Baritone could not start the next lane.";
                        return;
                    }
                    status = "Branch mining segment " + (branchMiningIndex + 1) + "/" + branchMiningRegions.size();
                    return;
                }
                branchMiningRegions = List.of();
                branchMiningIndex = 0;
                activeFeature = "";
                BaritoneSettingsGuard.restore();
                status = "Branch mining finished";
                return;
            }

            if (activeFeature.equals("Builder")) {
                if (baritone.getBuilderProcess().isPaused()) {
                    status = "Builder paused. Check missing blocks, inventory space, and placement permissions.";
                    return;
                }

                if (baritone.getBuilderProcess().isActive()) {
                    status = "Building schematic";
                    return;
                }

                activeFeature = "";
                BaritoneSettingsGuard.restore();
                status = "Builder finished";
                return;
            }

            boolean active = switch (activeFeature) {
                case "Exploration" -> baritone.getExploreProcess().isActive();
                case "Waypoint travel" -> baritone.getCustomGoalProcess().isActive();
                case "Follow players", "Item pickup" -> baritone.getFollowProcess().isActive();
                default -> false;
            };

            if (!active) {
                baritone.getPathingBehavior().cancelEverything();
                activeFeature = "";
                BaritoneSettingsGuard.restore();
                status = "Task finished";
            }
        } catch (RuntimeException exception) {
            try {
                IBaritone baritone = primary();
                baritone.getMineProcess().cancel();
                baritone.getFarmProcess().onLostControl();
                baritone.getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Ignore cleanup failures while handling a Baritone task failure.
            }
            activeFeature = "";
            materialGatherTasks = List.of();
            materialGatherIndex = 0;
            materialGatherTargetCount = 0;
            materialGatherLookup = null;
            autoEatPauseRequested = false;
            restoreEatingSelection(minecraft);
            BaritoneSettingsGuard.restore();
            status = "Baritone task stopped: " + message(exception);
        }
    }

    /** Pauses Builder material mining while waiting for matching inventory space. */
    private static void pauseMaterialGatherForInventorySpace(Minecraft minecraft) {
        if (materialGatherSpacePausePending || minecraft == null || minecraft.player == null
            || materialGatherLookup == null) {
            return;
        }

        int currentCount = countMatchingItems(minecraft, materialGatherLookup);
        materialGatheredBeforeDump += Math.max(0, currentCount - materialGatherStartingCount);
        materialGatherStartingCount = currentCount;
        primary().getMineProcess().cancel();
        materialGatherSpacePausePending = true;
    }

    /** Captures material-gather quota progress before Baritone loses control to the dump process. */
    public static void pauseForInventoryDump(Minecraft minecraft) {
        if (!activeFeature.equals("Material gathering")
            || minecraft == null || minecraft.player == null || materialGatherLookup == null
            || materialGatherIndex >= materialGatherTasks.size()) {
            return;
        }
        if (materialGatherDumpResumePending) {
            materialGatherSpacePausePending = false;
            return;
        }
        int currentCount = countMatchingItems(minecraft, materialGatherLookup);
        materialGatheredBeforeDump += Math.max(0, currentCount - materialGatherStartingCount);
        materialGatherStartingCount = currentCount;

        // Material gathering uses MineProcess too. Cancel it before a temporary
        // navigation profile disables breaking for the inventory/sale trip.
        primary().getMineProcess().cancel();
        materialGatherSpacePausePending = false;
        materialGatherDumpResumePending = true;
    }

    private static void resumeMaterialGatherAfterDump(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || materialGatherLookup == null
            || materialGatherIndex >= materialGatherTasks.size()) {
            materialGatherDumpResumePending = false;
            materialGatherSpacePausePending = false;
            stop();
            status = "Material gathering stopped because its task state was unavailable after inventory dump.";
            return;
        }
        try {
            MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
            int currentCount = countMatchingItems(minecraft, materialGatherLookup);
            int remaining = Math.max(0, task.quantity() - materialGatheredBeforeDump);
            materialGatherStartingCount = currentCount;
            materialGatherTargetCount = currentCount + remaining;
            applyMaterialGatherSettings();
            primary().getMineProcess().mine(materialGatherTargetCount, materialGatherLookup);
            if (!primary().getMineProcess().isActive()) {
                throw new IllegalStateException("Baritone rejected the resumed material mining task.");
            }
            materialGatherDumpResumePending = false;
            materialGatherSpacePausePending = false;
            status = "Resumed gathering " + task.name() + " (" + materialGatheredBeforeDump + "/"
                + task.quantity() + " items collected).";
        } catch (RuntimeException exception) {
            materialGatherDumpResumePending = false;
            materialGatherSpacePausePending = false;
            stop();
            status = "Could not resume material gathering after inventory dump: " + message(exception);
        }
    }

    /** Releases temporary eating input while retaining the active Baritone objective through death. */
    public static void suspendForDeath() {
        if (activeFeature.isBlank()) {
            return;
        }

        releaseMountedHorseTravel();
        mountedExplorationGoal = null;
        if (!activeFeature.equals("Material gathering")) {
            navigationDeathResumePending = true;
        }

        if (activeFeature.equals("Material gathering") && materialGatherLookup != null
            && materialGatherIndex >= 0 && materialGatherIndex < materialGatherTasks.size()) {
            MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
            int currentCount = countMatchingItems(Minecraft.getInstance(), materialGatherLookup);
            int remaining = Math.max(0, materialGatherTargetCount - currentCount);
            List<MaterialGatherTask> updatedTasks = new ArrayList<>(materialGatherTasks);
            updatedTasks.set(materialGatherIndex, new MaterialGatherTask(task.name(), task.item(), task.targets(), remaining));
            materialGatherTasks = List.copyOf(updatedTasks);
            materialGatherDeathResumePending = true;
        }

        stopAutoEating(Minecraft.getInstance());
        // Keep native Baritone processes active. They retain their objective while the
        // player is dead; material gathering is explicitly reissued after recovery.
        status = activeFeature + " waiting for respawn; retaining its objective";
    }

    public static void stop() {
        InventorySellController.stop(Minecraft.getInstance());
        materialGatherDeathResumePending = false;
        navigationDeathResumePending = false;
        InventoryDumpController.stop();
        try {
            IBaritone baritone = primary();
            baritone.getMineProcess().cancel();
            baritone.getFarmProcess().onLostControl();
            baritone.getExploreProcess().onLostControl();
            baritone.getBuilderProcess().onLostControl();
            baritone.getFollowProcess().cancel();
            baritone.getCustomGoalProcess().onLostControl();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized during world shutdown.
        }

        activeFeature = "";
        branchMiningRegions = List.of();
        branchMiningIndex = 0;
        tunnelRegion = null;
        boundedMiningDimension = null;
        boundedSafetyCheckTicks = 0;
        explorationOrigin = null;
        mountedExplorationGoal = null;
        activeWaypointRoute = List.of();
        activeWaypointRouteIndex = 0;
        activeWaypointRouteTarget = null;
        activeWaypointTarget = null;
        activeWaypointHorseTravel = false;
        materialGatherTasks = List.of();
        materialGatherIndex = 0;
        materialGatherTargetCount = 0;
        materialGatherLookup = null;
        materialGatherStartingCount = 0;
        materialGatheredBeforeDump = 0;
        materialGatherDumpResumePending = false;
        materialGatherSpacePausePending = false;
        stopAutoEating(Minecraft.getInstance());
        AutoCraftController.stop();
        BaritoneSettingsGuard.restore();
        status = "Stopped";
    }

    private static boolean hasInventorySpace(Minecraft minecraft, Item targetItem) {
        if (minecraft.player == null || targetItem == null) {
            return false;
        }

        net.minecraft.world.entity.player.Inventory inventory = minecraft.player.getInventory();
        int inventorySlots = Math.min(36, inventory.getContainerSize());
        for (int slot = 0; slot < inventorySlots; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || (stack.getItem() == targetItem && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }

        return false;
    }

    /**
     * Releases a Baritone-held block break before an automated food-use action.
     * Vanilla's destroy controller must receive an abort or its crack animation and sound can linger.
     */
    public static void releaseMiningBreakInput(Minecraft minecraft) {
        if (minecraft == null || minecraft.gameMode == null) return;

        try {
            IBaritone baritone = primary();
            if (!baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT)) return;

            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
            minecraft.gameMode.stopDestroyBlock();
        } catch (RuntimeException ignored) {
            // A world transition can invalidate Baritone or the game mode during cleanup.
        }
    }

    /** Keeps food and manual item use from being interrupted during any Baritone gathering task. */
    public static void tickAutoEatingForGathering(Minecraft minecraft) {
        try {
            if (AutoClutchController.isClutchPending()
                || SurvivalController.isAutoEatingActive()) {
                stopAutoEating(minecraft);
                return;
            }
            if (minecraft.player == null || minecraft.level == null) {
                autoEatPauseRequested = false;
                restoreEatingSelection(minecraft);
                return;
            }

            updateAutoEating(minecraft, primary());
        } catch (RuntimeException exception) {
            autoEatPauseRequested = false;
            restoreEatingSelection(minecraft);
            status = "Auto-eat error: " + message(exception);
        }
    }

    /** Returns whether an active Baritone feature owns automated food selection and use. */
    public static boolean managesAutoEatingForActiveFeature() {
        return !activeFeature.isBlank() && ClientConfig.builderAutoEatEnabled;
    }

    /** Returns whether gathering auto-eat or manual-use protection owns Baritone's pause process. */
    public static boolean isAutoEatingActive() {
        return autoEatPauseRequested
            || autoEatWantsFood
            || originalEatingSelectedSlot >= 0
            || swappedFoodInventorySlot >= 9
            || eatingItemStarted;
    }

    /** Releases the temporary auto-eat pause when another gathering controller stops. */
    public static void stopAutoEating(Minecraft minecraft) {
        autoEatPauseRequested = false;
        autoEatWantsFood = false;
        autoEatRetryTicks = 0;
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player != null && eatingItemStarted && player.isUsingItem()
            && player.getUsedItemHand() == eatingHand) {
            player.stopUsingItem();
        }
        eatingItemStarted = false;
        eatingFoodStartCount = -1;
        restoreEatingSelection(minecraft);
    }

    private static void updateAutoEating(Minecraft minecraft, IBaritone baritone) {
        if (minecraft.player == null) {
            autoEatPauseRequested = false;
            autoEatWantsFood = false;
            restoreEatingSelection(minecraft);
            return;
        }

        if (!ClientConfig.builderAutoEatEnabled) {
            autoEatPauseRequested = minecraft.player.isUsingItem()
                && !SurvivalController.isAutoEatingActive();
            autoEatWantsFood = false;
            if (autoEatPauseRequested) {
                ensureGatherSafetyProcess(baritone);
            } else {
                restoreEatingSelection(minecraft);
            }
            return;
        }

        if (autoEatRetryTicks > 0) {
            autoEatRetryTicks--;
        }

        LocalPlayer player = minecraft.player;
        if (player.isUsingItem()) {
            ensureGatherSafetyProcess(baritone);
            autoEatPauseRequested = true;
            return;
        }

        if (!autoEatWantsFood && (originalEatingSelectedSlot >= 0 || swappedFoodInventorySlot >= 9)) {
            restoreEatingSelection(minecraft);
        }

        // Finish the current block break before changing the held item to food.
        if (minecraft.options.keyAttack.isDown()) {
            autoEatWantsFood = false;
            autoEatPauseRequested = false;
            return;
        }

        int foodTarget = getGatherFoodTarget(player);
        if (player.getFoodData().getFoodLevel() < foodTarget
            && player.canEat(false)
            && autoEatRetryTicks == 0) {
            ensureGatherSafetyProcess(baritone);
            autoEatWantsFood = true;
            autoEatPauseRequested = true;
        } else if (player.getFoodData().getFoodLevel() >= foodTarget) {
            autoEatWantsFood = false;
            autoEatPauseRequested = false;
            restoreEatingSelection(minecraft);
        }
    }

    private static void ensureGatherSafetyProcess(IBaritone baritone) {
        if (registeredGatherSafetyBaritone == baritone && gatherSafetyProcess != null) {
            return;
        }

        registeredGatherSafetyBaritone = baritone;
        gatherSafetyProcess = new GatherSafetyProcess();
        baritone.getPathingControlManager().registerProcess(gatherSafetyProcess);
    }

    private static boolean tryStartEating(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.gameMode == null || !player.canEat(false)) return false;

        rebindEatingSwap(player);
        ItemStack currentFood = getCurrentEatingFood(player);
        if (!selectedEatingFoodSnapshot.isEmpty()) {
            if (!matchesEatingFoodSnapshot(currentFood)) {
                restoreEatingSelection(minecraft);
                return false;
            }
            if (isFood(currentFood)) return useCurrentFood(minecraft, player);
        }

        if (originalEatingSelectedSlot >= 0 || swappedFoodInventorySlot >= 9) {
            restoreEatingSelection(minecraft);
        }

        int foodDeficit = Math.max(1, getGatherFoodTarget(player) - player.getFoodData().getFoodLevel());
        int offhandScore = getFoodScore(player.getOffhandItem(), foodDeficit);
        int hotbarSlot = findBestFoodSlot(player, 0, 9, foodDeficit);
        int inventorySlot = findBestFoodSlot(player, 9, 36, foodDeficit);
        int hotbarScore = hotbarSlot >= 0 ? getFoodScore(player.getInventory().getItem(hotbarSlot), foodDeficit) : -1;
        int inventoryScore = inventorySlot >= 9 ? getFoodScore(player.getInventory().getItem(inventorySlot), foodDeficit) : -1;

        eatingItemsConsumed = 0;
        if (offhandScore >= hotbarScore && offhandScore >= inventoryScore) {
            if (offhandScore < 0) return false;
            eatingHand = InteractionHand.OFF_HAND;
        } else if (hotbarScore >= inventoryScore) {
            if (hotbarSlot < 0) return false;
            originalEatingSelectedSlot = player.getInventory().getSelectedSlot();
            swappedFoodHotbarSlot = hotbarSlot;
            player.getInventory().setSelectedSlot(hotbarSlot);
            eatingHand = InteractionHand.MAIN_HAND;
        } else {
            if (inventorySlot < 9 || minecraft.gui.screen() != null
                || player.containerMenu != player.inventoryMenu) return false;

            int selectedSlot = player.getInventory().getSelectedSlot();
            int temporaryHotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "gathering-auto-eat");
            if (temporaryHotbarSlot < 0) {
                status = "Gathering auto-eat skipped: no empty hotbar slot is available; existing hotbar items were preserved.";
                return false;
            }

            originalEatingSelectedSlot = selectedSlot;
            swappedFoodInventorySlot = inventorySlot;
            swappedFoodHotbarSlot = temporaryHotbarSlot;
            displacedEatingHotbarItem = player.getInventory().getItem(temporaryHotbarSlot).copy();
            selectedEatingFoodSnapshot = player.getInventory().getItem(inventorySlot).copy();
            eatingSwapOwner = PlayerIdentitySnapshot.capture(player);
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                inventorySlot,
                temporaryHotbarSlot,
                ContainerInput.SWAP,
                player
            );
            player.getInventory().setSelectedSlot(temporaryHotbarSlot);
            eatingSwapPendingTicks = 1;
            eatingSwapWaitTicks = 0;
            eatingHand = InteractionHand.MAIN_HAND;
            eatingFoodStartCount = selectedEatingFoodSnapshot.getCount();
            status = "Waiting for the server to confirm the food swap.";
            return true;
        }

        selectedEatingFoodSnapshot = getCurrentEatingFood(player).copy();
        if (!isFood(selectedEatingFoodSnapshot)) {
            restoreEatingSelection(minecraft);
            return false;
        }

        eatingFoodStartCount = selectedEatingFoodSnapshot.getCount();
        if (useCurrentFood(minecraft, player)) return true;

        restoreEatingSelection(minecraft);
        return false;
    }

    private static boolean useCurrentFood(Minecraft minecraft, LocalPlayer player) {
        ItemStack food = getCurrentEatingFood(player);
        if (minecraft.gameMode == null || !isFood(food) || player.isUsingItem()) return false;

        releaseMiningBreakInput(minecraft);
        InteractionResult result = minecraft.gameMode.useItem(player, eatingHand);
        if (!result.consumesAction()) return false;

        eatingFoodStartCount = food.getCount();
        eatingItemStarted = true;
        status = "Eating before continuing material gathering";
        return true;
    }

    private static int getGatherFoodTarget(LocalPlayer player) {
        return player.getHealth() < player.getMaxHealth()
            ? HEALING_FOOD_THRESHOLD
            : ClientConfig.autoEatStartHunger;
    }

    private static int getFoodScore(ItemStack stack, int foodDeficit) {
        if (!isFood(stack)) return -1;
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null) return -1;

        int nutrition = food.nutrition();
        int saturationScore = Math.round(food.saturation() * 100.0F);
        return nutrition >= foodDeficit
            ? 1_000_000 - (nutrition - foodDeficit) * 10_000 + saturationScore
            : nutrition * 10_000 + saturationScore;
    }

    private static int findBestFoodSlot(LocalPlayer player, int startSlot, int endSlot, int foodDeficit) {
        int bestSlot = -1;
        int bestScore = -1;
        for (int slot = startSlot; slot < endSlot; slot++) {
            int score = getFoodScore(player.getInventory().getItem(slot), foodDeficit);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    private static ItemStack getCurrentEatingFood(LocalPlayer player) {
        return eatingHand == InteractionHand.OFF_HAND
            ? player.getOffhandItem()
            : player.getMainHandItem();
    }

    private static void recordEatingConsumption(LocalPlayer player) {
        if (eatingFoodStartCount < 0) return;
        ItemStack current = getCurrentEatingFood(player);
        int remaining = current.isEmpty() ? 0 : current.getCount();
        if (remaining < eatingFoodStartCount) {
            eatingItemsConsumed += eatingFoodStartCount - remaining;
            eatingFoodStartCount = remaining;
        }
    }

    private static boolean isFood(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.FOOD) || !stack.has(DataComponents.CONSUMABLE)) return false;
        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return !UNSAFE_GATHER_FOOD_IDS.contains(itemPath);
    }

    private static boolean matchesEatingFoodSnapshot(ItemStack current) {
        if (selectedEatingFoodSnapshot.isEmpty()) return false;
        if (current.isEmpty()) return eatingItemsConsumed >= selectedEatingFoodSnapshot.getCount();
        if (!ItemStack.isSameItemSameComponents(current, selectedEatingFoodSnapshot)) return false;
        int expectedCount = Math.max(0, selectedEatingFoodSnapshot.getCount() - eatingItemsConsumed);
        return current.getCount() == expectedCount || current.getCount() == expectedCount - 1;
    }

    private static void rebindEatingSwap(LocalPlayer player) {
        if (player == null || swappedFoodInventorySlot < 9 || eatingSwapOwner != null && eatingSwapOwner.matches(player)) return;
        boolean slotsValid = swappedFoodInventorySlot < player.getInventory().getContainerSize()
            && swappedFoodHotbarSlot >= 0 && swappedFoodHotbarSlot < 9
            && ItemStackSnapshotMatcher.matches(player.getInventory().getItem(swappedFoodInventorySlot), displacedEatingHotbarItem);
        ItemStack hotbarFood = slotsValid ? player.getInventory().getItem(swappedFoodHotbarSlot) : ItemStack.EMPTY;
        if (slotsValid && matchesEatingFoodSnapshot(hotbarFood)) {
            eatingSwapOwner = PlayerIdentitySnapshot.capture(player);
        } else {
            status = "Gathering food swap changed during reconnect; leaving the current inventory untouched.";
            clearEatingSelectionState();
        }
    }

    private static void restoreEatingSelection(Minecraft minecraft) {
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player == null) {
            if (swappedFoodInventorySlot >= 9) return;
            clearEatingSelectionState();
            return;
        }
        if (player.isUsingItem() || minecraft.gui.screen() != null) return;

        rebindEatingSwap(player);
        boolean inventoryRestored = true;
        if (swappedFoodInventorySlot >= 9) {
            if (minecraft.gameMode == null || player.containerMenu != player.inventoryMenu) return;
            ItemStack currentSource = player.getInventory().getItem(swappedFoodInventorySlot);
            ItemStack currentHotbar = player.getInventory().getItem(swappedFoodHotbarSlot);
            if (ItemStackSnapshotMatcher.matches(currentSource, displacedEatingHotbarItem)
                && matchesEatingFoodSnapshot(currentHotbar)) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    swappedFoodInventorySlot,
                    swappedFoodHotbarSlot,
                    ContainerInput.SWAP,
                    player
                );
            } else {
                inventoryRestored = false;
                status = "Gathering food inventory slot changed; preserving the current inventory layout.";
            }
        }

        if (inventoryRestored && originalEatingSelectedSlot >= 0 && swappedFoodHotbarSlot >= 0
            && player.getInventory().getSelectedSlot() == swappedFoodHotbarSlot) {
            player.getInventory().setSelectedSlot(originalEatingSelectedSlot);
        }
        clearEatingSelectionState();
    }

    private static void clearEatingSelectionState() {
        HotbarSlotPolicy.release("gathering-auto-eat");
        originalEatingSelectedSlot = -1;
        swappedFoodInventorySlot = -1;
        swappedFoodHotbarSlot = -1;
        displacedEatingHotbarItem = ItemStack.EMPTY;
        selectedEatingFoodSnapshot = ItemStack.EMPTY;
        eatingSwapOwner = null;
        eatingHand = InteractionHand.MAIN_HAND;
        eatingFoodStartCount = -1;
        eatingItemsConsumed = 0;
        eatingItemStarted = false;
        eatingSwapPendingTicks = 0;
        eatingSwapWaitTicks = 0;
    }

    private static final class GatherSafetyProcess implements IBaritoneProcess {
        @Override
        public boolean isActive() {
            return autoEatPauseRequested;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            if (player == null || minecraft.gameMode == null) {
                autoEatPauseRequested = false;
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (player.isUsingItem()) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (!autoEatWantsFood) {
                autoEatPauseRequested = false;
                restoreEatingSelection(minecraft);
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (eatingSwapPendingTicks > 0) {
                eatingSwapPendingTicks--;
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (!selectedEatingFoodSnapshot.isEmpty() && !eatingItemStarted) {
                if (!matchesEatingFoodSnapshot(getCurrentEatingFood(player))) {
                    if (++eatingSwapWaitTicks < EATING_SWAP_CONFIRM_TICKS) {
                        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                    }
                    restoreEatingSelection(minecraft);
                    autoEatWantsFood = false;
                    autoEatPauseRequested = false;
                    autoEatRetryTicks = AUTO_EAT_RETRY_TICKS;
                    status = "Server did not confirm the food swap; exploration will continue without changing food again.";
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }

                if (useCurrentFood(minecraft, player)) {
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
                if (++eatingSwapWaitTicks < EATING_SWAP_CONFIRM_TICKS) {
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
                restoreEatingSelection(minecraft);
                autoEatWantsFood = false;
                autoEatPauseRequested = false;
                autoEatRetryTicks = AUTO_EAT_RETRY_TICKS;
                status = "Food use was not accepted by the server; exploration will continue.";
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (eatingItemStarted) {
                recordEatingConsumption(player);
                eatingItemStarted = false;

                // Return control to the active gathering process between servings.
                autoEatWantsFood = false;
                autoEatPauseRequested = false;
                autoEatRetryTicks = EATING_AUTOMATION_RESUME_TICKS;
                restoreEatingSelection(minecraft);
                status = activeFeature.isBlank()
                    ? "Finished eating; resuming automation."
                    : "Finished eating; resuming " + activeFeature + ".";
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (player.getFoodData().getFoodLevel() >= getGatherFoodTarget(player) || !player.canEat(false)) {
                autoEatWantsFood = false;
                autoEatPauseRequested = false;
                restoreEatingSelection(minecraft);
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (isSafeToCancel && !eatingItemStarted && autoEatRetryTicks == 0 && !tryStartEating(minecraft, player)) {
                autoEatWantsFood = false;
                autoEatPauseRequested = false;
                autoEatRetryTicks = AUTO_EAT_RETRY_TICKS;
                restoreEatingSelection(minecraft);
                status = "Hungry, but no usable food was found in the inventory";
            }

            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        @Override
        public boolean isTemporary() {
            return true;
        }

        @Override
        public void onLostControl() {
            // Temporary food pauses must preserve the active gathering process.
        }

        @Override
        public double priority() {
            return 90.0D;
        }

        @Override
        public String displayName0() {
            return "Auto eat";
        }
    }

    private static int countMatchingItems(Minecraft minecraft, BlockOptionalMetaLookup lookup) {
        if (minecraft.player == null || lookup == null) {
            return 0;
        }

        return minecraft.player.getInventory().getNonEquipmentItems().stream()
            .filter(lookup::has)
            .mapToInt(ItemStack::getCount)
            .sum();
    }

    private static void applyMaterialGatherSettings() {
        BaritoneSettingsGuard.applyMiningProfile(!ClientConfig.miningPrecisionMode);
    }

    private static IBaritone primary() {
        return BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    private static boolean hasWorld(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            status = "Join a world first";
            return false;
        }

        return true;
    }

    private static String message(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    /** Stops bounded excavation immediately after a server-side claim denial. */
    public static void onClaimDenied() {
        if (!activeFeature.equals("Excavation") && !activeFeature.equals("Tunnel")
            && !activeFeature.equals("Branch mining")) return;
        try {
            IBaritone baritone = primary();
            baritone.getBuilderProcess().onLostControl();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // The server denial is still enough reason to stop the local excavation.
        }
        activeFeature = "";
        BaritoneSettingsGuard.restore();
        tunnelRegion = null;
        boundedMiningDimension = null;
        boundedSafetyCheckTicks = 0;
        branchMiningRegions = List.of();
        branchMiningIndex = 0;
        status = "Mining expansion stopped by server protection: " + ClaimProtectionTracker.getLastMessage();
    }

    public static String getStatus() {
        return status;
    }

    /** Returns whether a Baritone-driven PotatoCraft automation feature is currently active. */
    public static boolean isAutomationActive() {
        return !activeFeature.isBlank();
    }

    /** Returns whether Builder's raw-material gathering task owns MineProcess. */
    public static boolean isMaterialGatheringActive() {
        return activeFeature.equals("Material gathering");
    }

    /** Returns whether Builder material gathering is paused for inventory space or a dump. */
    public static boolean isMaterialGatheringPausedForInventorySpace() {
        return activeFeature.equals("Material gathering") && materialGatherSpacePausePending;
    }

    /** Checks whether the current Builder material can fit after configured junk cleanup. */
    public static boolean hasInventorySpaceForPausedMaterialGathering(Minecraft minecraft) {
        if (!materialGatherSpacePausePending || minecraft == null || minecraft.player == null
            || materialGatherIndex < 0 || materialGatherIndex >= materialGatherTasks.size()) {
            return false;
        }
        return hasInventorySpace(minecraft, materialGatherTasks.get(materialGatherIndex).item());
    }

    /** Returns whether a tunnel, branch-mining, or material-gathering task is active. */
    public static boolean isMiningFeatureActive() {
        return activeFeature.equals("Excavation")
            || activeFeature.equals("Tunnel")
            || activeFeature.equals("Branch mining")
            || activeFeature.equals("Material gathering");
    }

    public static String getActiveFeature() {
        if (activeFeature.equals("Material gathering")
            && materialGatherIndex >= 0
            && materialGatherIndex < materialGatherTasks.size()) {
            MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
            int currentCount = countMatchingItems(Minecraft.getInstance(), materialGatherLookup);
            return "Gathering " + task.name() + " (" + (materialGatherIndex + 1) + "/"
                + materialGatherTasks.size() + ", " + currentCount + "/" + materialGatherTargetCount + " items)";
        }

        if (activeFeature.equals("Auto crafting")) {
            return AutoCraftController.getStatus();
        }

        return activeFeature;
    }
}
