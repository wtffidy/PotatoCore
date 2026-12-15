package com.tato.potatocraft.fabric.client;


import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.AutoTotemController;
import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.automation.AutoTameController;
import com.tato.potatocraft.fabric.client.automation.MacroEngine;

import com.tato.potatocraft.fabric.client.automation.ClickAutomation;

import com.tato.potatocraft.fabric.client.baritone.BaritoneCommandController;

import com.tato.potatocraft.fabric.client.baritone.BaritoneScreenPauseController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneSettingsGuard;

import com.tato.potatocraft.fabric.client.gathering.AutomationBlockTracker;

import com.tato.potatocraft.fabric.client.ui.ZoomController;

import com.tato.potatocraft.fabric.client.gathering.AutoToolSwitcher;
import com.tato.potatocraft.fabric.client.automation.HorseWaypointController;

import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.inventory.CobbleSellController;
import com.tato.potatocraft.fabric.client.inventory.NearbyLootController;
import com.tato.potatocraft.fabric.client.inventory.ShopPurchaseController;


import com.tato.potatocraft.fabric.client.gui.PotatoCraftSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Locale;

public final class ClientRuntime {
    private static boolean worldUnavailableResetApplied;
    private static boolean clutchInputResetApplied;

    private ClientRuntime() {
    }

    public static void onClientTick(Minecraft minecraft) {
        InventoryDumpController.tickHighlights(minecraft);
        if (ClientKeyMappings.OPEN_SETTINGS.consumeClick() && minecraft.gui.screen() == null) {
            minecraft.gui.setScreen(new PotatoCraftSettingsScreen(null));
        }

        if (ClientKeyMappings.EMERGENCY_STOP.consumeClick()) {
            ShopPurchaseController.stop();
            BaritoneCommandController.emergencyStop();
        }

        DeathRecoveryController.tick(minecraft);
        BaritoneCommandController.tick(minecraft);
        BaritoneScreenPauseController.tick(minecraft);
        if (DeathRecoveryController.isRunning()) {
            InventoryDumpController.stopForSafety("Inventory dump stopped for death recovery.");
            CobbleSellController.stopForSafety();
            NearbyLootController.stopForSafety("Dungeon chest looting stopped for death recovery.");
            ShopPurchaseController.stop();
            if (minecraft.player != null && minecraft.level != null && minecraft.player.isAlive()) {
                if (!DeathRecoveryController.isWaitingForRespawn()) {
                    ThreatHandlingController.tick(minecraft);
                }
                AutoClutchController.tick(minecraft);
                if (!AutoClutchController.isClutchPending()) AutoTotemController.tick(minecraft);
            }
            handleClutchInputLockout(minecraft);
            return;
        }

        if (minecraft.player == null || minecraft.level == null) {
            if (!worldUnavailableResetApplied) {
                InventoryDumpController.stopForSafety("Inventory dump stopped because the world is unavailable.");
                ClickAutomation.stopAll();
                CobbleSellController.stopForSafety();
                NearbyLootController.stopForSafety("Dungeon chest looting stopped because the world is unavailable.");
                ShopPurchaseController.stop();
                MacroEngine.stop();
                MovementController.reset();
                ZoomController.reset();
                AutonomousGatheringController.stop();
                BaritoneCommandController.discardPending();
                ThreatHandlingController.reset();
                SurvivalController.reset();
                AutoClutchController.reset();
                AutoTotemController.reset();
                AutoTameController.reset();
                HorseWaypointController.reset(minecraft);
                AutomationBlockTracker.clear();
                ClaimProtectionTracker.resetSession();
                BaritoneFeatureController.stop();
                clutchInputResetApplied = false;
                worldUnavailableResetApplied = true;
            }
            return;
        }
        worldUnavailableResetApplied = false;

        SurvivalController.tick(minecraft);
        if (SurvivalController.isCriticalHealthMode()) {
            InventoryDumpController.stopForSafety("Inventory dump stopped for critical-health protection.");
            NearbyLootController.stopForSafety("Dungeon chest looting stopped for critical-health protection.");
            ThreatHandlingController.tick(minecraft);
            HorseWaypointController.tick(minecraft);
            AutoClutchController.tick(minecraft);
            if (!AutoClutchController.isClutchPending()) AutoTotemController.tick(minecraft);
            handleClutchInputLockout(minecraft);
            ZoomController.tick(minecraft);
            MovementController.tick(minecraft);
            return;
        }

        ThreatHandlingController.tick(minecraft);
        HorseWaypointController.tick(minecraft);
        AutoClutchController.tick(minecraft);
        if (!AutoClutchController.isClutchPending()) AutoTotemController.tick(minecraft);
        if (handleClutchInputLockout(minecraft)) {
            ZoomController.tick(minecraft);
            MovementController.tick(minecraft);
            return;
        }

        if (ClientKeyMappings.TOGGLE_LEFT_CLICK.consumeClick()) {
            ClickAutomation.toggleLeft();
        }

        if (ClientKeyMappings.TOGGLE_RIGHT_CLICK.consumeClick()) {
            ClickAutomation.toggleRight();
        }

        if (ClientKeyMappings.TOGGLE_MACRO.consumeClick()) {
            if (MacroEngine.isRunning()) {
                MacroEngine.stop();
            } else {
                MacroEngine.start();
            }
        }

        if (ClientKeyMappings.START_MINING.consumeClick()) {
            AutonomousGatheringController.startMining(minecraft);
            showGatheringFeedback(minecraft);
        }

        if (ClientKeyMappings.START_FORESTRY.consumeClick()) {
            AutonomousGatheringController.startForestry(minecraft);
            showGatheringFeedback(minecraft);
        }

        if (ClientKeyMappings.START_CROP_FARMING.consumeClick()) {
            AutonomousGatheringController.startCropFarming(minecraft);
            showGatheringFeedback(minecraft);
        }

        if (ClientKeyMappings.START_ITEM_PICKUP.consumeClick()) {
            BaritoneFeatureController.startCollectingItems(minecraft);
            showFeatureFeedback(minecraft);
        }

        if (ClientKeyMappings.STOP_GATHERING.consumeClick()) {
            CobbleSellController.stop();
            NearbyLootController.stop();
            AutonomousGatheringController.stop();
            showGatheringFeedback(minecraft);
        }

        if (ClientKeyMappings.TOGGLE_SPRINT.consumeClick()) {
            MovementController.toggleSprint();
        }

        if (ClientKeyMappings.TOGGLE_SNEAK.consumeClick()) {
            MovementController.toggleSneak();
        }

        if (ClientKeyMappings.TOGGLE_HUD.consumeClick()) {
            ClientConfig.showHud = !ClientConfig.showHud;
            ClientConfig.save();
        }

        if (ClientKeyMappings.TOGGLE_AUTO_TOOL.consumeClick()) {
            ClientConfig.autoToolSwitchEnabled = !ClientConfig.autoToolSwitchEnabled;
            ClientConfig.save();
        }

        if (ClientKeyMappings.COPY_COORDINATES.consumeClick()) {
            String coordinates = String.format(
                Locale.ROOT,
                "%d %d %d",
                minecraft.player.getBlockX(),
                minecraft.player.getBlockY(),
                minecraft.player.getBlockZ()
            );
            minecraft.keyboardHandler.setClipboard(coordinates);
        }

        if (ClientKeyMappings.ADD_DUMP_POINT.consumeClick()) {
            InventoryDumpController.addLookedAtChest(minecraft);
            showDumpFeedback(minecraft);
        }

        if (ClientKeyMappings.CYCLE_DUMP_CHEST_ROLE.consumeClick()) {
            InventoryDumpController.cycleLookedAtChestRole(minecraft);
            showDumpFeedback(minecraft);
        }

        AutoToolSwitcher.tick(minecraft);
        AutoTameController.tick(minecraft);

        InventoryDumpController.tick(minecraft);
        NearbyLootController.tick(minecraft);
        if (!CobbleSellController.isRunning()
            && (AutonomousGatheringController.isRunning()
                || BaritoneFeatureController.getActiveFeature().equals("Material gathering"))) {
            InventoryDumpController.requestIfNeeded(minecraft);
        }
        CobbleSellController.requestIfNeeded(minecraft);
        CobbleSellController.tick(minecraft);
        ShopPurchaseController.requestIfNeeded(minecraft);
        ShopPurchaseController.tick(minecraft);

        AutonomousGatheringController.tick();
        BaritoneFeatureController.tick(minecraft);
        if (BaritoneFeatureController.getActiveFeature().isBlank()) {
            AutomationBlockTracker.tickForestryCleanup(minecraft);
        }
        if (AutonomousGatheringController.isMiningActive()
            || BaritoneFeatureController.isMiningFeatureActive()
            || AutomationBlockTracker.hasPendingMiningHoleRepairs()) {
            AutomationBlockTracker.tickMiningHoleRepair(minecraft);
        }
        ZoomController.tick(minecraft);

        long now = System.currentTimeMillis();
        ClickAutomation.tick(minecraft, now);
        MacroEngine.tick(minecraft, now);
        MovementController.tick(minecraft);

        // Other client controllers may temporarily apply navigation-only settings.
        // Mining owns allowBreak while its MineProcess is active, unless an inventory trip paused it.
        if (AutonomousGatheringController.shouldEnforceMiningPermissions()) {
            BaritoneSettingsGuard.ensureMiningPermissions();
        }
    }

