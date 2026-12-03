package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWorldData;
import baritone.api.cache.Waypoint;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;

import java.io.File;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** Coordinates Baritone features beyond gathering: building, exploration, and waypoints. */
public final class BaritoneFeatureController {
    private static String status = "Idle";
    private static String activeFeature = "";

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
                : minecraft.gameDirectory.toPath().resolve("schematics").resolve(requestedPath).normalize();
            File schematic = resolvedPath.toFile();

            if (!schematic.isFile()) {
                status = "Schematic not found: " + schematic.getPath();
                return false;
            }

            IBaritone baritone = primary();
            baritone.getPathingBehavior().cancelEverything();
            BlockPos origin = minecraft.player.blockPosition();
            boolean accepted = baritone.getBuilderProcess().build(schematic.getName(), schematic, origin);
            if (!accepted) {
                status = "Baritone could not load that schematic format";
                return false;
            }

            activeFeature = "Builder";
            status = "Building " + schematic.getName();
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

    public static void tick() {
        if (activeFeature.isBlank()) {
            return;
        }

        try {
            IBaritone baritone = primary();
            boolean active = switch (activeFeature) {
                case "Builder" -> baritone.getBuilderProcess().isActive();
                case "Exploration" -> baritone.getExploreProcess().isActive();
                case "Waypoint travel" -> baritone.getCustomGoalProcess().isActive();
                case "Follow players", "Item pickup" -> baritone.getFollowProcess().isActive();
                default -> false;
            };

            if (!active) {
                baritone.getPathingBehavior().cancelEverything();
                activeFeature = "";
                status = "Task finished";
            }
        } catch (RuntimeException exception) {
            try {
                primary().getPathingBehavior().cancelEverything();
            } catch (RuntimeException ignored) {
                // Ignore cleanup failures while handling a Baritone task failure.
            }
            activeFeature = "";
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
        status = "Stopped";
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

    private static String message(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    public static String getStatus() {
        return status;
    }

    public static String getActiveFeature() {
        return activeFeature;
    }
}
