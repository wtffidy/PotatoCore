package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.inventory.ItemStackSnapshotMatcher;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;
import com.tato.potatocraft.fabric.client.inventory.InventoryMenuSlotMapper;

import com.mojang.logging.LogUtils;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;

import org.slf4j.Logger;

/** Protects active automation from nearby hostiles without destroying its current Baritone process. */
public final class ThreatHandlingController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double ATTACK_DISTANCE_SQUARED = 3.0D * 3.0D;
    private static final int OFFHAND_CONTAINER_SLOT = 40;
    static final int RETREAT_PATH_RETRY_INTERVAL_TICKS = 40;
    private static final double SCREEN_INTERRUPT_DISTANCE_SQUARED = 6.0D * 6.0D;
    private static final double CRITICAL_HEALTH_RETREAT_DISTANCE_SQUARED = 10.0D * 10.0D;
    private static final int SHIELD_SWAP_CONFIRM_TIMEOUT_TICKS = 10;
    private static final int SHIELD_USE_RETRY_INTERVAL_TICKS = 4;
    private static final int SHIELD_USE_MAX_WAIT_TICKS = 8;
    private static final int RETREAT_REPLAN_INTERVAL_TICKS = 60;
    private static final int RETREAT_FAILURE_RETRY_INTERVAL_TICKS = 10;
    private static final int BARITONE_MOB_AVOIDANCE_RADIUS = 1;
    private enum ThreatKind {
        CREEPER,
        RANGED_SHIELD,
        RANGED_PRIORITY,
        DANGEROUS_NON_MELEE,
        MELEE_UNSAFE,
        MELEE_SAFE
    }

    // Entity types are stable for the lifetime of the client, so registry IDs are resolved once.
    private static final Map<EntityType<?>, ThreatKind> THREAT_KIND_CACHE = new HashMap<>();

    private static IBaritone registeredBaritone;
    private static ThreatPauseProcess pauseProcess;
    private static Mob currentThreat;
    private static List<Mob> pressuringHostiles = List.of();
    private static Level cachedThreatScanLevel;
    private static LocalPlayer cachedThreatScanPlayer;
    private static long cachedThreatScanGameTime = Long.MIN_VALUE;
    private static List<Mob> cachedThreatScanEntities = List.of();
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
    private static PlayerIdentitySnapshot weaponSwapOwner;
    private static int shieldInventorySlot = -1;
    private static int shieldSwapPendingTicks;
    private static int shieldUsePendingTicks;
    private static ItemStack displacedShieldOffhand = ItemStack.EMPTY;
    private static PlayerIdentitySnapshot shieldSwapOwner;
    private static boolean shieldBlocking;
    private static boolean weaponSwapMismatchLogged;
    private static boolean tickExceptionLogged;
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
    private static List<Block> originalBlocksToAvoid = List.of();
    private static List<Block> combatBlocksToAvoid = List.of();
    private static volatile String status = "Idle";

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
            // Consume Baritone route failures in the tick flow, not inside a goal getter.
            if (pauseProcess.consumeRetreatRouteFailure()) {
                cachedRetreatGoalLevel = minecraft.level;
                cachedSafeRetreatGoal = null;
                cachedRetreatFailureCenter = player.blockPosition().immutable();
                cachedRetreatFailureTicks = RETREAT_FAILURE_RETRY_INTERVAL_TICKS;
            }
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
                // Baritone cannot route a mounted vehicle through an emergency escape goal.
                // Dismount first so the higher-priority retreat process can take real control.
                if (player.isPassenger()) player.stopRiding();
                stopAutoEatingForThreat(minecraft);
                currentThreat = refreshThreat(minecraft);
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
                    currentThreat = refreshThreat(minecraft);
                    List<Mob> nearbyPressures = pressuringHostiles;
                    if (currentThreat == null && !nearbyPressures.isEmpty()) {
                        currentThreat = nearbyPressures.stream()
                            .min(Comparator.comparingDouble(player::distanceToSqr))
                            .orElse(null);
                        currentThreatLockTicks = currentThreat == null ? 0 : 16;
                    }
                    boolean immediateThreat = (currentThreat != null
                        && (player.distanceToSqr(currentThreat) <= SCREEN_INTERRUPT_DISTANCE_SQUARED
                            || currentThreat.getTarget() == player
                            || isEmergencyRetreatThreat(currentThreat)))
                        || !nearbyPressures.isEmpty();

                    if (immediateThreat) {
                        minecraft.gui.setScreen(null);
                    } else {
                        releaseCombatControl(minecraft, player, "Paused while a screen is open; no immediate hostile nearby");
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
            currentThreat = refreshThreat(minecraft);
            if (currentThreat != null) stopAutoEatingForThreat(minecraft);

            // Creeper explosions are shield-blockable in Java. Raise the shield as soon as
            // the fuse starts so the five-tick blocking delay has time to finish.
            if (shouldBlockCreeperExplosion(minecraft, player, currentThreat) && holdShield(minecraft, player)) {
                pauseProcess.setCombatGoal(null);
                pauseProcess.setRetreatGoal(null);
                pauseProcess.setActive(true);
                retreating = false;
                groupRetreating = false;
                groupRetreatGoal = null;
                groupRetreatRefreshTicks = 0;
                restoreCombatMovementProfile();
                restoreSelectedSlot(player);
                status = "Shielding against creeper explosion";
                return;
            }
            // At critical health, create distance from any immediate hostile instead
            // of trying to win a fight on the way home. The saved Home route resumes
            // automatically once the hostile leaves the immediate safety radius.
            if (SurvivalController.isCriticalHealthMode()) {
                boolean immediateThreat = currentThreat != null
                    && currentThreat.isAlive()
                    && (currentThreat.getTarget() == player
                        || player.distanceToSqr(currentThreat) <= CRITICAL_HEALTH_RETREAT_DISTANCE_SQUARED);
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

                releaseCombatControl(minecraft, player, SurvivalController.getStatus());
                return;
            }

            boolean recoveryActive = DeathRecoveryController.isRunning();
            boolean emergencyRetreatRequired = ClientConfig.threatEmergencyRetreatEnabled
                && currentThreat != null
                && (isCreeperThreat(currentThreat) || !isSafeToMelee(currentThreat));
            if (!emergencyRetreatRequired && !groupRetreating) {
                pauseProcess.setRetreatGoal(null);
                retreating = false;
            }

            // Two hostile mobs pressuring the player are an outnumbered situation even when the nearest one is melee-safe.
            if (ClientConfig.threatEmergencyRetreatEnabled && pressuringHostiles.size() >= 2
                && currentThreat != null) {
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
                releaseCombatControl(minecraft, player, "Area clear");
                return;
            }

            double distanceSquared = player.distanceToSqr(currentThreat);
            boolean rangedThreat = shouldUseShield(minecraft, player, currentThreat);
            if (rangedThreat) {
                // Select the melee weapon before raising the offhand shield. Waiting until
                // striking distance leaves mining's pickaxe selected throughout the approach.
                selectWeapon(player);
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
                        // Keep the interrupted mining process paused while the shield is raised.
                        // Releasing it here lets Baritone immediately reselect its pickaxe.
                        pauseProcess.setCombatGoal(null);
                        pauseProcess.setActive(true);
                        restoreCombatMovementProfile();
                    }
                    status = !shieldBlocking
                        ? "Equipping shield against " + currentThreat.getName().getString()
                        : closingBehindShield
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
                && isHostileThreat(currentThreat, player)
                && (wasRecentlyAttackedBy(player, currentThreat)
                    || miningDefense
                    || (ClientConfig.threatAutoDefenseEnabled && isSafeToMelee(currentThreat))
                    || (!isMiningAutomationActive() && isAutomationDefenseActive())
                    || (ClientConfig.threatAfkProtectionEnabled && isSafeToMelee(currentThreat))
                    || currentThreat.getTarget() == player)
                && distanceSquared <= getThreatDetectionRadiusSquared();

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

            pauseProcess.setActive(shouldEngage);
            pauseProcess.setCombatGoal(shouldEngage && !canAttack ? currentThreat.blockPosition() : null);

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
            if (!tickExceptionLogged) {
                LOGGER.error("Threat handling tick failed; releasing temporary combat control.", exception);
                tickExceptionLogged = true;
            }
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

    /** Returns whether the combat controller currently owns Baritone and the held weapon. */
    public static boolean isCombatControlActive() {
        return currentThreat != null
            && currentThreat.isAlive()
            && pauseProcess != null
            && pauseProcess.isActive()
            && !retreating
            && !hazardRetreating
            && !groupRetreating;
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
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        restoreSelectedSlot(player);
        restoreShield(minecraft, player);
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
        clearRetreatGoalCaches();
        status = "Idle";
    }

    private static void disable(Minecraft minecraft) {
        // Reuse the full cleanup path so disable and reset cannot drift apart.
        reset();
        status = "Disabled";
    }

    private static void releaseCombatControl(Minecraft minecraft, LocalPlayer player, String nextStatus) {
        pauseProcess.setActive(false);
        pauseProcess.setRetreatGoal(null);
        pauseProcess.setCombatGoal(null);
        restoreCombatMovementProfile();
        retreating = false;
        groupRetreating = false;
        groupRetreatGoal = null;
        restoreSelectedSlot(player);
        restoreShield(minecraft, player);
        status = nextStatus;
    }

    private static void ensurePauseProcess() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (registeredBaritone == baritone && pauseProcess != null) {
            return;
        }

        registeredBaritone = baritone;
        pauseProcess = new ThreatPauseProcess(baritone);
        baritone.getPathingControlManager().registerProcess(pauseProcess);
    }

    private static void applyPathingAvoidance() {
        if (!ClientConfig.threatAvoidanceEnabled) {
            restorePathingAvoidance();
            return;
        }

        Settings settings = BaritoneAPI.getSettings();
        captureAvoidanceSettings(settings);

        settings.avoidance.value = true;
        settings.mobAvoidanceCoefficient.value = 0.75D;
        // Keep Baritone's passive mob avoidance local and low-cost. Immediate danger is
        // handled by the explicit retreat process instead of steering around every mob.
        settings.mobAvoidanceRadius.value = BARITONE_MOB_AVOIDANCE_RADIUS;
    }

    private static void applyCombatPathingAvoidance() {
        Settings settings = BaritoneAPI.getSettings();
        captureAvoidanceSettings(settings);

        // Do not steer away from the mob the combat process is actively pursuing.
        settings.avoidance.value = true;
        settings.mobAvoidanceCoefficient.value = 0.0D;
        settings.mobAvoidanceRadius.value = 0;
    }

    private static void captureAvoidanceSettings(Settings settings) {
        if (settingsCaptured) return;
        originalAvoidance = settings.avoidance.value;
        originalMobAvoidanceCoefficient = settings.mobAvoidanceCoefficient.value;
        originalMobAvoidanceRadius = settings.mobAvoidanceRadius.value;
        settingsCaptured = true;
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
        if (!combatSettingsCaptured) {
            originalAllowBreak = settings.allowBreak.value;
            originalAllowParkour = settings.allowParkour.value;
            originalAllowParkourAscend = settings.allowParkourAscend.value;
            originalAllowSprint = settings.allowSprint.value;
            originalAllowDownward = settings.allowDownward.value;
            originalAllowWaterBucketFall = settings.allowWaterBucketFall.value;
            originalAssumeWalkOnLava = settings.assumeWalkOnLava.value;
            originalMaxFallHeightNoWater = settings.maxFallHeightNoWater.value;
            originalBlocksToAvoid = List.copyOf(settings.blocksToAvoid.value);
            ArrayList<Block> combatAvoidBlocks = new ArrayList<>(originalBlocksToAvoid);
            addHazardBlocks(combatAvoidBlocks);
            combatBlocksToAvoid = List.copyOf(combatAvoidBlocks);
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

        // Reuse the immutable combat snapshot instead of rebuilding the hazard list every tick.
        settings.blocksToAvoid.value = combatBlocksToAvoid;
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
        combatBlocksToAvoid = List.of();
    }

    /** Releases temporary overrides before a guarded Baritone profile is replaced. */
    public static void releaseCombatMovementProfileForProfileChange() {
        restoreCombatMovementProfile();
    }

    private static Mob refreshThreat(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        List<Mob> nearbyMobs = getNearbyMobsForCurrentTick(minecraft, player);
        double currentThreatRangeSquared = getThreatDetectionRadiusSquared();
        if (currentThreat != null && (!currentThreat.isAlive() || currentThreat.isRemoved()
            || player.distanceToSqr(currentThreat) > currentThreatRangeSquared)) {
            currentThreat = null;
            currentThreatLockTicks = 0;
        }

        if (recentAttackerTicks > 0) recentAttackerTicks--;
        Mob detectedAttacker = getRecentAttacker(player, nearbyMobs);
        if (detectedAttacker != null) {
            lastDamagingMob = detectedAttacker;
            recentAttackerTicks = 20;
        }

        pressuringHostiles = findPressuringHostiles(player, nearbyMobs);

        // Proximity alone is enough to evade a creeper, even when terrain blocks line of sight.
        // A nearby creeper always outranks the mob that most recently dealt damage.
        Mob nearbyCreeper = nearbyMobs.stream()
            .filter(mob -> isCreeperThreat(mob)
                && player.distanceToSqr(mob) <= getThreatDetectionRadiusSquared())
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

        if (threatScanCooldownTicks <= 0) {
            Mob selectedThreat = findThreat(player, nearbyMobs);
            if (selectedThreat == null) {
                currentThreat = null;
                currentThreatLockTicks = 0;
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

    private static double getThreatDetectionRadiusSquared() {
        double radius = Math.max(4, Math.min(32, ClientConfig.threatDetectionRadius));
        return radius * radius;
    }

    private static Mob getRecentAttacker(LocalPlayer player, List<Mob> nearbyMobs) {
        if (player == null || player.hurtTime <= 0) return null;
        if (player.getLastHurtByMob() instanceof Mob attacker && isValidRecentAttacker(player, attacker)) return attacker;

        // The local client may omit the attacker reference; resolve a nearby hostile from the tick snapshot.
        double reactionDistanceSquared = getThreatDetectionRadiusSquared();
        return nearbyMobs.stream()
            .filter(mob -> (mob instanceof Enemy || mob.getTarget() == player)
                && player.distanceToSqr(mob) <= reactionDistanceSquared)
            .min(Comparator.<Mob>comparingInt(mob -> mob.getTarget() == player ? 0 : isCreeperThreat(mob) ? 1 : 2)
                .thenComparingDouble(player::distanceToSqr))
            .orElse(null);
    }

    private static boolean isValidRecentAttacker(LocalPlayer player, Mob attacker) {
        if (player == null || attacker == null || !attacker.isAlive() || attacker.isRemoved()) {
            return false;
        }

        return player.distanceToSqr(attacker) <= getThreatDetectionRadiusSquared();
    }

    private static boolean wasRecentlyAttackedBy(LocalPlayer player, Mob threat) {
        return player != null && threat != null
            && ((player.hurtTime > 0 && player.getLastHurtByMob() == threat)
                || (lastDamagingMob == threat && recentAttackerTicks > 0));
    }

    private static Mob findThreat(LocalPlayer player, List<Mob> nearbyMobs) {
        double radiusSquared = getThreatDetectionRadiusSquared();
        Mob recentAttacker = recentAttackerTicks > 0 && isValidRecentAttacker(player, lastDamagingMob)
            ? lastDamagingMob
            : null;

        return nearbyMobs.stream()
            .filter(mob -> player.distanceToSqr(mob) <= radiusSquared
                && (mob == recentAttacker
                    || (mob.getTarget() == player && (ClientConfig.threatAutoDefenseEnabled
                        || ClientConfig.threatAfkProtectionEnabled || isAutomationDefenseActive()))
                    || (isAutomationDefenseActive()
                        && (!isMiningAutomationActive() || isCloseMiningThreat(player, mob)
                            || mob.getTarget() == player || isCreeperThreat(mob))
                        && (isEmergencyRetreatThreat(mob) || mob instanceof Enemy))
                    || (ClientConfig.threatAutoDefenseEnabled && mob instanceof Enemy
                        && (isSafeToMelee(mob) || isEmergencyRetreatThreat(mob)))
                    || (ClientConfig.threatAfkProtectionEnabled && mob instanceof Enemy && isSafeToMelee(mob))
                    || (isMiningAutomationActive() && isCloseMiningThreat(player, mob)))
            )
            .min(Comparator.<Mob>comparingInt(mob -> mob == recentAttacker ? -1 : getThreatPriority(player, mob))
                .thenComparingDouble(player::distanceToSqr))
            .orElse(null);
    }

    private static List<Mob> findPressuringHostiles(LocalPlayer player, List<Mob> nearbyMobs) {
        return nearbyMobs.stream()
            .filter(mob -> {
                double distanceSquared = player.distanceToSqr(mob);
                double radiusSquared = getThreatDetectionRadiusSquared();
                double closeDistance = Math.min(5.0D, ClientConfig.threatDetectionRadius);
                return distanceSquared <= radiusSquared
                    && (mob.getTarget() == player
                        || (mob instanceof Enemy && distanceSquared <= closeDistance * closeDistance));
            })
            .toList();
    }

    private static List<Mob> getNearbyMobsForCurrentTick(Minecraft minecraft, LocalPlayer player) {
        long gameTime = minecraft.level.getGameTime();
        if (cachedThreatScanLevel != minecraft.level
            || cachedThreatScanPlayer != player
            || cachedThreatScanGameTime != gameTime) {
            double scanRadius = ClientConfig.threatDetectionRadius;
            double scanRadiusSquared = scanRadius * scanRadius;
            cachedThreatScanEntities = minecraft.level.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(scanRadius),
                mob -> mob.isAlive() && !mob.isRemoved() && player.distanceToSqr(mob) <= scanRadiusSquared
            );
            cachedThreatScanLevel = minecraft.level;
            cachedThreatScanPlayer = player;
            cachedThreatScanGameTime = gameTime;
        }
        return cachedThreatScanEntities;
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

    private static boolean isHostileThreat(Mob mob, LocalPlayer player) {
        return mob != null && player != null && mob.isAlive() && !mob.isRemoved()
            && (mob instanceof Enemy || mob.getTarget() == player || (mob == lastDamagingMob && recentAttackerTicks > 0));
    }

    private static boolean isAutomationDefenseActive() {
        return ClientConfig.threatAutoDefenseEnabled
            && (AutonomousGatheringController.isRunning() || BaritoneFeatureController.isAutomationActive());
    }

    private static boolean isMiningAutomationActive() {
        return AutonomousGatheringController.isMiningActive() || BaritoneFeatureController.isMiningFeatureActive();
    }

    /** Identifies creepers and ranged hostiles that must trigger a retreat even outside mining. */
    private static boolean isEmergencyRetreatThreat(Mob mob) {
        if (!(mob instanceof Enemy)) return false;
        ThreatKind kind = getThreatKind(mob);
        return kind == ThreatKind.CREEPER || kind == ThreatKind.RANGED_SHIELD
            || kind == ThreatKind.RANGED_PRIORITY || kind == ThreatKind.DANGEROUS_NON_MELEE;
    }

    /** Creepers must be escaped rather than pursued by the melee combat controller. */
    private static boolean isCreeperThreat(Mob mob) {
        return mob != null && getThreatKind(mob) == ThreatKind.CREEPER;
    }

    private static ThreatKind getThreatKind(Mob mob) {
        return THREAT_KIND_CACHE.computeIfAbsent(mob.getType(), type -> {
            String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
            return switch (entityId) {
                case "creeper" -> ThreatKind.CREEPER;
                case "skeleton", "stray", "bogged", "pillager" -> ThreatKind.RANGED_SHIELD;
                case "witch", "evoker", "ghast", "blaze" -> ThreatKind.RANGED_PRIORITY;
                case "breeze", "shulker", "guardian", "elder_guardian", "warden", "wither",
                    "ender_dragon", "ravager", "wither_skeleton", "vindicator", "piglin_brute",
                    "hoglin", "zoglin", "phantom", "vex" -> ThreatKind.DANGEROUS_NON_MELEE;
                case "enderman" -> ThreatKind.MELEE_UNSAFE;
                case "zombie", "husk", "drowned", "spider", "cave_spider", "zombified_piglin", "piglin",
                    "slime", "magma_cube", "silverfish", "endermite" -> ThreatKind.MELEE_SAFE;
                // Unknown hostile/modded entities are treated conservatively until explicitly classified.
                default -> ThreatKind.DANGEROUS_NON_MELEE;
            };
        });
    }

    /** Identifies hostiles close enough to interrupt mining without reacting to every nearby mob. */
    private static boolean isCloseMiningThreat(LocalPlayer player, Mob mob) {
        if (!(mob instanceof Enemy) && mob.getTarget() != player) return false;

        double distanceSquared = player.distanceToSqr(mob);
        double triggerDistance = getMiningRetreatTriggerDistanceSquared(mob);
        return distanceSquared <= triggerDistance;
    }

    /** Returns the distance at which mining should yield to an immediate hostile threat. */
    private static double getMiningRetreatTriggerDistanceSquared(Mob threat) {
        return getThreatDetectionRadiusSquared();
    }

    /** Prioritizes active attackers and ranged threats so a nearby mob cannot hide a skeleton behind it. */
    private static int getThreatPriority(LocalPlayer player, Mob threat) {
        ThreatKind kind = getThreatKind(threat);
        if (kind == ThreatKind.CREEPER) return 0;
        if (threat.getTarget() == player) return 1;
        return kind == ThreatKind.RANGED_SHIELD || kind == ThreatKind.RANGED_PRIORITY ? 2 : 3;
    }

    /** Uses a shield against a visible ranged attacker while preserving the mining task. */
    private static boolean shouldUseShield(Minecraft minecraft, LocalPlayer player, Mob threat) {
        if (minecraft.gameMode == null || threat == null || !threat.isAlive()
            || !player.hasLineOfSight(threat)) return false;
        if (getThreatKind(threat) != ThreatKind.RANGED_SHIELD) return false;
        return (player.getOffhandItem().is(Items.SHIELD) || findShieldSlot(player) >= 0)
            && player.distanceToSqr(threat) <= getThreatDetectionRadiusSquared()
            && (threat.getTarget() == player
                || wasRecentlyAttackedBy(player, threat)
                || ClientConfig.threatAutoDefenseEnabled
                || (isAutomationDefenseActive() && !isMiningAutomationActive())
                || (isMiningAutomationActive() && isCloseMiningThreat(player, threat)));
    }

    private static int findShieldSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (player.getInventory().getItem(slot).is(Items.SHIELD)) return slot;
        }
        return -1;
    }

    /** Keeps Auto Totem from replacing the shield while a priming creeper is being blocked. */
    public static boolean isShieldBlockingAgainstCreeper() {
        return shieldBlocking && currentThreat instanceof Creeper;
    }

    /** Keeps Auto Totem from replacing a shield while a ranged hostile is being blocked. */
    public static boolean isShieldProtectingAgainstRangedThreat() {
        return currentThreat != null
            && currentThreat.isAlive()
            && getThreatKind(currentThreat) == ThreatKind.RANGED_SHIELD
            && (shieldBlocking || shieldInventorySlot >= 0);
    }

    /** Raises a shield when a visible creeper begins its fuse and can reach the player. */
    private static boolean shouldBlockCreeperExplosion(Minecraft minecraft, LocalPlayer player, Mob threat) {
        if (minecraft == null || minecraft.gameMode == null || player == null
            || !(threat instanceof Creeper creeper) || !creeper.isAlive()
            || !player.hasLineOfSight(creeper)
            || player.distanceToSqr(creeper) > getThreatDetectionRadiusSquared()) {
            return false;
        }

        return (creeper.getSwellDir() > 0 || creeper.isIgnited())
            && (player.getOffhandItem().is(Items.SHIELD) || findShieldSlot(player) >= 0);
    }

    /** Equips a shield from the inventory into the offhand and raises it toward the ranged threat. */
    private static boolean holdShield(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.gameMode == null || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof InventoryMenu)) return false;

        if (!player.getOffhandItem().is(Items.SHIELD)) {
            if (shieldInventorySlot < 0) {
                shieldInventorySlot = findShieldSlot(player);
                if (shieldInventorySlot < 0) return false;

                // Submit the swap once, then wait for the server-confirmed offhand state.
                // Reissuing SWAP every tick can put the shield straight back into the inventory.
                displacedShieldOffhand = player.getOffhandItem().copy();
                shieldSwapOwner = PlayerIdentitySnapshot.capture(player);
                int shieldMenuSlot = InventoryMenuSlotMapper.toMenuSlotId(shieldInventorySlot);
                if (shieldMenuSlot < 0) {
                    clearShieldSwapState();
                    return false;
                }
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    shieldMenuSlot,
                    OFFHAND_CONTAINER_SLOT,
                    ContainerInput.SWAP,
                    player
                );
                shieldSwapPendingTicks = 0;
            }

            if (!player.getOffhandItem().is(Items.SHIELD)) {
                if (++shieldSwapPendingTicks >= SHIELD_SWAP_CONFIRM_TIMEOUT_TICKS) {
                    status = "Shield swap was not confirmed by the server";
                    return false;
                }
                status = "Waiting for the shield swap to be confirmed";
                shieldBlocking = false;
                return true;
            }
        }

        shieldSwapPendingTicks = 0;
        if (player.isUsingItem() && player.getUsedItemHand() != InteractionHand.OFF_HAND) {
            player.stopUsingItem();
        }
        player.lookAt(EntityAnchorArgument.Anchor.EYES, currentThreat.getEyePosition());
        if (!player.isUsingItem() || player.getUsedItemHand() != InteractionHand.OFF_HAND) {
            if (shieldUsePendingTicks == 0 || shieldUsePendingTicks >= SHIELD_USE_RETRY_INTERVAL_TICKS) {
                if (shieldUsePendingTicks >= SHIELD_USE_MAX_WAIT_TICKS) {
                    status = "Shield blocking input was not accepted";
                    shieldUsePendingTicks = 0;
                    return false;
                }
                minecraft.gameMode.useItem(player, InteractionHand.OFF_HAND);
            }
            shieldUsePendingTicks++;
        }

        shieldBlocking = player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND;
        if (!shieldBlocking) {
            status = "Waiting for shield blocking to start";
            return true;
        }

        shieldUsePendingTicks = 0;
        return true;
    }

    /** Lowers the shield without moving it, allowing the main hand to attack during the counter window. */
    private static void stopShieldUse(LocalPlayer player) {
        if (player != null && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND) {
            player.stopUsingItem();
        }
        shieldBlocking = false;
        shieldUsePendingTicks = 0;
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
            if (ItemStackSnapshotMatcher.matches(currentSource, displacedShieldOffhand)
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
        shieldSwapPendingTicks = 0;
        shieldUsePendingTicks = 0;
        shieldBlocking = false;
    }

    private static boolean isSafeToMelee(Mob threat) {
        if (threat == null) {
            return false;
        }

        return getThreatKind(threat) == ThreatKind.MELEE_SAFE;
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
        // Check cooldown after equipping because weapon attack speed changes the cooldown scale.
        if (player.getAttackStrengthScale(0.5F) < 1.0F) return false;
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        boolean wasSprinting = player.isSprinting();
        try {
            player.setSprinting(true);
            minecraft.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), true);
        } finally {
            // Restore the player's prior movement state instead of always disabling sprint.
            player.setSprinting(wasSprinting);
        }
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
        // Keep the existing source/displaced-item snapshot intact until that swap is restored.
        if (weaponInventorySlot >= 9) return;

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
            int hotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "combat-weapon");
            if (hotbarSlot >= 0) {
                weaponInventorySlot = bestInventorySlot;
                weaponHotbarSlot = hotbarSlot;
                weaponSwapMismatchLogged = false;
                displacedWeaponHotbarItem = inventory.getItem(hotbarSlot).copy();
                weaponSwapOwner = PlayerIdentitySnapshot.capture(player);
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
            } else {
                status = "Combat weapon is in the main inventory, but no empty hotbar slot is available; hotbar preserved.";
            }
        }

        if (bestSlot >= 0) {
            ItemStack weapon = inventory.getItem(bestSlot);
            if (isWeapon(weapon)) {
                equippedWeaponItem = weapon.getItem();
                inventory.setSelectedSlot(bestSlot);
                weaponSelectedSlot = bestSlot;
            }
        }
    }

    /** Reasserts the selected combat weapon after Baritone and other automation controllers tick. */
    public static void enforceCombatWeaponSelection(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null
            || currentThreat == null || !currentThreat.isAlive()
            || pauseProcess == null || !pauseProcess.isActive()
            || retreating || hazardRetreating || groupRetreating
            || weaponSelectedSlot < 0 || weaponSelectedSlot >= 9) {
            return;
        }

        ItemStack weapon = minecraft.player.getInventory().getItem(weaponSelectedSlot);
        if (!isWeapon(weapon)
            || (equippedWeaponItem != null && weapon.getItem() != equippedWeaponItem)) {
            return;
        }

        minecraft.player.getInventory().setSelectedSlot(weaponSelectedSlot);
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
        // Intentionally prefer any sword over any axe; this controller favors sword sweep/attack behavior in emergency defense.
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
            boolean snapshotMatches = ItemStackSnapshotMatcher.matches(currentSource, displacedWeaponHotbarItem)
                && isWeapon(currentHotbar)
                && currentHotbar.getItem() == equippedWeaponItem;
            if (!snapshotMatches) {
                if (!weaponSwapMismatchLogged) {
                    LOGGER.warn("Keeping PotatoCraft weapon-swap state because the inventory no longer matches its snapshot; restoration will be retried.");
                    weaponSwapMismatchLogged = true;
                }
                if (originalSelectedSlot >= 0
                    && weaponSelectedSlot >= 0
                    && inventory.getSelectedSlot() == weaponSelectedSlot) {
                    inventory.setSelectedSlot(originalSelectedSlot);
                }
                return;
            }

            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                weaponInventorySlot,
                weaponHotbarSlot,
                ContainerInput.SWAP,
                player
            );
        }

        if (originalSelectedSlot >= 0
            && weaponSelectedSlot >= 0
            && inventory.getSelectedSlot() == weaponSelectedSlot) {
            inventory.setSelectedSlot(originalSelectedSlot);
        }

        clearWeaponSwapState();
    }

    private static void clearWeaponSwapState() {
        HotbarSlotPolicy.release("combat-weapon");
        originalSelectedSlot = -1;
        weaponSelectedSlot = -1;
        weaponInventorySlot = -1;
        weaponHotbarSlot = -1;
        displacedWeaponHotbarItem = ItemStack.EMPTY;
        equippedWeaponItem = null;
        weaponSwapOwner = null;
        weaponSwapMismatchLogged = false;
    }

    private static void rebindCombatInventorySwaps(LocalPlayer player) {
        if (player == null) return;

        if (shieldInventorySlot >= 0 && (shieldSwapOwner == null || !shieldSwapOwner.matches(player))) {
            boolean slotValid = shieldInventorySlot < player.getInventory().getContainerSize()
                && ItemStackSnapshotMatcher.matches(
                    player.getInventory().getItem(shieldInventorySlot),
                    displacedShieldOffhand
                );
            boolean offhandValid = player.getOffhandItem().is(Items.SHIELD)
                || player.getOffhandItem().isEmpty();
            if (slotValid && offhandValid) shieldSwapOwner = PlayerIdentitySnapshot.capture(player);
            else clearShieldSwapState();
        }

        if (weaponInventorySlot >= 9 && (weaponSwapOwner == null || !weaponSwapOwner.matches(player))) {
            boolean slotsValid = weaponInventorySlot < player.getInventory().getContainerSize()
                && weaponHotbarSlot >= 0
                && weaponHotbarSlot < 9
                && ItemStackSnapshotMatcher.matches(
                    player.getInventory().getItem(weaponInventorySlot),
                    displacedWeaponHotbarItem
                );
            ItemStack hotbarWeapon = slotsValid
                ? player.getInventory().getItem(weaponHotbarSlot)
                : ItemStack.EMPTY;
            if (slotsValid && isWeapon(hotbarWeapon) && hotbarWeapon.getItem() == equippedWeaponItem) {
                weaponSwapOwner = PlayerIdentitySnapshot.capture(player);
            } else {
                clearWeaponSwapState();
            }
        }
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

    private static BlockPos createSafeRetreatGoal(Minecraft minecraft, LocalPlayer player, Vec3 hazardSource) {
        if (isCachedRetreatGoalValid(
            minecraft,
            player,
            cachedRetreatGoalLevel,
            cachedSafeRetreatGoal,
            cachedRetreatSource,
            hazardSource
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
        Vec3 currentSource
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
        cachedRetreatGoalLevel = null;
        cachedSafeRetreatGoal = null;
        cachedRetreatSource = null;
        cachedRetreatFailureCenter = null;
        cachedRetreatFailureTicks = 0;
        cachedHazardScanLevel = null;
        cachedHazardScanCenter = null;
        cachedNearestHazardBlock = null;
        hazardScanCooldownTicks = 0;
        cachedThreatScanLevel = null;
        cachedThreatScanPlayer = null;
        cachedThreatScanGameTime = Long.MIN_VALUE;
        cachedThreatScanEntities = List.of();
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


}
