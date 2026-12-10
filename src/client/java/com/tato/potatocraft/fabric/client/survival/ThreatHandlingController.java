package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.inventory.InventoryMenuSlotMapper;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Protects active automation from nearby hostiles without destroying its current Baritone process. */
public final class ThreatHandlingController {
    private static final double COMBAT_PAUSE_DISTANCE_SQUARED = 6.0D * 6.0D;
    private static final double ATTACK_DISTANCE_SQUARED = 3.0D * 3.0D;
    private static final int COMBAT_PATH_RETRY_INTERVAL_TICKS = 12;
    private static final int COMBAT_STUCK_TIMEOUT_TICKS = 40;
    private static final double CREEPER_ALERT_DISTANCE = 8.0D;
    private static final double CREEPER_ALERT_DISTANCE_SQUARED = CREEPER_ALERT_DISTANCE * CREEPER_ALERT_DISTANCE;
    private static final double LAVA_CLEARANCE_DISTANCE = 2.5D;
    private static final double LAVA_CLEARANCE_DISTANCE_SQUARED = LAVA_CLEARANCE_DISTANCE * LAVA_CLEARANCE_DISTANCE;
    private static final double LAVA_GOAL_MINIMUM_CLEARANCE = 3.25D;
    private static final double RETREAT_DISTANCE = 10.0D;
    private static final double MINING_RETREAT_CLEAR_DISTANCE = 9.0D;
    private static final double RETREAT_HEALTH_BUFFER = 4.0D;
    private static final int RETREAT_REPLAN_INTERVAL_TICKS = 60;
    private static final int RETREAT_PATH_RETRY_INTERVAL_TICKS = 40;
    private static final int RETREAT_FAILURE_RETRY_INTERVAL_TICKS = 10;
    private static final int BARITONE_MOB_AVOIDANCE_RADIUS = 1;
    private static final Set<String> NON_MELEE_THREAT_IDS = Set.of(
        "creeper",
        "ghast",
        "blaze",
        "witch",
        "skeleton",
        "stray",
        "bogged",
        "breeze",
        "shulker",
        "guardian",
        "elder_guardian",
        "warden",
        "wither",
        "ender_dragon",
        "pillager",
        "evoker",
        "ravager",
        "enderman",
        "wither_skeleton",
        "vindicator",
        "piglin_brute",
        "hoglin",
        "zoglin"
    );

    private static IBaritone registeredBaritone;
    private static ThreatPauseProcess pauseProcess;
    private static Mob currentThreat;
    private static List<Mob> pressuringHostiles = List.of();
    private static Mob lastDamagingMob;
    private static int currentThreatLockTicks;
    private static boolean groupRetreating;
    private static BlockPos groupRetreatGoal;
    private static int groupRetreatRefreshTicks;
    private static int recentAttackerTicks;
    private static int threatScanCooldownTicks;
    private static final int THREAT_SCAN_INTERVAL_TICKS = 2;
    private static boolean retreating;
    private static boolean hazardRetreating;
    private static boolean retreatSuppressed;
    private static Level cachedLavaGoalLevel;
    private static BlockPos cachedLavaClearanceGoal;
    private static Vec3 cachedLavaClearanceSource;
    private static BlockPos cachedLavaFailureCenter;
    private static int cachedLavaFailureTicks;
    private static Level cachedRetreatGoalLevel;
    private static BlockPos cachedSafeRetreatGoal;
    private static Vec3 cachedRetreatSource;
    private static BlockPos cachedRetreatFailureCenter;
    private static int cachedRetreatFailureTicks;
    private static Level cachedHazardScanLevel;
    private static BlockPos cachedHazardScanCenter;
    private static BlockPos cachedNearestHazardBlock;
    private static int hazardScanCooldownTicks;
    private static int originalSelectedSlot = -1;
    private static int weaponSelectedSlot = -1;
    private static int weaponInventorySlot = -1;
    private static int weaponHotbarSlot = -1;
    private static ItemStack displacedWeaponHotbarItem = ItemStack.EMPTY;
    private static net.minecraft.world.item.Item equippedWeaponItem;
    private static LocalPlayer weaponSwapOwner;
    private static int shieldInventorySlot = -1;
    private static ItemStack displacedShieldOffhand = ItemStack.EMPTY;
    private static LocalPlayer shieldSwapOwner;
    private static boolean shieldBlocking;
    private static boolean settingsCaptured;
    private static boolean originalAvoidance;
    private static double originalMobAvoidanceCoefficient;
    private static int originalMobAvoidanceRadius;
    private static boolean combatSettingsCaptured;
    private static long combatSettingsProfileRevision;
    private static boolean originalAllowBreak;
    private static boolean originalAllowParkour;
    private static boolean originalAllowParkourAscend;
    private static boolean originalAllowSprint;
    private static boolean originalAllowDownward;
    private static boolean originalAllowWaterBucketFall;
    private static boolean originalAssumeWalkOnLava;
    private static int originalMaxFallHeightNoWater;
    private static List<net.minecraft.world.level.block.Block> originalBlocksToAvoid = List.of();
    private static String status = "Idle";

    private ThreatHandlingController() {
    }

