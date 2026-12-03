package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.Settings;
import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWorldData;
import baritone.api.cache.Waypoint;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.schematic.ISchematicSystem;
import baritone.api.schematic.format.ISchematicFormat;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Coordinates Baritone features beyond gathering: building, exploration, and waypoints. */
public final class BaritoneFeatureController {
    private static final int MATERIAL_GATHER_SCAN_INTERVAL_TICKS = 40;
    private static final int MATERIAL_GATHER_MAX_TARGET_LOCATIONS = 64;
    private static String status = "Idle";
    private static String activeFeature = "";
    private static List<MaterialGatherTask> materialGatherTasks = List.of();
    private static int materialGatherIndex;
    private static SchematicMaterialPlanner.Plan materialPlan;
    private static boolean materialGatherSettingsCaptured;
    private static boolean builderSettingsCaptured;
    private static boolean previousBuilderAllowInventory;
    private static boolean previousMaterialGatherAllowSprint;
    private static boolean previousMaterialGatherAllowParkour;
    private static boolean previousMaterialGatherExploreForBlocks;
    private static boolean previousMaterialGatherScanDroppedItems;
    private static int previousMaterialGatherScanInterval;
    private static int previousMaterialGatherMaxLocations;
    private static boolean previousMaterialGatherAllowDownward;
    private static boolean previousMaterialGatherAllowDiagonalDescend;
    private static boolean previousMaterialGatherAllowOvershootDiagonalDescend;
    private static boolean previousMaterialGatherAllowWaterBucketFall;
    private static boolean previousMaterialGatherStrictLiquidCheck;
    private static boolean previousMaterialGatherAssumeWalkOnLava;
    private static boolean previousMaterialGatherAllowParkourPlace;
    private static boolean previousMaterialGatherAllowParkourAscend;
    private static List<Block> previousMaterialGatherBlocksToAvoid = List.of();
    private static List<Block> previousMaterialGatherBlocksToDisallowBreaking = List.of();
    private static IBaritone registeredGatherSafetyBaritone;
    private static GatherSafetyProcess gatherSafetyProcess;
    private static int autoEatRetryTicks;
    private static int originalEatingSelectedSlot = -1;
    private static int swappedFoodInventorySlot = -1;
    private static int swappedFoodHotbarSlot = -1;
    private static boolean autoEatPauseRequested;
    private static boolean eatingItemStarted;
    private static final int AUTO_EAT_START_HUNGER = 14;
    private static final int AUTO_EAT_STOP_HUNGER = 18;
    private static final int AUTO_EAT_RETRY_TICKS = 100;

    private BaritoneFeatureController() {
    }

