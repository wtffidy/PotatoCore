package com.tato.potatocraft.fabric.client.automation;


import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.baritone.BaritoneCommandController;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.automation.MacroEngine;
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
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (SurvivalController.isCriticalHealthMode()
            || AutoClutchController.isClutchPending()
            || DeathRecoveryController.isRunning()
            || AutonomousGatheringController.isRunning()
            || BaritoneFeatureController.isAutomationActive()
            || BaritoneCommandController.isRunning()
            || InventoryDumpController.isRunning()
            || ClickAutomation.isLeftEnabled()
            || ClickAutomation.isRightEnabled()
            || MacroEngine.isRunning()
            || !ClientConfig.autoTameEnabled
            || player == null
            || minecraft.level == null
            || minecraft.gameMode == null
            || minecraft.gui.screen() != null
            || player.isUsingItem()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || player.getHealth() <= player.getMaxHealth() * 0.70F
            || retryTicks > 0) {
            return;
        }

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

        if (target == null) {
            retryTicks = RETRY_INTERVAL_TICKS;
            return;
        }

        int previousSlot = player.getInventory().getSelectedSlot();
        boolean switchedToEmptyHand = false;
        if (!player.getMainHandItem().isEmpty()) {
            int emptySlot = findEmptyHotbarSlot(player);
            if (emptySlot < 0) {
                retryTicks = RETRY_INTERVAL_TICKS;
                return;
            }

            player.getInventory().setSelectedSlot(emptySlot);
            switchedToEmptyHand = true;
        }

        try {
            EntityHitResult targetHit = new EntityHitResult(target, target.getBoundingBox().getCenter());
            minecraft.gameMode.interact(player, target, targetHit, InteractionHand.MAIN_HAND);
            retryTicks = RETRY_INTERVAL_TICKS;
        } finally {
            if (switchedToEmptyHand) {
                player.getInventory().setSelectedSlot(previousSlot);
            }
        }
    }

    private static int findEmptyHotbarSlot(LocalPlayer player) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    public static void reset() {
        retryTicks = 0;
    }
}