    /** Updates mob avoidance, automatic defense and emergency retreat once per client tick. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            reset();
            return;
        }

        try {
            ensurePauseProcess();
            LocalPlayer player = minecraft.player;
            rebindCombatInventorySwaps(player);
            AutoClutchController.tickEmergencyExtinguish(minecraft);
            if (AutoClutchController.isClutchPending()) {
                pauseProcess.setVehiclePaused(false);
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setCombatGoal(null);
                pauseProcess.setActive(false);
                stopShieldUse(player);
                restoreCombatMovementProfile();
                restorePathingAvoidance();
                retreating = false;
                hazardRetreating = false;
                groupRetreating = false;
                groupRetreatGoal = null;
                status = "Paused while emergency fall protection completes";
                return;
            }
            // Nearby lava is a navigation hazard, not a reason to abandon the active target.
            // Baritone's liquid costs and blocksToAvoid profile route around it. The emergency
            // process takes control only when the player is actually burning or in lava.
            if (player.isOnFire() || player.isInLava()) {
                stopAutoEatingForThreat(minecraft);
                currentThreat = refreshThreat(minecraft, false);
                if (ClientConfig.threatAvoidanceEnabled) {
                    applyPathingAvoidance();
                }
                restoreCombatMovementProfile();
                Vec3 hazardSource = findNearestHazardPosition(minecraft, player);
                if (hazardSource == null && currentThreat != null) {
                    hazardSource = currentThreat.position();
                }
                BlockPos escapeGoal = createSafeRetreatGoal(minecraft, player, hazardSource);
                hazardRetreating = true;
                retreating = true;
                pauseProcess.setVehiclePaused(false);
                if (minecraft.gui.screen() != null) {
                    minecraft.gui.setScreen(null);
                }
                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(escapeGoal);
                pauseProcess.setActive(true);
                stopShieldUse(player);
                restoreShield(minecraft, player);
                restoreSelectedSlot(player);
                status = escapeGoal == null
                    ? "Emergency escape paused: no verified safe destination nearby"
                    : player.isInLava()
                        ? "Emergency escape: getting out of lava"
                        : player.isOnFire()
                            ? "Emergency escape: extinguishing fire and moving clear"
                            : "Emergency escape: moving clear of the hazard";
                return;
            }

            if (hazardRetreating) {
                hazardRetreating = false;
                retreating = false;
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setCombatGoal(null);
                pauseProcess.setActive(false);
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                status = "Hazard cleared. Resuming survival checks.";
            }

            // Baritone explicitly does not support boat pathing. Pause its temporary control
            // process while mounted so the underlying mining/building task remains active.
            if (player.isPassenger()) {
                pauseProcess.setVehiclePaused(true);
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setCombatGoal(null);
                pauseProcess.setActive(true);
                retreating = false;
                groupRetreating = false;
                groupRetreatGoal = null;
                currentThreat = null;
                pressuringHostiles = List.of();
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                restoreShield(minecraft, player);
                status = "Paused while riding a vehicle";
                return;
            }

            pauseProcess.setVehiclePaused(false);
            if (minecraft.gui.screen() != null && !(minecraft.gui.screen() instanceof ChatScreen)) {
                if (ClientConfig.threatHandlingEnabled) {
                    applyPathingAvoidance();
                    currentThreat = refreshThreat(minecraft, false);
                    List<Mob> nearbyPressures = pressuringHostiles;
                    if (currentThreat == null && !nearbyPressures.isEmpty()) {
                        currentThreat = nearbyPressures.stream()
                            .min(Comparator.comparingDouble(player::distanceToSqr))
                            .orElse(null);
                        currentThreatLockTicks = currentThreat == null ? 0 : 16;
                    }
                    boolean immediateThreat = (currentThreat != null
                        && (player.distanceToSqr(currentThreat) <= 36.0D
                            || currentThreat.getTarget() == player
                            || isEmergencyRetreatThreat(currentThreat)))
                        || !nearbyPressures.isEmpty();

                    if (immediateThreat) {
                        minecraft.gui.setScreen(null);
                    } else {
                        pauseProcess.setActive(false);
                        pauseProcess.setRetreatGoal(null);
                        pauseProcess.setCombatGoal(null);
                        restoreCombatMovementProfile();
                        retreating = false;
                        groupRetreating = false;
                        groupRetreatGoal = null;
                        restoreSelectedSlot(player);
                        restoreShield(minecraft, player);
                        status = "Paused while a screen is open; no immediate hostile nearby";
                        return;
                    }
                } else {
                    pauseProcess.setActive(false);
                    pauseProcess.setRetreatGoal(null);
                    pauseProcess.setCombatGoal(null);
                    restoreCombatMovementProfile();
                    restoreSelectedSlot(player);
                    restoreShield(minecraft, player);
                    restorePathingAvoidance();
                    status = "Paused while a screen is open";
                    return;
                }
            }

            if (!ClientConfig.threatHandlingEnabled) {
                disable(minecraft);
                return;
            }

            applyPathingAvoidance();
            currentThreat = refreshThreat(minecraft, false);
            if (currentThreat != null) stopAutoEatingForThreat(minecraft);
            if (retreatSuppressed && player.getHealth() + player.getAbsorptionAmount() > ClientConfig.threatRetreatHealth + RETREAT_HEALTH_BUFFER) {
                retreatSuppressed = false;
            }

            // At critical health, create distance from any immediate hostile instead
            // of trying to win a fight on the way home. The saved Home route resumes
            // automatically once the hostile leaves the immediate safety radius.
            if (SurvivalController.isCriticalHealthMode()) {
                boolean immediateThreat = currentThreat != null
                    && currentThreat.isAlive()
                    && (currentThreat.getTarget() == player
                        || player.distanceToSqr(currentThreat) <= 100.0D);
                if (immediateThreat) {
                    BlockPos escapeGoal = createSafeRetreatGoal(minecraft, player, currentThreat.position());
                    pauseProcess.setCombatGoal(null);
                    pauseProcess.setRetreatGoal(escapeGoal);
                    pauseProcess.setActive(true);
                    retreating = escapeGoal != null;
                    groupRetreating = false;
                    groupRetreatGoal = null;
                    restoreCombatMovementProfile();
                    restoreSelectedSlot(player);
                    restoreShield(minecraft, player);
                    boolean knockedBack = escapeGoal == null
                        && tryEmergencyKnockback(minecraft, player, currentThreat);
                    status = knockedBack
                        ? "Critical health: no safe route; knocked back " + currentThreat.getName().getString()
                        : escapeGoal == null
                            ? "Critical health: hostile nearby, but no safe escape was found"
                            : "Critical health: retreating from " + currentThreat.getName().getString()
                                + " before continuing home";
                    return;
                }

                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setActive(false);
                retreating = false;
                groupRetreating = false;
                groupRetreatGoal = null;
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                restoreShield(minecraft, player);
                status = SurvivalController.getStatus();
                return;
            }

            boolean recoveryActive = DeathRecoveryController.isRunning();
            boolean emergencyRetreatRequired = ClientConfig.threatEmergencyRetreatEnabled
                && currentThreat != null
                && (isCreeperThreat(currentThreat) || !isSafeToMelee(currentThreat));
            if (pauseProcess != null && !emergencyRetreatRequired && !groupRetreating) {
                pauseProcess.setRetreatGoal(null);
                retreating = false;
            }

            if (ClientConfig.threatEmergencyRetreatEnabled && pressuringHostiles.size() >= 2
                && currentThreat != null && !isSafeToMelee(currentThreat)) {
                boolean currentGoalUnsafe = groupRetreatGoal != null
                    && !isSafeRetreatDestination(minecraft, groupRetreatGoal);
                boolean currentGoalReached = groupRetreatGoal != null
                    && player.blockPosition().equals(groupRetreatGoal);
                if (!groupRetreating || groupRetreatRefreshTicks <= 0 || currentGoalUnsafe || currentGoalReached) {
                    groupRetreatGoal = createGroupRetreatGoal(minecraft, player, pressuringHostiles);
                    groupRetreatRefreshTicks = groupRetreatGoal == null
                        ? RETREAT_PATH_RETRY_INTERVAL_TICKS
                        : RETREAT_REPLAN_INTERVAL_TICKS;
                } else {
                    groupRetreatRefreshTicks--;
                }

                groupRetreating = true;
                retreating = groupRetreatGoal != null;
                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(groupRetreatGoal);
                pauseProcess.setActive(true);
                retreating = true;
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                restoreShield(minecraft, player);
                if (groupRetreatGoal == null && tryEmergencyKnockback(minecraft, player, currentThreat)) {
                    status = "No safe group escape route: knocked back " + currentThreat.getName().getString();
                    return;
                }
                status = groupRetreatGoal == null
                    ? "Outnumbered by " + pressuringHostiles.size() + " hostiles: waiting before another safe-route search"
                    : "Outnumbered by " + pressuringHostiles.size() + " hostiles: retreating instead of fighting";
                return;
            }

            if (groupRetreating) {
                groupRetreating = false;
                groupRetreatGoal = null;
                groupRetreatRefreshTicks = 0;
                retreating = false;
                pauseProcess.setRetreatGoal(null);
                if (currentThreat == null) pauseProcess.setActive(false);
            }

            if (currentThreat == null) {
                if (pauseProcess != null) {
                    pauseProcess.setCombatGoal(null);
                    pauseProcess.setActive(false);
                }
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                restoreShield(minecraft, player);
                status = "Area clear";
                return;
            }

            double distanceSquared = player.distanceToSqr(currentThreat);
            boolean rangedThreat = shouldUseShield(minecraft, player, currentThreat);
            if (rangedThreat) {
                if (distanceSquared <= ATTACK_DISTANCE_SQUARED
                    && player.hasLineOfSight(currentThreat)
                    && player.getAttackStrengthScale(0.5F) >= 1.0F) {
                    stopShieldUse(player);
                    attackThreat(minecraft, currentThreat);
                    status = "Counterattacking " + currentThreat.getName().getString();
                    return;
                }

                if (holdShield(minecraft, player)) {
                    boolean closingBehindShield = distanceSquared > ATTACK_DISTANCE_SQUARED;
                    if (closingBehindShield) {
                        applyCombatMovementProfile();
                        applyCombatPathingAvoidance();
                        pauseProcess.setCombatGoal(currentThreat.blockPosition());
                        pauseProcess.setActive(true);
                    } else {
                        pauseProcess.setCombatGoal(null);
                        pauseProcess.setActive(false);
                        restoreCombatMovementProfile();
                    }
                    restoreSelectedSlot(player);
                    status = closingBehindShield
                        ? "Shielding while closing on " + currentThreat.getName().getString()
                        : "Shielding while weapon recharges against " + currentThreat.getName().getString();
                    return;
                }

                // If the shield cannot be equipped or raised, use the ordinary danger retreat path.
                rangedThreat = false;
            }

            if (!rangedThreat) restoreShield(minecraft, player);

            if (isMiningAutomationActive()
                && currentThreat.getTarget() != player
                && !isCloseMiningThreat(player, currentThreat)
                && !isCreeperThreat(currentThreat)) {
                pauseProcess.setCombatGoal(null);
                pauseProcess.setActive(false);
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                status = "Mining priority: monitoring " + currentThreat.getName().getString();
                return;
            }

            if (isCreeperThreat(currentThreat)) {
                if (!ClientConfig.threatEmergencyRetreatEnabled) {
                    pauseProcess.setCombatGoal(null);
                    pauseProcess.setRetreatGoal(null);
                    pauseProcess.setActive(false);
                    restoreCombatMovementProfile();
                    restoreSelectedSlot(player);
                    status = "Creeper nearby: emergency retreat is disabled";
                    return;
                }

                BlockPos escapeGoal = createSafeRetreatGoal(minecraft, player, currentThreat.position());
                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(escapeGoal);
                pauseProcess.setActive(true);
                retreating = escapeGoal != null;
                groupRetreating = false;
                groupRetreatGoal = null;
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                if (escapeGoal == null && tryEmergencyKnockback(minecraft, player, currentThreat)) {
                    status = "Creeper: no safe escape route, struck it to create distance";
                    return;
                }
                status = escapeGoal == null
                    ? "Creeper: no safe escape route; waiting for a knockback opening"
                    : "Avoiding creeper: creating distance";
                return;
            }

            if (ClientConfig.threatEmergencyRetreatEnabled && !isSafeToMelee(currentThreat) && !rangedThreat) {
                BlockPos escapeGoal = createSafeRetreatGoal(minecraft, player, currentThreat.position());
                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(escapeGoal);
                pauseProcess.setActive(true);
                retreating = escapeGoal != null;
                groupRetreating = false;
                groupRetreatGoal = null;
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                restoreShield(minecraft, player);
                if (escapeGoal == null && tryEmergencyKnockback(minecraft, player, currentThreat)) {
                    status = "No safe route: knocked back " + currentThreat.getName().getString() + " to create space";
                    return;
                }
                status = escapeGoal == null
                    ? "Dangerous threat nearby, but no safe escape route or melee opening is available"
                    : "Retreating from " + currentThreat.getName().getString();
                return;
            }

            boolean miningDefense = isMiningAutomationActive()
                && (currentThreat.getTarget() == player || isCloseMiningThreat(player, currentThreat));
            boolean shouldEngage = !recoveryActive
                && currentThreat instanceof Enemy
                && (wasRecentlyAttackedBy(player, currentThreat)
                    || miningDefense
                    || (ClientConfig.threatAutoDefenseEnabled && isSafeToMelee(currentThreat))
                    || (!isMiningAutomationActive() && isAutomationDefenseActive())
                    || (ClientConfig.threatAfkProtectionEnabled && isSafeToMelee(currentThreat)))
                && distanceSquared <= (double) ClientConfig.threatDetectionRadius * ClientConfig.threatDetectionRadius;

            boolean canAttack = shouldEngage
                && distanceSquared <= ATTACK_DISTANCE_SQUARED
                && player.hasLineOfSight(currentThreat);

            if (shouldEngage) {
                applyCombatMovementProfile();
                // Equip the best available melee weapon while closing distance, not after the mob is in striking range.
                selectWeapon(player);
            } else {
                restoreCombatMovementProfile();
            }

            if (shouldEngage && !canAttack) applyCombatPathingAvoidance();

            if (pauseProcess != null) {
                pauseProcess.setActive(shouldEngage);
                pauseProcess.setCombatGoal(shouldEngage && !canAttack ? currentThreat.blockPosition() : null);
            }

            if (canAttack) {
                attackThreat(minecraft, currentThreat);
                status = "Defending against " + currentThreat.getName().getString();
            } else if (shouldEngage) {
                // Keep the chosen weapon equipped while pathing into attack range.
                status = "Closing on " + currentThreat.getName().getString();
            } else {
                restoreSelectedSlot(player);
                status = "Threat nearby: " + currentThreat.getName().getString();
            }
        } catch (RuntimeException exception) {
            if (pauseProcess != null) {
                pauseProcess.setActive(false);
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setCombatGoal(null);
            }
            restoreCombatMovementProfile();
            restorePathingAvoidance();
            hazardRetreating = false;
            retreating = false;
            groupRetreating = false;
            groupRetreatGoal = null;
            restoreSelectedSlot(minecraft.player);
            restoreShield(minecraft, minecraft.player);
            status = "Threat handling error: " + message(exception);
        }
    }

    /** Returns the current threat-handling status for the settings screen and HUD. */
    public static String getStatus() {
        return status;
    }