    /** Starts exploring outward from the player's current X/Z position. */
    public static boolean startExploring(Minecraft minecraft) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        try {
            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();
            BlockPos position = minecraft.player.blockPosition();
            baritone.getExploreProcess().explore(position.getX(), position.getZ());
            activeFeature = "Exploration";
            status = "Exploring from " + position.getX() + ", " + position.getZ();
            return true;
        } catch (RuntimeException exception) {
            status = "Could not start exploration: " + message(exception);
            return false;
        }
    }

    /** Follows other visible players using Baritone's follow process. */
    public static boolean startFollowingPlayers(Minecraft minecraft) {
        if (!hasWorld(minecraft)) {
            return false;
        }

        try {
            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();
            baritone.getFollowProcess().follow(entity -> entity instanceof Player target && target != minecraft.player);
            activeFeature = "Follow players";
            status = "Following nearby players";
            return true;
        } catch (RuntimeException exception) {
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
            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();
            baritone.getFollowProcess().pickup(stack -> true);
            activeFeature = "Item pickup";
            status = "Collecting nearby dropped items";
            return true;
        } catch (RuntimeException exception) {
            status = "Could not start item pickup: " + message(exception);
            return false;
        }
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
            if (volume > 1_000_000L) {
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

    private record MaterialGatherTask(String name, Block[] targets, int quantity) {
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
            status = "JEI recipe data is unavailable. Check that JEI is installed and loaded.";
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
                    : new MaterialGatherTask(new net.minecraft.world.item.ItemStack(material.item()).getHoverName().getString(), blocks, material.quantity());
            })
            .filter(task -> task != null)
            .toList();

        if (tasks.isEmpty()) {
            if (ClientConfig.builderAutoCraftEnabled && !materialPlan.craftingSteps().isEmpty()) {
                stop();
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

        stop();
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
            try {
                IBaritone baritone = primary();
                baritone.getPathingBehavior().cancelEverything();
                applyMaterialGatherSettings();
                ensureGatherSafetyProcess(baritone);
                baritone.getMineProcess().mine(
                    task.quantity(),
                    new BlockOptionalMetaLookup(task.targets())
                );
                status = "Gathering " + task.name() + " (" + (materialGatherIndex + 1) + "/" + materialGatherTasks.size() + ")";
                return true;
            } catch (RuntimeException exception) {
                status = "Could not gather " + task.name() + ": " + message(exception);
                materialGatherIndex++;
            }
        }

        materialGatherTasks = List.of();
        materialGatherIndex = 0;
        activeFeature = "";
        autoEatPauseRequested = false;
        restoreEatingSelection(Minecraft.getInstance());
        restoreMaterialGatherSettings();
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

    /** Starts building a supported Baritone schematic at the player's current position. */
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

            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();

            Settings settings = BaritoneAPI.getSettings();
            if (!builderSettingsCaptured) {
                previousBuilderAllowInventory = settings.allowInventory.value;
                builderSettingsCaptured = true;
            }

            // Builder only checks the hotbar for immediate placements. Allow it to pull
            // matching blocks from the main inventory when the hotbar has no valid block.
            settings.allowInventory.value = true;

            BlockPos origin = minecraft.player.blockPosition();
            boolean accepted = baritone.getBuilderProcess().build(schematic.getName(), schematic, origin);
            if (!accepted) {
                restoreBuilderSettings();
                status = "Baritone could not load that schematic format";
                return false;
            }

            activeFeature = "Builder";
            status = "Building " + schematic.getName() + " (inventory access enabled)";
            return true;
        } catch (RuntimeException exception) {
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

    /** Starts pathing to a named saved waypoint. */
    public static boolean travelToWaypoint(String name) {
        if (name == null || name.isBlank()) {
            status = "Enter a waypoint name";
            return false;
        }

        try {
            IWaypoint waypoint = getWaypoints().stream()
                .filter(value -> value.getName().equalsIgnoreCase(name.trim()))
                .max(Comparator.comparingLong(IWaypoint::getCreationTimestamp))
                .orElse(null);

            if (waypoint == null) {
                status = "Waypoint not found: " + name;
                return false;
            }

            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();
            baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(waypoint.getLocation()));
            activeFeature = "Waypoint travel";
            status = "Travelling to " + waypoint.getName();
            return true;
        } catch (RuntimeException exception) {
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
        if (activeFeature.isBlank()) {
            return;
        }

        try {
            IBaritone baritone = primary();
            if (activeFeature.equals("Auto crafting")) {
                AutoCraftController.tick(minecraft);
                if (!AutoCraftController.isRunning()) {
                    activeFeature = "";
                    status = AutoCraftController.getStatus();
                }
                return;
            }

            if (activeFeature.equals("Material gathering")) {
                if (minecraft.player != null && minecraft.player.isInLava()) {
                    baritone.getMineProcess().cancel();
                    baritone.getPathingBehavior().cancelEverything();
                    materialGatherTasks = List.of();
                    materialGatherIndex = 0;
                    activeFeature = "";
                    autoEatPauseRequested = false;
                    restoreEatingSelection(minecraft);
                    restoreMaterialGatherSettings();
                    status = "Emergency stop: lava contact detected. Get clear before restarting.";
                    return;
                }

                updateAutoEating(minecraft, baritone);
                if (minecraft.player == null
                    || (!hasInventorySpace(minecraft) && !autoEatPauseRequested && !minecraft.player.isUsingItem())) {
                    baritone.getMineProcess().cancel();
                    baritone.getPathingBehavior().cancelEverything();
                    materialGatherTasks = List.of();
                    materialGatherIndex = 0;
                    activeFeature = "";
                    autoEatPauseRequested = false;
                    restoreEatingSelection(minecraft);
                    restoreMaterialGatherSettings();
                    status = minecraft.player == null
                        ? "Gathering stopped because the player is unavailable."
                        : "Inventory full. Clear space and start gathering again.";
                    return;
                }

                if (baritone.getMineProcess().isActive()) {
                    return;
                }

                materialGatherIndex++;
                startNextMaterialGatherTask(minecraft);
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
                restoreBuilderSettings();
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
                restoreBuilderSettings();
                status = "Task finished";
            }
        } catch (RuntimeException exception) {
            try {
                primary().getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Ignore cleanup failures while handling a Baritone task failure.
            }
            activeFeature = "";
            autoEatPauseRequested = false;
            restoreEatingSelection(minecraft);
            restoreMaterialGatherSettings();
            restoreBuilderSettings();
            status = "Baritone task stopped: " + message(exception);
        }
    }

    public static void stop() {
        try {
            IBaritone baritone = primary();
            baritone.getExploreProcess().onLostControl();
            baritone.getBuilderProcess().onLostControl();
            baritone.getFollowProcess().cancel();
            baritone.getCustomGoalProcess().onLostControl();
            baritone.getPathingBehavior().cancelEverything();
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized during world shutdown.
        }

        activeFeature = "";
        materialGatherTasks = List.of();
        materialGatherIndex = 0;
        autoEatPauseRequested = false;
        restoreEatingSelection(Minecraft.getInstance());
        AutoCraftController.stop();
        restoreMaterialGatherSettings();
        restoreBuilderSettings();
        status = "Stopped";
    }

    private static boolean hasInventorySpace(Minecraft minecraft) {
        if (minecraft.player == null) {
            return false;
        }

        net.minecraft.world.entity.player.Inventory inventory = minecraft.player.getInventory();
        int inventorySlots = Math.min(36, inventory.getContainerSize());
        for (int slot = 0; slot < inventorySlots; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize()) {
                return true;
            }
        }

        return false;
    }

    private static void updateAutoEating(Minecraft minecraft, IBaritone baritone) {
        if (minecraft.player == null) {
            autoEatPauseRequested = false;
            restoreEatingSelection(minecraft);
            return;
        }

        if (!ClientConfig.builderAutoEatEnabled) {
            autoEatPauseRequested = minecraft.player.isUsingItem();
            if (!autoEatPauseRequested) {
                restoreEatingSelection(minecraft);
            }
            return;
        }

        if (autoEatRetryTicks > 0) {
            autoEatRetryTicks--;
        }

        LocalPlayer player = minecraft.player;
        if (player.getFoodData().getFoodLevel() <= AUTO_EAT_START_HUNGER
            && player.canEat(false)
            && autoEatRetryTicks == 0) {
            ensureGatherSafetyProcess(baritone);
            autoEatPauseRequested = true;
        } else if (player.getFoodData().getFoodLevel() >= AUTO_EAT_STOP_HUNGER) {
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
        if (minecraft.gameMode == null || !player.canEat(false)) {
            return false;
        }

        InteractionHand hand = null;
        if (isFood(player.getOffhandItem())) {
            hand = InteractionHand.OFF_HAND;
        } else {
            int selectedSlot = player.getInventory().getSelectedSlot();
            if (isFood(player.getInventory().getItem(selectedSlot))) {
                hand = InteractionHand.MAIN_HAND;
                originalEatingSelectedSlot = selectedSlot;
                swappedFoodHotbarSlot = selectedSlot;
            } else {
                for (int slot = 0; slot < 9; slot++) {
                    if (!isFood(player.getInventory().getItem(slot))) {
                        continue;
                    }

                    originalEatingSelectedSlot = selectedSlot;
                    swappedFoodHotbarSlot = slot;
                    player.getInventory().setSelectedSlot(slot);
                    hand = InteractionHand.MAIN_HAND;
                    break;
                }
            }
        }

        if (hand == null && minecraft.gui.screen() == null && player.containerMenu == player.inventoryMenu) {
            int hotbarSlot = player.getInventory().getSelectedSlot();
            for (int slot = 9; slot < 36; slot++) {
                if (!isFood(player.getInventory().getItem(slot))) {
                    continue;
                }

                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    slot,
                    hotbarSlot,
                    ContainerInput.SWAP,
                    player
                );
                swappedFoodInventorySlot = slot;
                swappedFoodHotbarSlot = hotbarSlot;
                hand = InteractionHand.MAIN_HAND;
                break;
            }
        }

        if (hand == null) {
            return false;
        }

        InteractionResult result = minecraft.gameMode.useItem(player, hand);
        if (!result.consumesAction()) {
            restoreEatingSelection(minecraft);
            return false;
        }

        eatingItemStarted = true;
        status = "Eating before continuing material gathering";
        return true;
    }

    private static boolean isFood(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.FOOD) && stack.has(DataComponents.CONSUMABLE);
    }

    private static void restoreEatingSelection(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            originalEatingSelectedSlot = -1;
            swappedFoodInventorySlot = -1;
            swappedFoodHotbarSlot = -1;
            eatingItemStarted = false;
            return;
        }

        if (swappedFoodInventorySlot >= 0) {
            if (swappedFoodHotbarSlot < 0
                || minecraft.gameMode == null
                || minecraft.gui.screen() != null
                || player.containerMenu != player.inventoryMenu) {
                return;
            }

            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                swappedFoodInventorySlot,
                swappedFoodHotbarSlot,
                ContainerInput.SWAP,
                player
            );
        }

        if (originalEatingSelectedSlot >= 0
            && player.getInventory().getSelectedSlot() == swappedFoodHotbarSlot) {
            player.getInventory().setSelectedSlot(originalEatingSelectedSlot);
        }

        originalEatingSelectedSlot = -1;
        swappedFoodInventorySlot = -1;
        swappedFoodHotbarSlot = -1;
        eatingItemStarted = false;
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

            if (eatingItemStarted) {
                eatingItemStarted = false;
                autoEatRetryTicks = Math.max(autoEatRetryTicks, 4);
            }

            if (player.getFoodData().getFoodLevel() >= AUTO_EAT_STOP_HUNGER || !player.canEat(false)) {
                autoEatPauseRequested = false;
                restoreEatingSelection(minecraft);
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }

            if (isSafeToCancel && !eatingItemStarted && autoEatRetryTicks == 0 && !tryStartEating(minecraft, player)) {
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

    private static void applyMaterialGatherSettings() {
        Settings settings = BaritoneAPI.getSettings();

        if (!materialGatherSettingsCaptured) {
            previousMaterialGatherAllowSprint = settings.allowSprint.value;
            previousMaterialGatherAllowParkour = settings.allowParkour.value;
            previousMaterialGatherExploreForBlocks = settings.exploreForBlocks.value;
            previousMaterialGatherAllowDownward = settings.allowDownward.value;
            previousMaterialGatherAllowDiagonalDescend = settings.allowDiagonalDescend.value;
            previousMaterialGatherAllowOvershootDiagonalDescend = settings.allowOvershootDiagonalDescend.value;
            previousMaterialGatherAllowWaterBucketFall = settings.allowWaterBucketFall.value;
            previousMaterialGatherStrictLiquidCheck = settings.strictLiquidCheck.value;
            previousMaterialGatherAssumeWalkOnLava = settings.assumeWalkOnLava.value;
            previousMaterialGatherAllowParkourPlace = settings.allowParkourPlace.value;
            previousMaterialGatherAllowParkourAscend = settings.allowParkourAscend.value;
            previousMaterialGatherBlocksToAvoid = new ArrayList<>(settings.blocksToAvoid.value);
            previousMaterialGatherBlocksToDisallowBreaking = new ArrayList<>(settings.blocksToDisallowBreaking.value);
            previousMaterialGatherScanDroppedItems = settings.mineScanDroppedItems.value;
            previousMaterialGatherScanInterval = settings.mineGoalUpdateInterval.value;
            previousMaterialGatherMaxLocations = settings.mineMaxOreLocationsCount.value;
            materialGatherSettingsCaptured = true;
        }

        // Keep Builder gathering aligned with the throttled, careful mining settings.
        settings.allowSprint.value = !ClientConfig.miningPrecisionMode;
        settings.allowParkour.value = false;
        settings.exploreForBlocks.value = true;
        settings.allowDownward.value = false;
        settings.allowDiagonalDescend.value = false;
        settings.allowOvershootDiagonalDescend.value = false;
        settings.allowWaterBucketFall.value = false;
        settings.allowParkourPlace.value = false;
        settings.allowParkourAscend.value = false;
        settings.strictLiquidCheck.value = true;
        settings.assumeWalkOnLava.value = false;
        List<Block> blocksToAvoid = new ArrayList<>(previousMaterialGatherBlocksToAvoid);
        if (!blocksToAvoid.contains(Blocks.LAVA)) {
            blocksToAvoid.add(Blocks.LAVA);
        }
        if (!blocksToAvoid.contains(Blocks.MAGMA_BLOCK)) {
            blocksToAvoid.add(Blocks.MAGMA_BLOCK);
        }
        settings.blocksToAvoid.value = blocksToAvoid;
        List<Block> blocksToDisallowBreaking = new ArrayList<>(previousMaterialGatherBlocksToDisallowBreaking);
        if (!blocksToDisallowBreaking.contains(Blocks.LAVA)) {
            blocksToDisallowBreaking.add(Blocks.LAVA);
        }
        settings.blocksToDisallowBreaking.value = blocksToDisallowBreaking;
        settings.mineGoalUpdateInterval.value = MATERIAL_GATHER_SCAN_INTERVAL_TICKS;
        settings.mineMaxOreLocationsCount.value = MATERIAL_GATHER_MAX_TARGET_LOCATIONS;

        // MineProcess otherwise scans every rendered entity for matching drops on every client tick.
        settings.mineScanDroppedItems.value = false;
    }

    private static void restoreBuilderSettings() {
        if (!builderSettingsCaptured) {
            return;
        }

        try {
            BaritoneAPI.getSettings().allowInventory.value = previousBuilderAllowInventory;
        } catch (RuntimeException ignored) {
            // Baritone settings may be unavailable during world shutdown.
        }

        builderSettingsCaptured = false;
    }

    private static void restoreMaterialGatherSettings() {
        if (!materialGatherSettingsCaptured) {
            return;
        }

        try {
            Settings settings = BaritoneAPI.getSettings();
            settings.allowSprint.value = previousMaterialGatherAllowSprint;
            settings.allowParkour.value = previousMaterialGatherAllowParkour;
            settings.exploreForBlocks.value = previousMaterialGatherExploreForBlocks;
            settings.allowDownward.value = previousMaterialGatherAllowDownward;
            settings.allowDiagonalDescend.value = previousMaterialGatherAllowDiagonalDescend;
            settings.allowOvershootDiagonalDescend.value = previousMaterialGatherAllowOvershootDiagonalDescend;
            settings.allowWaterBucketFall.value = previousMaterialGatherAllowWaterBucketFall;
            settings.strictLiquidCheck.value = previousMaterialGatherStrictLiquidCheck;
            settings.assumeWalkOnLava.value = previousMaterialGatherAssumeWalkOnLava;
            settings.allowParkourPlace.value = previousMaterialGatherAllowParkourPlace;
            settings.allowParkourAscend.value = previousMaterialGatherAllowParkourAscend;
            settings.blocksToAvoid.value = new ArrayList<>(previousMaterialGatherBlocksToAvoid);
            settings.blocksToDisallowBreaking.value = new ArrayList<>(previousMaterialGatherBlocksToDisallowBreaking);
            settings.mineScanDroppedItems.value = previousMaterialGatherScanDroppedItems;
            settings.mineGoalUpdateInterval.value = previousMaterialGatherScanInterval;
            settings.mineMaxOreLocationsCount.value = previousMaterialGatherMaxLocations;
        } catch (RuntimeException ignored) {
            // Baritone settings may be unavailable during world shutdown.
        }

        materialGatherSettingsCaptured = false;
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

    public static String getStatus() {
        return status;
    }

    public static String getActiveFeature() {
        if (activeFeature.equals("Material gathering")
            && materialGatherIndex >= 0
            && materialGatherIndex < materialGatherTasks.size()) {
            MaterialGatherTask task = materialGatherTasks.get(materialGatherIndex);
            return "Gathering " + task.name() + " (" + (materialGatherIndex + 1) + "/" + materialGatherTasks.size() + ")";
        }

        if (activeFeature.equals("Auto crafting")) {
            return AutoCraftController.getStatus();
        }

        return activeFeature;
    }
}
