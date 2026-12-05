package com.tato.potatocraft.fabric.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;

/** Automatically retries mounting eligible untamed rideable animals. */
public final class AutoTameController {
    private static final double MAX_TAME_DISTANCE_SQUARED = 36.0D;
    private static final int RETRY_INTERVAL_TICKS = 20;
    private static int retryTicks;

    private AutoTameController() {
    }

    public static void tick(Minecraft minecraft) {
        if (retryTicks > 0) retryTicks--;
        if (SurvivalController.isCriticalHealthMode()
            || !ClientConfig.autoTameEnabled
            || minecraft.player == null
            || minecraft.level == null
            || minecraft.gameMode == null
            || minecraft.gui.screen() != null
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || AutoTotemController.isTotemEquipped()
            || player.getHealth() <= player.getMaxHealth() * 0.70F
            || retryTicks > 0) {
            return;
        }

        LocalPlayer player = minecraft.player;
        if (player.isSpectator() || player.isPassenger()) return;

        AABB searchArea = player.getBoundingBox().inflate(Math.sqrt(MAX_TAME_DISTANCE_SQUARED));
        AbstractHorse target = minecraft.level.getEntitiesOfClass(
                AbstractHorse.class,
                searchArea,
                horse -> horse.isAlive()
                    && !horse.isTamed()
                    && !horse.isVehicle()
                    && horse.getPassengers().isEmpty()
                    && player.hasLineOfSight(horse)
                    && player.distanceToSqr(horse) <= MAX_TAME_DISTANCE_SQUARED
            )
            .stream()
            .min(Comparator.comparingDouble(player::distanceToSqr))
            .orElse(null);

        if (target == null) return;

        EntityHitResult targetHit = new EntityHitResult(target, target.getBoundingBox().getCenter());
        minecraft.gameMode.interact(player, target, targetHit, InteractionHand.MAIN_HAND);
        retryTicks = RETRY_INTERVAL_TICKS;
    }

    public static void reset() {
        retryTicks = 0;
    }
}