    public static boolean isEnabledForHud() {
        return ClientConfig.threatHandlingEnabled
            && (ClientConfig.threatAutoDefenseEnabled
                || ClientConfig.threatAfkProtectionEnabled
                || currentThreat != null);
    }

    public static boolean hasCurrentThreat() {
        return currentThreat != null && currentThreat.isAlive();
    }

    /** Returns whether a hostile is close enough to justify immediate totem protection. */
    public static boolean hasImmediateThreat() {
        Minecraft minecraft = Minecraft.getInstance();
        return currentThreat != null
            && currentThreat.isAlive()
            && minecraft.player != null
            && minecraft.player.distanceToSqr(currentThreat) <= 64.0D;
    }

    /** Returns whether any emergency or outnumbered retreat currently owns movement. */
    public static boolean isRetreating() {
        return retreating || hazardRetreating || groupRetreating;
    }

    /** Releases any temporary shield swap before the survival controller equips a totem. */
    public static void prepareForTotemSwap(Minecraft minecraft, LocalPlayer player) {
        restoreShield(minecraft, player);
    }

    /** Returns whether the combat controller currently owns a temporary offhand shield swap. */
    public static boolean isShieldTemporarilyEquipped() {
        return shieldBlocking || shieldInventorySlot >= 0;
    }

    /** Returns the nearest hostile currently inside the configured detection radius. */
    public static String getCurrentThreatName() {
        return currentThreat == null ? "None" : currentThreat.getName().getString();
    }

    /** Returns actionable threat details for the on-screen activity monitor. */
    public static String getHudDetails(LocalPlayer player) {
        if (currentThreat == null || player == null || !currentThreat.isAlive()) {
            return "Combat: no hostile currently selected";
        }

        double distance = Math.sqrt(player.distanceToSqr(currentThreat));
        BlockPos position = currentThreat.blockPosition();
        String intent = currentThreat.getTarget() == player ? "TARGETING YOU" : "not targeting you";
        String health = String.format(java.util.Locale.ROOT, "%.1f/%.1f HP", currentThreat.getHealth(), currentThreat.getMaxHealth());
        return String.format(
            java.util.Locale.ROOT,
            "Combat: %s | %s | %s | %d %d %d | %.1f blocks | %s",
            status,
            currentThreat.getName().getString(),
            intent,
            position.getX(),
            position.getY(),
            position.getZ(),
            distance,
            health
        );
    }

    /** Restores Baritone settings and releases any temporary combat state. */
    public static void reset() {
        restoreSelectedSlot(Minecraft.getInstance().player);
        restoreShield(Minecraft.getInstance(), Minecraft.getInstance().player);
        restoreCombatMovementProfile();
        if (pauseProcess != null) {
            pauseProcess.setActive(false);
            pauseProcess.setVehiclePaused(false);
            pauseProcess.setRetreatGoal(null);
            pauseProcess.setCombatGoal(null);
        }

        restorePathingAvoidance();
        currentThreat = null;
        pressuringHostiles = List.of();
        lastDamagingMob = null;
        currentThreatLockTicks = 0;
        recentAttackerTicks = 0;
        threatScanCooldownTicks = 0;
        retreating = false;
        groupRetreating = false;
        groupRetreatGoal = null;
        hazardRetreating = false;
        retreatSuppressed = false;
        clearRetreatGoalCaches();
        status = "Idle";
    }

    private static void disable(Minecraft minecraft) {
        if (pauseProcess != null) {
            pauseProcess.setActive(false);
            pauseProcess.setVehiclePaused(false);
            pauseProcess.setRetreatGoal(null);
            pauseProcess.setCombatGoal(null);
        }

        restoreCombatMovementProfile();
        restorePathingAvoidance();
        retreating = false;
        groupRetreating = false;
        groupRetreatGoal = null;
        hazardRetreating = false;
        retreatSuppressed = false;
        currentThreat = null;
        pressuringHostiles = List.of();
        lastDamagingMob = null;
        currentThreatLockTicks = 0;
        recentAttackerTicks = 0;
        threatScanCooldownTicks = 0;
        clearRetreatGoalCaches();
        if (minecraft.player != null) {
            restoreSelectedSlot(minecraft.player);
            restoreShield(minecraft, minecraft.player);
        }
        status = "Disabled";
    }

    private static void ensurePauseProcess() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (registeredBaritone == baritone && pauseProcess != null) {
            return;
        }