    /** Releases stateful inputs once while a fall clutch owns inventory and movement. */
    private static boolean handleClutchInputLockout(Minecraft minecraft) {
        if (!AutoClutchController.isClutchPending()) {
            clutchInputResetApplied = false;
            return false;
        }

        if (!clutchInputResetApplied) {
            ClickAutomation.stopAll();
            MacroEngine.stop();
            MovementController.reset();
            InventoryDumpController.stopForSafety("Inventory dump paused for emergency fall protection.");
            CobbleSellController.stopForSafety();
            NearbyLootController.stopForSafety("Dungeon chest looting stopped for emergency fall protection.");
            ShopPurchaseController.stop();
            SurvivalController.stopAutoEatingForSafety(minecraft);
            BaritoneFeatureController.stopAutoEating(minecraft);
            clutchInputResetApplied = true;
        }

        return true;
    }

    private static void showFeatureFeedback(Minecraft minecraft) {
        if (minecraft.player != null) {
            minecraft.gui.hud.setOverlayMessage(
                Component.literal("PotatoCraft: " + BaritoneFeatureController.getStatus()),
                true
            );
        }
    }

    private static void showDumpFeedback(Minecraft minecraft) {
        if (minecraft.player != null) {
            minecraft.gui.hud.setOverlayMessage(Component.literal("PotatoCraft: " + InventoryDumpController.getStatus()), true);
        }
    }

    private static void showGatheringFeedback(Minecraft minecraft) {
        if (minecraft.player != null) {
            minecraft.gui.hud.setOverlayMessage(
                Component.literal("PotatoCraft: " + AutonomousGatheringController.getStatus()),
                true
            );
        }
    }
}