        registeredBaritone = baritone;
        pauseProcess = new ThreatPauseProcess();
        baritone.getPathingControlManager().registerProcess(pauseProcess);
    }

    private static void applyPathingAvoidance() {
        if (!ClientConfig.threatAvoidanceEnabled) {
            restorePathingAvoidance();
            return;
        }

        Settings settings = BaritoneAPI.getSettings();
        if (!settingsCaptured) {
            originalAvoidance = settings.avoidance.value;
            originalMobAvoidanceCoefficient = settings.mobAvoidanceCoefficient.value;
            originalMobAvoidanceRadius = settings.mobAvoidanceRadius.value;
            settingsCaptured = true;
        }

        settings.avoidance.value = true;
        settings.mobAvoidanceCoefficient.value = 0.75D;
        // Keep Baritone's passive mob avoidance local and low-cost. Immediate danger is
        // handled by the explicit retreat process instead of steering around every mob.
        settings.mobAvoidanceRadius.value = BARITONE_MOB_AVOIDANCE_RADIUS;
    }

    private static void applyCombatPathingAvoidance() {
        Settings settings = BaritoneAPI.getSettings();
        if (!settingsCaptured) {
            originalAvoidance = settings.avoidance.value;
            originalMobAvoidanceCoefficient = settings.mobAvoidanceCoefficient.value;
            originalMobAvoidanceRadius = settings.mobAvoidanceRadius.value;
            settingsCaptured = true;
        }

        // Do not steer away from the mob the combat process is actively pursuing.
        settings.avoidance.value = true;
        settings.mobAvoidanceCoefficient.value = 0.0D;
        settings.mobAvoidanceRadius.value = 0;
    }

    private static void restorePathingAvoidance() {
        if (!settingsCaptured) {
            return;
        }

        try {
            Settings settings = BaritoneAPI.getSettings();
            settings.avoidance.value = originalAvoidance;
            settings.mobAvoidanceCoefficient.value = originalMobAvoidanceCoefficient;
            settings.mobAvoidanceRadius.value = originalMobAvoidanceRadius;
        } catch (RuntimeException ignored) {
            // Baritone may not be initialized during shutdown.
        }

        settingsCaptured = false;
    }

    /** Enables parkour, sprinting and block breaking so combat can escape mining holes. */
    private static void applyCombatMovementProfile() {
        Settings settings = BaritoneAPI.getSettings();
        long currentProfileRevision = BaritoneSettingsGuard.getProfileRevision();
        if (!combatSettingsCaptured || combatSettingsProfileRevision != currentProfileRevision) {
            originalAllowBreak = settings.allowBreak.value;
            originalAllowParkour = settings.allowParkour.value;
            originalAllowParkourAscend = settings.allowParkourAscend.value;
            originalAllowSprint = settings.allowSprint.value;
            originalAllowDownward = settings.allowDownward.value;
            originalAllowWaterBucketFall = settings.allowWaterBucketFall.value;
            originalAssumeWalkOnLava = settings.assumeWalkOnLava.value;
            originalMaxFallHeightNoWater = settings.maxFallHeightNoWater.value;
            originalBlocksToAvoid = List.copyOf(settings.blocksToAvoid.value);
            combatSettingsCaptured = true;
            combatSettingsProfileRevision = currentProfileRevision;
        }

        settings.allowBreak.value = true;
        settings.allowParkour.value = true;
        settings.allowParkourAscend.value = true;
        settings.allowSprint.value = true;
        settings.allowDownward.value = false;
        settings.allowWaterBucketFall.value = false;
        settings.assumeWalkOnLava.value = false;
        settings.maxFallHeightNoWater.value = Math.min(originalMaxFallHeightNoWater, 3);

        List<net.minecraft.world.level.block.Block> blocksToAvoid = new ArrayList<>(settings.blocksToAvoid.value);
        addHazardBlocks(blocksToAvoid);
        settings.blocksToAvoid.value = blocksToAvoid;
    }

    private static void restoreCombatMovementProfile() {
        if (!combatSettingsCaptured) return;

        // A newer guarded profile (or its restoration) owns the current settings.
        // Never restore a combat snapshot captured from an older task profile.
        if (combatSettingsProfileRevision != BaritoneSettingsGuard.getProfileRevision()) {
            combatSettingsCaptured = false;
            combatSettingsProfileRevision = 0L;
            originalBlocksToAvoid = List.of();
            return;
        }

        try {
            Settings settings = BaritoneAPI.getSettings();
            settings.allowBreak.value = originalAllowBreak;
            settings.allowParkour.value = originalAllowParkour;
            settings.allowParkourAscend.value = originalAllowParkourAscend;
            settings.allowSprint.value = originalAllowSprint;
            settings.allowDownward.value = originalAllowDownward;
            settings.allowWaterBucketFall.value = originalAllowWaterBucketFall;
            settings.assumeWalkOnLava.value = originalAssumeWalkOnLava;
            settings.maxFallHeightNoWater.value = originalMaxFallHeightNoWater;
            settings.blocksToAvoid.value = new ArrayList<>(originalBlocksToAvoid);
        } catch (RuntimeException ignored) {
            // Baritone may already be unavailable during shutdown.
        }

        combatSettingsCaptured = false;
        combatSettingsProfileRevision = 0L;
        originalBlocksToAvoid = List.of();
    }

    private static Mob refreshThreat(Minecraft minecraft, boolean force) {
        LocalPlayer player = minecraft.player;
        double currentThreatRangeSquared = currentThreat != null && isCreeperThreat(currentThreat)
            ? CREEPER_ALERT_DISTANCE_SQUARED
            : (double) ClientConfig.threatDetectionRadius * ClientConfig.threatDetectionRadius;
        if (currentThreat != null && (!currentThreat.isAlive() || currentThreat.isRemoved()
            || player.distanceToSqr(currentThreat) > currentThreatRangeSquared)) {
            currentThreat = null;
            currentThreatLockTicks = 0;
        }

        if (recentAttackerTicks > 0) recentAttackerTicks--;
        Mob detectedAttacker = getRecentAttacker(minecraft, player);
        if (detectedAttacker != null) {
            lastDamagingMob = detectedAttacker;
            recentAttackerTicks = 20;
        }

        pressuringHostiles = findPressuringHostiles(minecraft, player);

        // Proximity alone is enough to evade a creeper, even when terrain blocks line of sight.
        // A nearby creeper always outranks the mob that most recently dealt damage.
        Mob nearbyCreeper = minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(CREEPER_ALERT_DISTANCE),
                mob -> isCreeperThreat(mob)
                    && mob.isAlive()
                    && !mob.isRemoved()
                    && player.distanceToSqr(mob) <= CREEPER_ALERT_DISTANCE_SQUARED
            )
            .stream()
            .min(Comparator.comparingDouble(player::distanceToSqr))
            .orElse(null);
        if (nearbyCreeper != null) {
            currentThreat = nearbyCreeper;
            currentThreatLockTicks = 16;
            threatScanCooldownTicks = THREAT_SCAN_INTERVAL_TICKS;
            return currentThreat;
        }

        Mob immediateHostile = pressuringHostiles.stream()
            .min(Comparator.comparingInt((Mob threat) -> getThreatPriority(player, threat))
                .thenComparingDouble(player::distanceToSqr))
            .orElse(null);
        if (immediateHostile != null) {
            currentThreat = immediateHostile;
            currentThreatLockTicks = 16;
            threatScanCooldownTicks = THREAT_SCAN_INTERVAL_TICKS;
            return currentThreat;
        }

        if (recentAttackerTicks > 0 && isValidRecentAttacker(player, lastDamagingMob)) {
            currentThreat = lastDamagingMob;
            currentThreatLockTicks = 16;
            threatScanCooldownTicks = THREAT_SCAN_INTERVAL_TICKS;
            return currentThreat;
        }
        lastDamagingMob = null;
        recentAttackerTicks = 0;

        if (force || threatScanCooldownTicks <= 0) {
            Mob selectedThreat = findThreat(minecraft);
            if (selectedThreat == null) {
                if (currentThreatLockTicks <= 0) currentThreat = null;
            } else if (currentThreat == null || selectedThreat == currentThreat || currentThreatLockTicks <= 0
                || getThreatPriority(player, selectedThreat) < getThreatPriority(player, currentThreat)) {
                currentThreat = selectedThreat;
                currentThreatLockTicks = 16;
            } else {
                currentThreatLockTicks = Math.max(0, currentThreatLockTicks - 1);
            }
            threatScanCooldownTicks = THREAT_SCAN_INTERVAL_TICKS;
        } else {
            threatScanCooldownTicks--;
        }

        return currentThreat;
    }

    private static Mob getRecentAttacker(Minecraft minecraft, LocalPlayer player) {
        if (player == null || player.hurtTime <= 0) return null;

        if (player.getLastHurtByMob() instanceof Mob attacker && isValidRecentAttacker(player, attacker)) {
            return attacker;
        }

        // The local client does not always retain the server's attacker reference. When damage
        // arrives without that reference, use the closest hostile in immediate reach as a fallback.
        double reactionDistance = Math.min(ClientConfig.threatDetectionRadius, CREEPER_ALERT_DISTANCE);
        double reactionDistanceSquared = reactionDistance * reactionDistance;
        return minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(reactionDistance),
                mob -> mob.isAlive()
                    && !mob.isRemoved()
                    && mob instanceof Enemy
                    && player.distanceToSqr(mob) <= reactionDistanceSquared
                    && (!isCreeperThreat(mob) || player.distanceToSqr(mob) <= CREEPER_ALERT_DISTANCE_SQUARED)
            )
            .stream()
            .min(Comparator.<Mob>comparingInt(mob -> mob.getTarget() == player ? 0 : isCreeperThreat(mob) ? 1 : 2)
                .thenComparingDouble(player::distanceToSqr))
            .orElse(null);
    }

    private static boolean isValidRecentAttacker(LocalPlayer player, Mob attacker) {
        if (player == null || attacker == null || !attacker.isAlive() || attacker.isRemoved() || !(attacker instanceof Enemy)) {
            return false;
        }

        double reactionDistance = Math.min(ClientConfig.threatDetectionRadius, CREEPER_ALERT_DISTANCE);
        double reactionDistanceSquared = reactionDistance * reactionDistance;
        return player.distanceToSqr(attacker) <= reactionDistanceSquared
            && (!isCreeperThreat(attacker) || player.distanceToSqr(attacker) <= CREEPER_ALERT_DISTANCE_SQUARED);
    }

    private static boolean wasRecentlyAttackedBy(LocalPlayer player, Mob threat) {
        return player != null && threat != null
            && ((player.hurtTime > 0 && player.getLastHurtByMob() == threat)
                || (lastDamagingMob == threat && recentAttackerTicks > 0));
    }

    private static Mob findThreat(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        double radiusSquared = (double) ClientConfig.threatDetectionRadius * ClientConfig.threatDetectionRadius;
        Mob detectedAttacker = getRecentAttacker(minecraft, player);
        Mob recentAttacker = detectedAttacker != null ? detectedAttacker
            : recentAttackerTicks > 0 && isValidRecentAttacker(player, lastDamagingMob) ? lastDamagingMob : null;

        return minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(ClientConfig.threatDetectionRadius),
                mob -> mob.isAlive()
                    && !mob.isRemoved()
                    && player.distanceToSqr(mob) <= radiusSquared
                    && (!isCreeperThreat(mob) || player.distanceToSqr(mob) <= CREEPER_ALERT_DISTANCE_SQUARED)
                    && (mob == recentAttacker || (mob.getTarget() == player && (isAutomationDefenseActive()
                            || (ClientConfig.threatAfkProtectionEnabled && isSafeToMelee(mob))))
                        || (isAutomationDefenseActive()
                            && (!isMiningAutomationActive() || isCloseMiningThreat(player, mob)
                                || mob.getTarget() == player || isCreeperThreat(mob))
                            && (isEmergencyRetreatThreat(mob) || mob instanceof Enemy))
                        || (ClientConfig.threatAutoDefenseEnabled && mob instanceof Enemy
                            && (isSafeToMelee(mob) || isEmergencyRetreatThreat(mob)))
                        || (ClientConfig.threatAfkProtectionEnabled && mob instanceof Enemy && isSafeToMelee(mob))
                        || (isMiningAutomationActive() && isCloseMiningThreat(player, mob)))
            )
            .stream()
            .min(Comparator.<Mob>comparingInt(mob -> mob == recentAttacker ? -1 : getThreatPriority(player, mob))
                .thenComparingDouble(player::distanceToSqr))
            .orElse(null);
    }

    private static List<Mob> findPressuringHostiles(Minecraft minecraft, LocalPlayer player) {
        return minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(8.0D),
                mob -> mob instanceof Enemy
                    && mob.isAlive()
                    && !mob.isRemoved()
                    && player.distanceToSqr(mob) <= 64.0D
                    && (mob.getTarget() == player || player.distanceToSqr(mob) <= 25.0D)
            )
            .stream()
            .toList();
    }

    private static BlockPos createGroupRetreatGoal(Minecraft minecraft, LocalPlayer player, List<Mob> hostiles) {
        if (hostiles == null || hostiles.isEmpty()) return null;

        double averageX = hostiles.stream().mapToDouble(Mob::getX).average().orElse(player.getX());
        double averageZ = hostiles.stream().mapToDouble(Mob::getZ).average().orElse(player.getZ());
        Vec3 groupCenter = new Vec3(averageX, player.getY(), averageZ);
        if (player.position().distanceToSqr(groupCenter) <= 2.25D) {
            Mob nearestThreat = hostiles.stream()
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElse(null);
            if (nearestThreat != null) groupCenter = nearestThreat.position();
        }

        BlockPos goal = createSafeRetreatGoal(minecraft, player, groupCenter);
        if (goal != null) return goal;

        Mob nearestThreat = hostiles.stream()
            .min(Comparator.comparingDouble(player::distanceToSqr))
            .orElse(null);
        return nearestThreat == null ? null : createSafeRetreatGoal(minecraft, player, nearestThreat.position());
    }

    private static boolean isAutomationDefenseActive() {
        return ClientConfig.threatAutoDefenseEnabled
            && (AutonomousGatheringController.isRunning() || BaritoneFeatureController.isAutomationActive());
    }

    private static boolean isMiningAutomationActive() {
        return AutonomousGatheringController.isMiningActive() || BaritoneFeatureController.isMiningFeatureActive();
    }

    /** Allows nearby hostile mobs to be selected for defense while crop farming is active. */
    private static boolean isCropFarmingActive() {
        return AutonomousGatheringController.isCropFarmingActive();
    }

    /** Identifies creepers and ranged hostiles that must trigger a retreat even outside mining. */
    private static boolean isEmergencyRetreatThreat(Mob mob) {
        if (!(mob instanceof Enemy)) {
            return false;
        }

        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        return switch (entityId) {
            case "creeper", "skeleton", "stray", "bogged", "witch", "pillager", "evoker", "ghast", "blaze",
                "breeze", "shulker", "guardian", "elder_guardian", "warden", "wither", "ender_dragon",
                "ravager", "wither_skeleton", "vindicator", "piglin_brute", "hoglin", "zoglin" -> true;
            default -> false;
        };
    }

    /** Creepers must be escaped rather than pursued by the melee combat controller. */
    private static boolean isCreeperThreat(Mob mob) {
        return mob != null && BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath().equals("creeper");
    }

    /** Identifies hostiles close enough to interrupt mining without reacting to every nearby mob. */
    private static boolean isCloseMiningThreat(LocalPlayer player, Mob mob) {
        if (!(mob instanceof Enemy)) {
            return false;
        }

        double distanceSquared = player.distanceToSqr(mob);
        double triggerDistance = getMiningRetreatTriggerDistanceSquared(mob);
        return distanceSquared <= triggerDistance;
    }

    /** Returns the distance at which mining should yield to an immediate hostile threat. */
    private static double getMiningRetreatTriggerDistanceSquared(Mob threat) {
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(threat.getType()).getPath();
        // Give mining defense enough warning to acquire ordinary melee hostiles
        // before they are already standing on the player. Keep creepers and ranged
        // attackers at the same cautious distance; their dedicated handling takes over.
        double triggerDistance = switch (entityId) {
            case "creeper" -> 8.0D;
            case "skeleton", "stray", "bogged", "witch", "pillager", "evoker", "ghast", "blaze" -> 8.0D;
            default -> 10.0D;
        };
        return triggerDistance * triggerDistance;
    }

    /** Prioritizes active attackers and ranged threats so a nearby mob cannot hide a skeleton behind it. */
    private static int getThreatPriority(LocalPlayer player, Mob threat) {
        if (isCreeperThreat(threat)) return 0;
        if (threat.getTarget() == player) return 1;
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(threat.getType()).getPath();
        return switch (entityId) {
            case "skeleton", "stray", "bogged", "pillager", "witch", "evoker", "ghast", "blaze" -> 2;
            default -> 3;
        };
    }

    /** Uses a shield against a visible ranged attacker while preserving the mining task. */
    private static boolean shouldUseShield(Minecraft minecraft, LocalPlayer player, Mob threat) {
        if (minecraft.gameMode == null || threat == null || !threat.isAlive()
            || AutoTotemController.isTotemEquipped()
            || !player.hasLineOfSight(threat)) return false;
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(threat.getType()).getPath();
        return switch (entityId) {
            case "skeleton", "stray", "bogged", "pillager" ->
                (player.getOffhandItem().is(Items.SHIELD) || findShieldSlot(player) >= 0)
                    && player.distanceToSqr(threat) <= 20.0D * 20.0D
                    && (threat.getTarget() == player
                        || wasRecentlyAttackedBy(player, threat)
                        || ClientConfig.threatAutoDefenseEnabled
                        || (isAutomationDefenseActive() && !isMiningAutomationActive())
                        || (isMiningAutomationActive() && isCloseMiningThreat(player, threat)));
            default -> false;
        };
    }

    private static boolean matchesStackSnapshot(ItemStack current, ItemStack snapshot) {
        if (current.isEmpty() || snapshot.isEmpty()) {
            return current.isEmpty() && snapshot.isEmpty();
        }

        return ItemStack.isSameItemSameComponents(current, snapshot)
            && current.getCount() == snapshot.getCount();
    }

    private static int findShieldSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (player.getInventory().getItem(slot).is(Items.SHIELD)) return slot;
        }
        return -1;
    }

    /** Equips a shield from the inventory into the offhand and raises it toward the ranged threat. */
    private static boolean holdShield(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.gameMode == null || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof InventoryMenu)) return false;

        Inventory inventory = player.getInventory();
        if (!inventory.getItem(40).is(Items.SHIELD)) {
            if (shieldInventorySlot < 0) {
                shieldInventorySlot = findShieldSlot(player);
            }
            if (shieldInventorySlot < 0) return false;
            displacedShieldOffhand = player.getOffhandItem().copy();
            shieldSwapOwner = player;
            int shieldMenuSlot = InventoryMenuSlotMapper.toMenuSlotId(shieldInventorySlot);
            if (shieldMenuSlot < 0) {
                clearShieldSwapState();
                return false;
            }
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                shieldMenuSlot,
                40,
                ContainerInput.SWAP,
                player
            );
        }

        player.lookAt(EntityAnchorArgument.Anchor.EYES, currentThreat.getEyePosition());
        if (!player.isUsingItem() || player.getUsedItemHand() != InteractionHand.OFF_HAND) {
            minecraft.gameMode.useItem(player, InteractionHand.OFF_HAND);
        }
        shieldBlocking = player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND;
        return shieldBlocking;
    }

    /** Lowers the shield without moving it, allowing the main hand to attack during the counter window. */
    private static void stopShieldUse(LocalPlayer player) {
        if (player != null && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND) {
            player.stopUsingItem();
        }
        shieldBlocking = false;
    }

    /** Returns an automatically equipped shield to its original inventory slot after danger passes. */
    private static void restoreShield(Minecraft minecraft, LocalPlayer player) {
        stopShieldUse(player);
        if (shieldInventorySlot >= 0) {
            if (player == null) return;
            if (minecraft == null || minecraft.gameMode == null || minecraft.gui.screen() != null
                || !(player.containerMenu instanceof InventoryMenu)) {
                return;
            }

            ItemStack currentSource = player.getInventory().getItem(shieldInventorySlot);
            ItemStack currentOffhand = player.getOffhandItem();
            if (matchesStackSnapshot(currentSource, displacedShieldOffhand)
                && (currentOffhand.is(Items.SHIELD) || currentOffhand.isEmpty())) {
                int shieldMenuSlot = InventoryMenuSlotMapper.toMenuSlotId(shieldInventorySlot);
                if (shieldMenuSlot >= 0) {
                    minecraft.gameMode.handleContainerInput(
                        player.inventoryMenu.containerId,
                        shieldMenuSlot,
                        40,
                        ContainerInput.SWAP,
                        player
                    );
                }
            }
        }

        clearShieldSwapState();
    }

    private static void clearShieldSwapState() {
        shieldInventorySlot = -1;
        displacedShieldOffhand = ItemStack.EMPTY;
        shieldSwapOwner = null;
        shieldBlocking = false;
    }

    private static boolean isSafeToMelee(Mob threat) {
        if (threat == null) {
            return false;
        }

        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(threat.getType()).getPath();
        return !NON_MELEE_THREAT_IDS.contains(entityId);
    }

    private static boolean hasMeleeWeaponAvailable(Minecraft minecraft, LocalPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES))) {
                return true;
            }
        }

        if (minecraft.gui.screen() != null
            || minecraft.gameMode == null
            || !(player.containerMenu instanceof InventoryMenu)) {
            return false;
        }

        for (int slot = 9; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Strikes an already-reachable dangerous mob when no safe retreat destination exists.
     * This is a last-resort knockback action, not permission to chase the target.
     */
    private static boolean tryEmergencyKnockback(Minecraft minecraft, LocalPlayer player, Mob target) {
        if (minecraft == null || player == null || target == null || minecraft.gameMode == null
            || !target.isAlive() || target.isRemoved() || target.hurtTime > 0
            || player.distanceToSqr(target) > ATTACK_DISTANCE_SQUARED
            || !player.hasLineOfSight(target)) {
            return false;
        }

        selectWeapon(player);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        player.setSprinting(true);
        minecraft.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        player.setSprinting(false);
        return true;
    }

    private static void attackThreat(Minecraft minecraft, Mob target) {
        LocalPlayer player = minecraft.player;
        if (minecraft.gameMode == null || !target.isAlive()) return;

        selectWeapon(player);
        if (player.distanceToSqr(target) > ATTACK_DISTANCE_SQUARED
            || !player.hasLineOfSight(target)
            || player.getAttackStrengthScale(0.5F) < 1.0F) return;

        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        minecraft.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
    }

    private static void selectWeapon(LocalPlayer player) {
        Minecraft minecraft = Minecraft.getInstance();
        Inventory inventory = player.getInventory();
        if (originalSelectedSlot < 0) {
            originalSelectedSlot = inventory.getSelectedSlot();
        }

        int bestHotbarSlot = findBestWeaponSlot(inventory, 0, 9);
        int bestInventorySlot = -1;
        if (minecraft.gui.screen() == null && minecraft.gameMode != null
            && player.containerMenu instanceof InventoryMenu) {
            bestInventorySlot = findBestWeaponSlot(inventory, 9, 36);
        }

        int bestSlot = bestHotbarSlot;
        if (bestInventorySlot >= 9
            && (bestHotbarSlot < 0
                || getWeaponScore(inventory.getItem(bestInventorySlot)) > getWeaponScore(inventory.getItem(bestHotbarSlot)))) {
            int hotbarSlot = inventory.getSelectedSlot();
            weaponInventorySlot = bestInventorySlot;
            weaponHotbarSlot = hotbarSlot;
            displacedWeaponHotbarItem = inventory.getItem(hotbarSlot).copy();
            weaponSwapOwner = player;
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                bestInventorySlot,
                hotbarSlot,
                ContainerInput.SWAP,
                player
            );
            if (isWeapon(inventory.getItem(hotbarSlot))) {
                equippedWeaponItem = inventory.getItem(hotbarSlot).getItem();
                bestSlot = hotbarSlot;
            } else {
                restoreSelectedSlot(player);
                return;
            }
        }

        if (bestSlot >= 0) {
            inventory.setSelectedSlot(bestSlot);
            weaponSelectedSlot = bestSlot;
        }
    }

    private static int findBestWeaponSlot(Inventory inventory, int startSlot, int endSlot) {
        int bestSlot = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int slot = startSlot; slot < endSlot; slot++) {
            double score = getWeaponScore(inventory.getItem(slot));
            if (score > bestScore) {
                bestSlot = slot;
                bestScore = score;
            }
        }
        return bestSlot;
    }

    private static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES));
    }

    private static double getWeaponScore(ItemStack stack) {
        if (!isWeapon(stack)) return Double.NEGATIVE_INFINITY;

        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        double materialScore = switch (itemPath) {
            case "wooden_sword", "wooden_axe" -> 1.0D;
            case "stone_sword", "stone_axe" -> 2.0D;
            case "iron_sword", "iron_axe" -> 3.0D;
            case "golden_sword", "golden_axe" -> 2.5D;
            case "diamond_sword", "diamond_axe" -> 4.0D;
            case "netherite_sword", "netherite_axe" -> 5.0D;
            default -> 2.0D;
        };
        double weaponTypeScore = stack.is(ItemTags.SWORDS) ? 100.0D : 50.0D;
        double durabilityScore = stack.getMaxDamage() <= 0
            ? 1.0D
            : (double) (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage();
        return weaponTypeScore + materialScore * 10.0D + durabilityScore;
    }

    private static void restoreSelectedSlot(LocalPlayer player) {
        if (player == null) {
            // Preserve inventory-slot swaps until the next player object can validate and restore them.
            if (weaponInventorySlot >= 9) return;
            clearWeaponSwapState();
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.screen() != null) {
            return;
        }

        Inventory inventory = player.getInventory();
        if (weaponInventorySlot >= 9) {
            if (weaponHotbarSlot < 0
                || minecraft.gameMode == null
                || !(player.containerMenu instanceof InventoryMenu)) {
                return;
            }

            ItemStack currentSource = inventory.getItem(weaponInventorySlot);
            ItemStack currentHotbar = inventory.getItem(weaponHotbarSlot);
            if (matchesStackSnapshot(currentSource, displacedWeaponHotbarItem)
                && isWeapon(currentHotbar)
                && currentHotbar.getItem() == equippedWeaponItem) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    weaponInventorySlot,
                    weaponHotbarSlot,
                    ContainerInput.SWAP,
                    player
                );
            }
        }

        if (originalSelectedSlot >= 0
            && weaponSelectedSlot >= 0
            && inventory.getSelectedSlot() == weaponSelectedSlot) {
            inventory.setSelectedSlot(originalSelectedSlot);
        }

        clearWeaponSwapState();
    }

    private static void clearWeaponSwapState() {
        originalSelectedSlot = -1;
        weaponSelectedSlot = -1;
        weaponInventorySlot = -1;
        weaponHotbarSlot = -1;
        displacedWeaponHotbarItem = ItemStack.EMPTY;
        equippedWeaponItem = null;
        weaponSwapOwner = null;
    }

    private static void rebindCombatInventorySwaps(LocalPlayer player) {
        if (player == null) return;

        if (shieldInventorySlot >= 0 && shieldSwapOwner != player) {
            boolean slotValid = shieldInventorySlot < player.getInventory().getContainerSize()
                && matchesStackSnapshot(
                    player.getInventory().getItem(shieldInventorySlot),
                    displacedShieldOffhand
                );
            boolean offhandValid = player.getOffhandItem().is(Items.SHIELD)
                || player.getOffhandItem().isEmpty();
            if (slotValid && offhandValid) shieldSwapOwner = player;
            else clearShieldSwapState();
        }

        if (weaponInventorySlot >= 9 && weaponSwapOwner != player) {
            boolean slotsValid = weaponInventorySlot < player.getInventory().getContainerSize()
                && weaponHotbarSlot >= 0
                && weaponHotbarSlot < 9
                && matchesStackSnapshot(
                    player.getInventory().getItem(weaponInventorySlot),
                    displacedWeaponHotbarItem
                );
            ItemStack hotbarWeapon = slotsValid
                ? player.getInventory().getItem(weaponHotbarSlot)
                : ItemStack.EMPTY;
            if (slotsValid && isWeapon(hotbarWeapon) && hotbarWeapon.getItem() == equippedWeaponItem) {
                weaponSwapOwner = player;
            } else {
                clearWeaponSwapState();
            }
        }
    }

    private static boolean isRetreatPathActive() {
        if (registeredBaritone == null) {
            return false;
        }

        return registeredBaritone.getPathingBehavior().hasPath()
            || registeredBaritone.getPathingBehavior().getInProgress().isPresent();
    }

    private static BlockPos createRetreatGoal(LocalPlayer player, Mob threat) {
        return createSafeRetreatGoal(Minecraft.getInstance(), player, threat.position());
    }

    /** Returns nearby lava before the player's hitbox can clip its edge. */
    private static Vec3 findNearbyLavaPosition(Minecraft minecraft, LocalPlayer player) {
        BlockPos center = player.blockPosition();
        Vec3 nearest = null;
        double nearestDistance = LAVA_CLEARANCE_DISTANCE_SQUARED;
        for (int x = -3; x <= 3; x++) {
            for (int y = -1; y <= 2; y++) {
                for (int z = -3; z <= 3; z++) {
                    BlockPos position = center.offset(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)
                        || !minecraft.level.getFluidState(position).is(FluidTags.LAVA)) {
                        continue;
                    }

                    Vec3 hazardPosition = Vec3.atCenterOf(position);
                    double distance = player.distanceToSqr(hazardPosition);
                    if (distance <= nearestDistance) {
                        nearestDistance = distance;
                        nearest = hazardPosition;
                    }
                }
            }
        }

        return nearest;
    }

    private static Vec3 findNearestHazardPosition(Minecraft minecraft, LocalPlayer player) {
        BlockPos center = player.blockPosition();
        if (cachedHazardScanLevel == minecraft.level
            && cachedHazardScanCenter != null
            && center.distSqr(cachedHazardScanCenter) <= 4.0D
            && hazardScanCooldownTicks > 0) {
            hazardScanCooldownTicks--;
            if (cachedNearestHazardBlock == null) return null;
            if (minecraft.level.hasChunkAt(cachedNearestHazardBlock)) {
                BlockState cachedState = minecraft.level.getBlockState(cachedNearestHazardBlock);
                boolean cachedHazard = cachedState.getFluidState().is(FluidTags.LAVA)
                    || cachedState.is(Blocks.FIRE)
                    || cachedState.is(Blocks.SOUL_FIRE);
                if (cachedHazard && player.distanceToSqr(Vec3.atCenterOf(cachedNearestHazardBlock)) <= 100.0D) {
                    return Vec3.atCenterOf(cachedNearestHazardBlock);
                }
            }
        }

        BlockPos nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (int x = -8; x <= 8; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -8; z <= 8; z++) {
                    BlockPos position = center.offset(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)) continue;
                    BlockState state = minecraft.level.getBlockState(position);
                    boolean hazard = state.getFluidState().is(FluidTags.LAVA)
                        || state.is(Blocks.FIRE)
                        || state.is(Blocks.SOUL_FIRE);
                    if (!hazard) continue;

                    double distance = player.distanceToSqr(Vec3.atCenterOf(position));
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearest = position;
                    }
                }
            }
        }

        cachedHazardScanLevel = minecraft.level;
        cachedHazardScanCenter = center.immutable();
        cachedNearestHazardBlock = nearest;
        hazardScanCooldownTicks = 4;
        return nearest == null ? null : Vec3.atCenterOf(nearest);
    }

    /** Finds a safe standing destination that preserves extra clearance from nearby lava. */
    private static BlockPos createLavaClearanceGoal(Minecraft minecraft, LocalPlayer player, Vec3 lavaSource) {
        if (isCachedRetreatGoalValid(
            minecraft,
            player,
            cachedLavaGoalLevel,
            cachedLavaClearanceGoal,
            cachedLavaClearanceSource,
            lavaSource,
            true
        )) {
            return cachedLavaClearanceGoal;
        }
        if (cachedLavaClearanceGoal == null
            && cachedLavaFailureTicks > 0
            && cachedLavaGoalLevel == minecraft.level
            && cachedLavaFailureCenter != null
            && player.blockPosition().distSqr(cachedLavaFailureCenter) <= 1.0D
            && cachedLavaClearanceSource != null
            && cachedLavaClearanceSource.distanceToSqr(lavaSource) <= 16.0D) {
            cachedLavaFailureTicks--;
            return null;
        }

        Vec3 away = player.position().subtract(lavaSource);
        double horizontalLength = Math.sqrt(away.x * away.x + away.z * away.z);
        if (horizontalLength < 0.001D) {
            Vec3 motion = player.getDeltaMovement();
            away = new Vec3(motion.x, 0.0D, motion.z);
            horizontalLength = Math.sqrt(away.x * away.x + away.z * away.z);
        }
        if (horizontalLength < 0.001D) {
            Vec3 look = player.getLookAngle();
            away = new Vec3(-look.x, 0.0D, -look.z);
            horizontalLength = Math.sqrt(away.x * away.x + away.z * away.z);
        }
        if (horizontalLength < 0.001D) {
            double radians = Math.toRadians(player.getYRot());
            away = new Vec3(-Math.sin(radians), 0.0D, Math.cos(radians));
            horizontalLength = 1.0D;
        }

        double directionX = away.x / horizontalLength;
        double directionZ = away.z / horizontalLength;
        BlockPos nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (int distance = 1; distance <= 6; distance++) {
            for (int lateral = -3; lateral <= 3; lateral++) {
                int x = (int) Math.round(player.getX() + directionX * distance - directionZ * lateral);
                int z = (int) Math.round(player.getZ() + directionZ * distance + directionX * lateral);
                for (int vertical = 1; vertical >= -2; vertical--) {
                    BlockPos feet = BlockPos.containing(x, player.getY() + vertical, z);
                    BlockPos head = feet.above();
                    BlockPos floor = feet.below();
                    if (!minecraft.level.hasChunkAt(feet)
                        || !minecraft.level.hasChunkAt(head)
                        || !minecraft.level.hasChunkAt(floor)) continue;

                    Vec3 candidate = Vec3.atCenterOf(feet);
                    double minimumClearanceSquared = Math.max(
                        LAVA_GOAL_MINIMUM_CLEARANCE * LAVA_GOAL_MINIMUM_CLEARANCE,
                        player.position().distanceToSqr(lavaSource) + 4.0D
                    );
                    if (candidate.distanceToSqr(lavaSource) < minimumClearanceSquared) continue;
                    if (!isSafeRetreatDestination(minecraft, feet)) continue;

                    double playerDistance = player.distanceToSqr(candidate);
                    if (playerDistance < nearestDistance) {
                        nearestDistance = playerDistance;
                        nearest = feet;
                    }
                }
            }
        }

        cachedLavaGoalLevel = minecraft.level;
        cachedLavaClearanceGoal = nearest;
        cachedLavaClearanceSource = lavaSource;
        cachedLavaFailureTicks = nearest == null ? RETREAT_FAILURE_RETRY_INTERVAL_TICKS : 0;
        cachedLavaFailureCenter = nearest == null ? player.blockPosition().immutable() : null;
        return nearest;
    }

    private static BlockPos createSafeRetreatGoal(Minecraft minecraft, LocalPlayer player, Vec3 hazardSource) {
        // A destination is not useful when Baritone cannot calculate a path to it.
        // Cache that failed route briefly so the caller can use its emergency melee fallback.
        if (pauseProcess != null && pauseProcess.consumeRetreatRouteFailure()) {
            cachedRetreatGoalLevel = minecraft.level;
            cachedSafeRetreatGoal = null;
            cachedRetreatFailureCenter = player.blockPosition().immutable();
            cachedRetreatFailureTicks = RETREAT_FAILURE_RETRY_INTERVAL_TICKS;
        }

        if (isCachedRetreatGoalValid(
            minecraft,
            player,
            cachedRetreatGoalLevel,
            cachedSafeRetreatGoal,
            cachedRetreatSource,
            hazardSource,
            false
        )) {
            return cachedSafeRetreatGoal;
        }
        boolean sameFailureSource = (cachedRetreatSource == null && hazardSource == null)
            || (cachedRetreatSource != null && hazardSource != null
                && cachedRetreatSource.distanceToSqr(hazardSource) <= 16.0D);
        if (cachedSafeRetreatGoal == null
            && cachedRetreatFailureTicks > 0
            && cachedRetreatGoalLevel == minecraft.level
            && cachedRetreatFailureCenter != null
            && player.blockPosition().distSqr(cachedRetreatFailureCenter) <= 1.0D
            && sameFailureSource) {
            cachedRetreatFailureTicks--;
            return null;
        }

        Vec3 away = hazardSource == null
            ? player.getDeltaMovement()
            : player.position().subtract(hazardSource);
        double horizontalLength = Math.sqrt(away.x * away.x + away.z * away.z);
        if (horizontalLength < 0.001D) {
            Vec3 look = player.getLookAngle();
            away = new Vec3(look.x, 0.0D, look.z);
            horizontalLength = Math.sqrt(away.x * away.x + away.z * away.z);
        }
        if (horizontalLength < 0.001D) {
            double radians = Math.toRadians(player.getYRot());
            away = new Vec3(-Math.sin(radians), 0.0D, Math.cos(radians));
            horizontalLength = 1.0D;
        }

        double directionX = away.x / horizontalLength;
        double directionZ = away.z / horizontalLength;
        for (int distance = 8; distance <= 20; distance += 4) {
            for (int lateral = -6; lateral <= 6; lateral += 2) {
                int x = (int) Math.round(player.getX() + directionX * distance - directionZ * lateral);
                int z = (int) Math.round(player.getZ() + directionZ * distance + directionX * lateral);
                for (int vertical = 1; vertical >= -2; vertical--) {
                    BlockPos feet = BlockPos.containing(x, player.getY() + vertical, z);
                    BlockPos head = feet.above();
                    BlockPos floor = feet.below();
                    if (!minecraft.level.hasChunkAt(feet)
                        || !minecraft.level.hasChunkAt(head)
                        || !minecraft.level.hasChunkAt(floor)) {
                        continue;
                    }
                    if (isSafeRetreatDestination(minecraft, feet)) {
                        cachedRetreatGoalLevel = minecraft.level;
                        cachedSafeRetreatGoal = feet;
                        cachedRetreatSource = hazardSource;
                        cachedRetreatFailureTicks = 0;
                        cachedRetreatFailureCenter = null;
                        return feet;
                    }
                }
            }
        }

        cachedRetreatGoalLevel = minecraft.level;
        cachedSafeRetreatGoal = null;
        cachedRetreatSource = hazardSource;
        cachedRetreatFailureCenter = player.blockPosition().immutable();
        cachedRetreatFailureTicks = RETREAT_FAILURE_RETRY_INTERVAL_TICKS;
        return null;
    }

    private static boolean isCachedRetreatGoalValid(
        Minecraft minecraft,
        LocalPlayer player,
        Level cachedLevel,
        BlockPos cachedGoal,
        Vec3 cachedSource,
        Vec3 currentSource,
        boolean requireLavaClearance
    ) {
        if (minecraft == null || minecraft.level == null || player == null
            || cachedGoal == null
            || (cachedSource == null) != (currentSource == null)
            || cachedLevel != minecraft.level
            || (cachedSource != null && cachedSource.distanceToSqr(currentSource) > 16.0D)
            || player.blockPosition().equals(cachedGoal)
            || !isSafeRetreatDestination(minecraft, cachedGoal)) {
            return false;
        }

        if (currentSource == null) return true;

        Vec3 destination = Vec3.atCenterOf(cachedGoal);
        double playerDistanceFromHazard = player.position().distanceToSqr(currentSource);
        if (requireLavaClearance) {
            double minimumClearanceSquared = Math.max(
                LAVA_GOAL_MINIMUM_CLEARANCE * LAVA_GOAL_MINIMUM_CLEARANCE,
                playerDistanceFromHazard + 4.0D
            );
            return destination.distanceToSqr(currentSource) >= minimumClearanceSquared;
        }

        return destination.distanceToSqr(currentSource) >= playerDistanceFromHazard + 4.0D;
    }

    private static boolean isSafeRetreatDestination(Minecraft minecraft, BlockPos feet) {
        if (minecraft == null || minecraft.level == null || feet == null) return false;
        BlockPos head = feet.above();
        BlockPos floor = feet.below();
        if (!minecraft.level.hasChunkAt(feet)
            || !minecraft.level.hasChunkAt(head)
            || !minecraft.level.hasChunkAt(floor)) {
            return false;
        }

        BlockState feetState = minecraft.level.getBlockState(feet);
        BlockState headState = minecraft.level.getBlockState(head);
        BlockState floorState = minecraft.level.getBlockState(floor);
        return feetState.getCollisionShape(minecraft.level, feet).isEmpty()
            && headState.getCollisionShape(minecraft.level, head).isEmpty()
            && feetState.getFluidState().isEmpty()
            && headState.getFluidState().isEmpty()
            && floorState.getFluidState().isEmpty()
            && !feetState.hasBlockEntity()
            && !headState.hasBlockEntity()
            && !floorState.hasBlockEntity()
            && !(floorState.getBlock() instanceof FallingBlock)
            && !isDangerousRetreatSupport(floorState)
            && !floorState.getCollisionShape(minecraft.level, floor).isEmpty()
            && hasSafeHazardClearance(minecraft, feet);
    }

    private static void clearRetreatGoalCaches() {
        cachedLavaGoalLevel = null;
        cachedLavaClearanceGoal = null;
        cachedLavaClearanceSource = null;
        cachedLavaFailureCenter = null;
        cachedLavaFailureTicks = 0;
        cachedRetreatGoalLevel = null;
        cachedSafeRetreatGoal = null;
        cachedRetreatSource = null;
        cachedRetreatFailureCenter = null;
        cachedRetreatFailureTicks = 0;
        cachedHazardScanLevel = null;
        cachedHazardScanCenter = null;
        cachedNearestHazardBlock = null;
        hazardScanCooldownTicks = 0;
    }

    /** Rejects retreat positions with damaging blocks or lava inside the player's immediate footprint. */
    private static boolean hasSafeHazardClearance(Minecraft minecraft, BlockPos feet) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    BlockPos position = feet.offset(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)) return false;
                    if (position.equals(feet.below())) continue;
                    BlockState state = minecraft.level.getBlockState(position);
                    if (state.getFluidState().is(FluidTags.LAVA) || isDangerousRetreatSupport(state)) return false;
                }
            }
        }
        return true;
    }

    private static void addHazardBlocks(List<net.minecraft.world.level.block.Block> blocks) {
        for (net.minecraft.world.level.block.Block block : new net.minecraft.world.level.block.Block[] {
            Blocks.LAVA, Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE,
            Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.WITHER_ROSE, Blocks.SWEET_BERRY_BUSH,
            Blocks.POWDER_SNOW, Blocks.POINTED_DRIPSTONE, Blocks.RESPAWN_ANCHOR, Blocks.TNT,
            Blocks.END_PORTAL, Blocks.END_GATEWAY, Blocks.NETHER_PORTAL
        }) {
            if (!blocks.contains(block)) blocks.add(block);
        }
    }

    private static boolean isDangerousRetreatSupport(BlockState state) {
        return state.is(Blocks.CACTUS)
            || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE)
            || state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.WITHER_ROSE)
            || state.is(Blocks.SWEET_BERRY_BUSH)
            || state.is(Blocks.POWDER_SNOW)
            || state.is(Blocks.POINTED_DRIPSTONE)
            || state.is(Blocks.RESPAWN_ANCHOR)
            || state.is(Blocks.TNT);
    }

    private static void stopAutoEatingForThreat(Minecraft minecraft) {
        if (SurvivalController.isAutoEatingActive()) {
            SurvivalController.stopAutoEatingForSafety(minecraft);
        }
        if (BaritoneFeatureController.isAutoEatingActive()) {
            BaritoneFeatureController.stopAutoEating(minecraft);
        }
    }

    private static String message(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static final class ThreatPauseProcess implements IBaritoneProcess {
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
                    retryCooldownTicks = RETREAT_PATH_RETRY_INTERVAL_TICKS;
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

            boolean pathActive = registeredBaritone != null
                && (registeredBaritone.getPathingBehavior().hasPath()
                    || registeredBaritone.getPathingBehavior().getInProgress().isPresent());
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
}
