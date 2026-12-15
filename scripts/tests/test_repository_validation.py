from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

from luaparser import ast


ROOT = Path(__file__).resolve().parents[2]


def read_gradle_property(name: str) -> str:
    properties = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    match = re.search(rf"^{re.escape(name)}=(.+)$", properties, re.MULTILINE)
    if match is None:
        raise AssertionError(f"Missing Gradle property: {name}")
    return match.group(1).strip()


class RepositoryValidationTests(unittest.TestCase):
    def test_pack_manifest_version_matches_mod_version(self) -> None:
        manifest = json.loads(
            (ROOT / "packaging" / "pack-manifest.json").read_text(encoding="utf-8")
        )
        self.assertEqual(manifest["version"], read_gradle_property("mod_version"))
        self.assertEqual(manifest["minecraft"], read_gradle_property("minecraft_version"))

    def test_all_computercraft_lua_files_parse(self) -> None:
        lua_files = sorted((ROOT / "computercraft").rglob("*.lua"))
        self.assertTrue(lua_files, "No ComputerCraft Lua files were found.")

        for path in lua_files:
            with self.subTest(path=path.relative_to(ROOT).as_posix()):
                ast.parse(path.read_text(encoding="utf-8"))


    def test_inventory_recovery_owners_do_not_retain_player_objects(self) -> None:
        owner_fields = {
            "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java": (
                "placedWaterOwner",
                "emergencyWaterPlayer",
            ),
            "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoTotemController.java": (
                "owner",
            ),
            "src/client/java/com/tato/potatocraft/fabric/client/survival/SurvivalController.java": (
                "foodSwapOwner",
            ),
            "src/client/java/com/tato/potatocraft/fabric/client/survival/DeathRecoveryController.java": (
                "deathStoneSwapOwner",
            ),
            "src/client/java/com/tato/potatocraft/fabric/client/survival/ThreatHandlingController.java": (
                "weaponSwapOwner",
                "shieldSwapOwner",
            ),
            "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java": (
                "eatingSwapOwner",
            ),
        }

        for relative_path, fields in owner_fields.items():
            source = (ROOT / relative_path).read_text(encoding="utf-8")
            with self.subTest(path=relative_path):
                for field in fields:
                    self.assertRegex(source, rf"private static PlayerIdentitySnapshot {field}\b")
                    self.assertNotRegex(source, rf"private static LocalPlayer {field}\b")

    def test_auto_clutch_ticks_emergency_extinguish_routine(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8")
        tick = source.split("public static void tick(Minecraft minecraft)", 1)[1].split("private static BlockHitResult findLandingSurface", 1)[0]

        self.assertIn("tickEmergencyExtinguish(minecraft);", tick)
        self.assertLess(tick.index("tickEmergencyExtinguish(minecraft);"), tick.index("if (emergencyWaterPosition != null"))

    def test_auto_clutch_water_pickup_recovers_without_player_in_water(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8")
        pickup = source.split("private static void tickWaterPickup", 1)[1].split("private static void finishWaterPickup", 1)[0]

        self.assertNotIn("if (!player.isInWater() || placedWaterPosition == null) return;", pickup)
        self.assertIn("WATER_GROUNDED_RECOVERY_TIMEOUT_TICKS", pickup)
        self.assertIn("player.onGround() && !player.isInWater()", pickup)
        self.assertIn("waterPickupOverallTicks", pickup)
        self.assertIn("boolean screenReady = closeBlockingScreen(minecraft, player);", pickup)
        self.assertIn('status = "Closing the open screen before recovering the water bucket";', pickup)

    def test_pending_water_clutch_closes_menus_before_cancellation_and_keeps_recovery_routable(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8")
        tick = source.split("public static void tick(Minecraft minecraft)", 1)[1].split("private static BlockHitResult findLandingSurface", 1)[0]
        pending = source.split("private static void tickPendingWaterPlacement", 1)[1].split("private static boolean placeWaterBucket", 1)[0]

        self.assertIn("pendingWaterHit != null || placedWaterInventorySlot >= 9", tick)
        self.assertIn("if (!closeBlockingScreen(minecraft, player))", pending)
        self.assertLess(pending.index("if (!closeBlockingScreen(minecraft, player))"), pending.index("if (placedWaterOwner != null"))
        self.assertLess(pending.index("if (!closeBlockingScreen(minecraft, player))"), pending.index("if (placedWaterDimension == null"))
        self.assertIn('status = "Closing the open screen before completing the water clutch";', pending)

    def test_auto_clutch_aims_early_and_keeps_control_until_bucket_is_in_reach(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8")
        tick = source.split("public static void tick(Minecraft minecraft)", 1)[1].split("private static BlockHitResult findLandingSurface", 1)[0]
        aiming = tick.split("if (visibleLandingHit == null)", 1)[1].split("if (tryWaterClutch", 1)[0]

        self.assertIn("MAXIMUM_CLUTCH_HEIGHT = 48.0D", source)
        self.assertIn("start.add(0.0D, -64.0D, 0.0D)", source)
        self.assertIn("clutchAttemptPending = true;", aiming)
        self.assertIn("setClutchPauseActive(minecraft, true);", aiming)
        self.assertNotIn("setClutchPauseActive(minecraft, false);", aiming)
        self.assertIn("holding automation pause until the landing block enters reach", aiming)

    def test_auto_clutch_uses_reachable_collision_hit_and_defers_inventory_block_swap(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8")
        self.assertIn("private static BlockHitResult getReachableLandingHit(", source)
        self.assertIn("player.getEyePosition().distanceToSqr(candidate.getLocation()) <= reachDistance * reachDistance", source)
        self.assertIn("private static void tickPendingBlockClutch(", source)
        self.assertIn("pendingBlockRestoreTicks = BLOCK_SWAP_RESTORE_DELAY_TICKS;", source)
        self.assertIn("private static boolean restorePendingBlockSwap(", source)
        self.assertIn("isExpectedPendingBlockStack(hotbar, true)", source)
        self.assertIn("pendingBlockInventorySlot >= 9", source)

    def test_player_identity_snapshot_uses_non_retaining_instance_identity(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/PlayerIdentitySnapshot.java").read_text(encoding="utf-8")
        self.assertIn("UUID playerId", source)
        self.assertIn("WeakReference<LocalPlayer> playerReference", source)
        self.assertIn("new WeakReference<>(player)", source)
        self.assertIn("this.playerReference.get() == player", source)
        self.assertNotIn("System.identityHashCode", source)

    def test_inventory_dump_stops_before_death_disconnect_and_critical_health(self) -> None:
        runtime = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientRuntime.java").read_text(encoding="utf-8")
        self.assertIn("Inventory dump stopped for death recovery.", runtime)
        self.assertIn("Inventory dump stopped because the world is unavailable.", runtime)
        self.assertIn("Inventory dump stopped for critical-health protection.", runtime)

        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        self.assertIn("private static void resetRestockState()", dump)
        stop = dump.split("public static void stopForSafety(String reason)", 1)[1].split("public static void stop()", 1)[0]
        self.assertLess(stop.index("resetRestockState()"), stop.index("if (!running) return;"))
        self.assertLess(stop.index("if (!running) return;"), stop.index("Minecraft minecraft = Minecraft.getInstance();"))
        self.assertLess(stop.index("if (!running) return;"), stop.index("minecraft.player.closeContainer();"))

    def test_economy_shop_gui_receipts_are_scoped_and_keep_batch_total_separate(self) -> None:
        tracker = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/InventoryDeltaTracker.java").read_text(encoding="utf-8")
        listener = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesChatListener.java").read_text(encoding="utf-8")
        hud = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/PotatoSalesHud.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfig.java").read_text(encoding="utf-8")

        self.assertIn('if (!rootCommand.equals("sellgui"))', tracker)
        self.assertIn("public static boolean isSellSessionActive()", tracker)
        self.assertIn("if (!InventoryDeltaTracker.isSellSessionActive())", listener)
        self.assertIn("quote.serverProvided()", listener)
        self.assertIn("Last Sale", hud)
        self.assertIn("RECENT_SALES.clear();", hud)
        self.assertIn("public boolean autoFade = true;", config)
        self.assertIn("public int receiptHoldSeconds = 5;", config)
        self.assertIn("public int receiptFadeMillis = 1_200;", config)

    def test_spud_ledger_records_sold_item_identity_sprite_quantity_and_amount(self) -> None:
        hud = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/PotatoSalesHud.java").read_text(encoding="utf-8")
        tracker = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/InventoryDeltaTracker.java").read_text(encoding="utf-8")
        listener = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesChatListener.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfig.java").read_text(encoding="utf-8")

        self.assertIn("PENDING_SOLD_ITEMS.merge(item, consumedFromGui, Integer::sum);", tracker)
        self.assertIn("public static Map<Item, Integer> consumeRecentSoldItems()", tracker)
        self.assertIn("InventoryDeltaTracker.consumeRecentSoldItems()", listener)
        self.assertIn("SOLD_QUANTITY_PATTERN", listener)
        self.assertIn("getHoverName().getString()", hud)
        self.assertIn("graphics.item(new ItemStack(line.item())", hud)
        self.assertIn(" sold for ", hud)
        self.assertIn("SALE_HISTORY_BACKGROUND", hud)
        self.assertIn("SALE_ITEM_ICON", hud)
        self.assertIn("SALE_LINE_TEXT", hud)
        self.assertIn("saleHistoryBackground", config)
        self.assertIn("saleItemIcon", config)
        self.assertIn("saleLineText", config)

    def test_sales_hud_parts_have_independent_layout_and_26_3_drag_input(self) -> None:
        hud = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/PotatoSalesHud.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfig.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfigScreen.java").read_text(encoding="utf-8")

        for part in ("background", "header", "potatoIcon", "soldText", "coinIcon", "moneyText"):
            self.assertIn("public PartLayout " + part, config)
        self.assertIn("public float scale", config)
        self.assertIn("enum HudPart", hud)
        self.assertIn("getLayout(HudPart part)", hud)
        self.assertIn("drawBackground(", hud)
        self.assertIn("drawTextPart(", hud)
        self.assertIn("drawItemPart(", hud)
        self.assertIn("drawSpritePart(", hud)
        self.assertIn("HudAnchor.TOP_RIGHT", config)
        self.assertIn("resetLayout()", hud)
        self.assertIn("mouseClicked(MouseButtonEvent event, boolean doubleClick)", screen)
        self.assertIn("mouseDragged(MouseButtonEvent event, double dragX, double dragY)", screen)
        self.assertIn("mouseReleased(MouseButtonEvent event)", screen)
        self.assertIn("layout.x +=", screen)
        self.assertIn("layout.scale =", screen)
        self.assertIn("renderLivePreview", screen)

    def test_spud_ledger_editor_is_openable_in_game_and_recent_sales_expire(self) -> None:
        hud = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/PotatoSalesHud.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfig.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesHudConfigScreen.java").read_text(encoding="utf-8")
        language = (ROOT / "src/main/resources/assets/potatocraft/lang/en_us.json").read_text(encoding="utf-8")

        self.assertIn('InputConstants.UNKNOWN.getValue()', hud)
        self.assertIn('InputConstants.KEY_J', hud)
        self.assertIn('new SalesHudConfigScreen(null)', hud)
        self.assertIn('ClientCommands.literal("edit")', hud)
        self.assertIn('ClientCommands.literal("clear")', hud)
        self.assertIn("expireRecentSales();", hud)
        self.assertIn("historyTimeoutSeconds = 8", config)
        self.assertIn("Sale list timeout:", screen)
        self.assertIn("Clear recent sales", screen)
        self.assertIn("sales_hud_layout", language)
        self.assertIn("sales_hud_clear_history", language)

    def test_spud_ledger_only_shows_item_prices_explicitly_reported_by_the_server(self) -> None:
        hud = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/PotatoSalesHud.java").read_text(encoding="utf-8")
        listener = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/sales/SalesChatListener.java").read_text(encoding="utf-8")

        self.assertIn("ITEM_SALE_PATTERN", listener)
        self.assertIn("findItemByDisplayName", listener)
        self.assertIn("itemEarnings", hud)
        self.assertIn("hasItemAmount", hud)
        record = hud.split("public static void recordSale(", 1)[1].split("public static void resetStats()", 1)[0]
        self.assertNotIn("SaleLine lastLine", record)
        self.assertNotIn("lastLine.item(), lastLine.itemName(), lastLine.quantity(), earnings", record)

    def test_gathering_auto_eat_waits_for_server_food_swap_confirmation(self) -> None:
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")

        self.assertIn("eatingSwapPendingTicks", features)
        self.assertIn("EATING_SWAP_CONFIRM_TICKS = 6", features)
        swap = features.split("ContainerInput.SWAP,", 1)[1].split("eatingHand = InteractionHand.MAIN_HAND;", 1)[0]
        self.assertIn("eatingSwapPendingTicks = 1;", swap)
        self.assertIn("Waiting for the server to confirm the food swap.", features)
        process = features.split("private static final class GatherSafetyProcess", 1)[1].split("private static int countMatchingItems", 1)[0]
        self.assertIn("if (eatingSwapPendingTicks > 0)", process)
        self.assertIn("matchesEatingFoodSnapshot(getCurrentEatingFood(player))", process)
        self.assertIn("Server did not confirm the food swap", process)

    def test_mounted_controls_yield_to_screens_death_clutch_and_retreat(self) -> None:
        vehicle = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/automation/HorseWaypointController.java").read_text(encoding="utf-8")
        death = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/DeathRecoveryController.java").read_text(encoding="utf-8")
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")
        pause = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/baritone/BaritoneScreenPauseController.java").read_text(encoding="utf-8")
        movement = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/MovementController.java").read_text(encoding="utf-8")

        tick = vehicle.split("public static void tick(Minecraft minecraft)", 1)[1].split("private static void steerExploration", 1)[0]
        self.assertIn("minecraft.gui.screen() != null", tick)
        self.assertIn("DeathRecoveryController.isRunning()", tick)
        self.assertIn("AutoClutchController.isClutchPending()", tick)
        self.assertIn("SurvivalController.isCriticalHealthMode()", tick)
        self.assertIn("ThreatHandlingController.isRetreating()", tick)
        self.assertIn("releaseInputs(minecraft);", tick)

        self.assertIn("HorseWaypointController.reset(minecraft);", death)
        suspend = features.split("public static void suspendForDeath()", 1)[1].split("public static void stop()", 1)[0]
        self.assertIn("releaseMountedHorseTravel();", suspend)
        self.assertIn("mountedExplorationGoal = null;", suspend)

        self.assertIn("public Screen getParentScreen()", screen)
        self.assertIn("settingsScreen.getParentScreen()", pause)
        self.assertIn("currentScreen == settingsParentScreen", pause)
        self.assertIn("settingsParentHandoffTicks = 2", pause)
        self.assertNotIn("OptionsScreen", pause)
        self.assertNotIn("potatoCraftTaskActive", pause)

        self.assertIn("AutoClutchController.isClutchPending()", movement)

    def test_emergency_hazard_retreat_dismounts_before_baritone_pathing(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/ThreatHandlingController.java").read_text(encoding="utf-8")
        start = source.index("if (player.isOnFire() || player.isInLava())")
        end = source.index("if (hazardRetreating)", start)
        hazard = source[start:end]

        self.assertIn("if (player.isPassenger()) player.stopRiding();", hazard)
        self.assertLess(hazard.index("player.stopRiding();"), hazard.index("pauseProcess.setRetreatGoal(escapeGoal);"))
        self.assertIn("pauseProcess.setVehiclePaused(false);", hazard)
        self.assertIn("pauseProcess.setActive(true);", hazard)

    def test_preferred_pickaxe_priority_includes_copper(self) -> None:
        tool = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/AutoToolSwitcher.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientConfig.java").read_text(encoding="utf-8")

        self.assertIn('"stone", "copper", "iron"', tool)
        self.assertIn('"stone,copper,iron,diamond,netherite,gold,wood"', config)
        self.assertIn("DEFAULT_PICKAXE_PRIORITY::contains", tool)
        self.assertIn("DEFAULT_PICKAXE_PRIORITY.indexOf(material)", tool)
        self.assertIn("priorities.add(insertionIndex, material);", tool)

    def test_exploration_reuses_baritone_chunk_goals_for_mounted_horses_and_boats(self) -> None:
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        vehicles = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/automation/HorseWaypointController.java").read_text(encoding="utf-8")

        self.assertIn("ensureExplorationVehicleProcess(baritone);", features)
        self.assertIn("baritone.getExploreProcess().onTick(false, isSafeToCancel)", features)
        self.assertIn("exploreCommand.goal instanceof GoalComposite", features)
        self.assertIn("exploreCommand.goal instanceof GoalXZ", features)
        self.assertIn("new PathingCommand(null, PathingCommandType.REQUEST_PAUSE)", features)
        self.assertIn("isMountedExplorationVehicleActive()", features)
        self.assertIn("public static BlockPos getMountedExplorationTarget(Minecraft minecraft)", features)
        self.assertIn("steerExplorationHorse(minecraft, player, horse, target)", vehicles)
        self.assertIn("steerExplorationBoat(minecraft, player, vehicle, target)", vehicles)
        self.assertIn("FluidTags.WATER", vehicles)
        self.assertIn("Horse exploration paused at an obstacle.", vehicles)
        self.assertIn("Boat exploration reached the shoreline.", vehicles)
        self.assertIn("lastExplorationTarget", vehicles)
        self.assertIn("releaseInputs(minecraft)", vehicles)

    def test_auto_eating_has_one_owner_during_active_baritone_features(self) -> None:
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        survival = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/SurvivalController.java").read_text(encoding="utf-8")

        self.assertIn("managesAutoEatingForActiveFeature()", features)
        self.assertIn("!activeFeature.isBlank() && ClientConfig.builderAutoEatEnabled", features)
        handoff = survival.split("if (BaritoneFeatureController.managesAutoEatingForActiveFeature())", 1)[1].split("if (BaritoneFeatureController.isAutoEatingActive())", 1)[0]
        self.assertIn("recordFoodConsumption(player)", handoff)
        self.assertIn("stopEating(minecraft)", handoff)
        self.assertIn("else if (originalSelectedSlot >= 0 || foodInventorySlot >= 9)", handoff)
        self.assertIn("EATING_SWAP_CONFIRM_TICKS = 6", features)
        self.assertIn("EATING_AUTOMATION_RESUME_TICKS = 40", features)
        self.assertIn("Finished eating; resuming ", features)

    def test_automation_borrows_only_empty_hotbar_slots(self) -> None:
        policy = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/HotbarSlotPolicy.java").read_text(encoding="utf-8")
        sources = {
            "survival": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/SurvivalController.java").read_text(encoding="utf-8"),
            "gathering": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8"),
            "tools": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/AutoToolSwitcher.java").read_text(encoding="utf-8"),
            "forestry": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8"),
            "block repair": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/AutomationBlockTracker.java").read_text(encoding="utf-8"),
            "combat": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/ThreatHandlingController.java").read_text(encoding="utf-8"),
            "death recovery": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/DeathRecoveryController.java").read_text(encoding="utf-8"),
            "clutch": (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoClutchController.java").read_text(encoding="utf-8"),
        }

        self.assertIn("inventory.getItem(slot).isEmpty()", policy)
        self.assertIn("isReservedByAnotherOwner(slot, owner)", policy)
        self.assertIn('reserveEmptySlot(player, "survival-auto-eat")', sources["survival"])
        self.assertIn('reserveEmptySlot(player, "gathering-auto-eat")', sources["gathering"])
        self.assertIn('reserveEmptySlot(player, "auto-tool-switcher")', sources["tools"])
        self.assertIn('reserveEmptySlot(player, "forestry-sapling")', sources["forestry"])
        self.assertIn('reserveEmptySlot(minecraft.player, "mining-hole-repair")', sources["block repair"])
        self.assertIn('reserveEmptySlot(player, "combat-weapon")', sources["combat"])
        self.assertIn('reserveEmptySlot(player, "death-stone")', sources["death recovery"])
        self.assertIn('reserveEmptySlot(player, "water-clutch")', sources["clutch"])
        self.assertIn('reserveEmptySlot(player, "emergency-water")', sources["clutch"])
        self.assertIn('reserveEmptySlot(player, "block-clutch")', sources["clutch"])

    def test_mounted_horse_exploration_advances_past_unloaded_chunk_edges(self) -> None:
        vehicles = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/automation/HorseWaypointController.java").read_text(encoding="utf-8")
        exploration = vehicles.split("private static void steerExplorationHorse", 1)[1].split("private static void steerExplorationBoat", 1)[0]

        self.assertIn("UNLOADED_CHUNK_ADVANCE_PULSE_TICKS", vehicles)
        self.assertIn("isSafeSupport(minecraft, currentSupport", exploration)
        self.assertIn("setMovementKeys(minecraft, true, false);", exploration)
        self.assertNotIn('pauseMountedExploration(minecraft, "Horse exploration paused at an unloaded chunk boundary.")', exploration)
        self.assertIn("horse.setYRot(player.getYRot());", exploration)

    def test_minecraft_shutdown_stops_baritones_background_worker_executor(self) -> None:
        initializer = (ROOT / "src/client/java/com/tato/potatocraft/fabric/PotatoCraftFabricClient.java").read_text(encoding="utf-8")
        shutdown = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneShutdownController.java").read_text(encoding="utf-8")

        self.assertIn("ClientLifecycleEvents.CLIENT_STOPPING.register", initializer)
        self.assertIn("BaritoneShutdownController.shutdown()", initializer)
        self.assertIn("Baritone.getExecutor()", shutdown)
        self.assertIn("executor instanceof ExecutorService service", shutdown)
        self.assertIn("service.shutdown();", shutdown)
        self.assertIn("!service.isShutdown()", shutdown)

    def test_mining_pauses_for_full_inventory_and_resumes_without_losing_progress(self) -> None:
        gathering = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")

        self.assertIn("private static boolean inventorySpacePausePending;", gathering)
        start = gathering.split("public static boolean startMining(Minecraft minecraft)", 1)[1].split("public static boolean startForestry", 1)[0]
        self.assertIn("inventorySpacePausePending", start)
        self.assertIn("return resumeAfterInventorySpaceAvailable();", start)

        pause = gathering.split("private static void pauseForInventorySpace(Minecraft minecraft)", 1)[1].split("private static boolean resumeAfterInventorySpaceAvailable()", 1)[0]
        self.assertIn("activeGatheredBeforeDump +=", pause)
        self.assertIn("baritone.getMineProcess().cancel();", pause)
        self.assertIn("inventorySpacePausePending = true;", pause)
        self.assertNotIn("stop();", pause)

        resume = gathering.split("private static boolean resumeAfterInventorySpaceAvailable()", 1)[1].split("private static void stopAfterClaimDenial", 1)[0]
        self.assertIn("activeQuantity - activeGatheredBeforeDump", resume)
        self.assertIn("BaritoneSettingsGuard.applyMiningProfile(", resume)
        self.assertIn("currentCount + remaining", resume)
        self.assertIn("inventorySpacePausePending = false;", resume)

        permissions = gathering.split("public static boolean shouldEnforceMiningPermissions()", 1)[1].split("public static String getStatus()", 1)[0]
        self.assertIn("!inventorySpacePausePending", permissions)

    def test_temporary_navigation_cancels_and_restores_gathering_permissions(self) -> None:
        gathering = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        guard = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/baritone/BaritoneSettingsGuard.java").read_text(encoding="utf-8")

        temporary_navigation = guard.split("public static void applyTemporaryNavigationProfile()", 1)[1].split("public static void restoreTemporaryNavigationProfile()", 1)[0]
        self.assertIn("getMineProcess().isActive()", temporary_navigation)
        self.assertIn("getFarmProcess().isActive()", temporary_navigation)
        self.assertIn("throw new IllegalStateException", temporary_navigation)

        gathering_pause = gathering.split("public static void pauseForInventoryDump(Minecraft minecraft)", 1)[1].split("private static void resumeAfterInventoryDump()", 1)[0]
        self.assertLess(gathering_pause.index("baritone.getMineProcess().cancel();"), gathering_pause.index("inventoryDumpResumePending = true;"))
        self.assertIn("baritone.getFarmProcess().onLostControl();", gathering_pause)

        gathering_resume = gathering.split("private static void resumeAfterInventoryDump()", 1)[1].split("public static boolean isRunning()", 1)[0]
        self.assertLess(gathering_resume.index("BaritoneSettingsGuard.applyMiningProfile("), gathering_resume.index("baritone.getMineProcess().mine("))
        self.assertLess(gathering_resume.index("BaritoneSettingsGuard.applyFarmProfile("), gathering_resume.index("baritone.getFarmProcess().farm("))
        self.assertIn("if (!baritone.getMineProcess().isActive())", gathering_resume)

        feature_pause = features.split("public static void pauseForInventoryDump(Minecraft minecraft)", 1)[1].split("private static void resumeMaterialGatherAfterDump(Minecraft minecraft)", 1)[0]
        self.assertIn("|| materialGatherDumpResumePending", feature_pause)
        self.assertLess(feature_pause.index("primary().getMineProcess().cancel();"), feature_pause.index("materialGatherDumpResumePending = true;"))

        feature_resume = features.split("private static void resumeMaterialGatherAfterDump(Minecraft minecraft)", 1)[1].split("public static void suspendForDeath()", 1)[0]
        self.assertLess(feature_resume.index("applyMaterialGatherSettings();"), feature_resume.index("primary().getMineProcess().mine("))
        self.assertIn("if (!primary().getMineProcess().isActive())", feature_resume)

    def test_jei_plugin_entrypoint_resolves_to_registered_plugin_class(self) -> None:
        manifest = json.loads((ROOT / "src/main/resources/fabric.mod.json").read_text(encoding="utf-8"))
        plugin_class = "com.tato.potatocraft.fabric.client.integration.jei.PotatoCraftJeiPlugin"
        plugin_path = ROOT / "src/main/java" / Path(*plugin_class.split(".")).with_suffix(".java")
        plugin_source = plugin_path.read_text(encoding="utf-8")

        self.assertEqual(manifest["entrypoints"]["jei_mod_plugin"], [plugin_class])
        self.assertIn("public final class PotatoCraftJeiPlugin implements IModPlugin", plugin_source)
        self.assertIn("public void onRuntimeAvailable(IJeiRuntime jeiRuntime)", plugin_source)

    def test_full_inventory_sells_only_configured_trash_and_releases_gathering_after_sell(self) -> None:
        root = ROOT / "src/client/java/com/tato/potatocraft/fabric/client"
        sell = (root / "inventory/InventorySellController.java").read_text(encoding="utf-8")
        tracker = (root / "sales/InventoryDeltaTracker.java").read_text(encoding="utf-8")
        cleanup = (root / "gathering/GatheringInventoryCleanup.java").read_text(encoding="utf-8")
        mining = (root / "AutonomousGatheringController.java").read_text(encoding="utf-8")
        features = (root / "BaritoneFeatureController.java").read_text(encoding="utf-8")
        forestry = (root / "gathering/TreeHarvestController.java").read_text(encoding="utf-8")
        dump = (root / "inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        runtime = (root / "ClientRuntime.java").read_text(encoding="utf-8")

        self.assertIn('sendCommand(minecraft, "sellgui")', sell)
        self.assertIn("InventoryDeltaTracker.register();", sell)
        self.assertIn("InventoryDeltaTracker.beginAutomatedSellSession();", sell)
        self.assertIn("InventoryDeltaTracker.isCurrentSellMenu(currentMenu)", sell)
        self.assertIn("ContainerInput.QUICK_MOVE", sell)
        self.assertIn("FIRST_MAIN_INVENTORY_SLOT = 9", sell)
        self.assertIn("LAST_MAIN_INVENTORY_SLOT = 36", sell)
        self.assertIn("GatheringInventoryCleanup.isConfiguredTrashStack", sell)
        self.assertIn("public static boolean isCurrentSellMenu(AbstractContainerMenu menu)", tracker)
        self.assertIn("stack.getItem() instanceof BlockItem", cleanup)
        self.assertIn("isProtected(stack)", cleanup)
        self.assertIn("public static boolean isConfiguredTrashStack", cleanup)

        self.assertIn('InventorySellController.start(minecraft, "Mining"', mining)
        self.assertIn('InventorySellController.start(minecraft, "Builder gathering"', features)
        self.assertIn('InventorySellController.start(minecraft, "Forestry"', forestry)
        self.assertIn("InventorySellController.start(minecraft, taskName, trashItemIds)", dump)
        request = dump.split("public static boolean requestIfNeeded(Minecraft minecraft)", 1)[1].split("public static void tick(Minecraft minecraft)", 1)[0]
        self.assertLess(request.index("InventorySellController.start(minecraft, taskName, trashItemIds)"),
            request.index("GatheringInventoryCleanup.dropConfiguredTrash("))
        self.assertLess(request.index("InventorySellController.start(minecraft, taskName, trashItemIds)"),
            request.index("AutonomousGatheringController.pauseForInventoryDump(minecraft);"))
        self.assertIn("InventorySellController.tick(minecraft);", runtime)
        self.assertIn("if (InventorySellController.isRunning())", mining)

    def test_inventory_dump_starts_for_a_gathering_space_pause_even_with_empty_slots(self) -> None:
        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        mining = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        forestry = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8")

        request = dump.split("public static boolean requestIfNeeded(Minecraft minecraft)", 1)[1].split("public static void tick(Minecraft minecraft)", 1)[0]
        self.assertIn("freeSlots > ClientConfig.inventoryDumpFreeSlots && !inventorySpacePausePending", request)
        self.assertIn("AutonomousGatheringController.isPausedForInventorySpace()", request)
        self.assertIn("BaritoneFeatureController.isMaterialGatheringPausedForInventorySpace()", request)
        self.assertIn("TreeHarvestController.isPausedForInventorySpace()", request)
        self.assertIn("TreeHarvestController.pauseForInventoryDump();", request)
        self.assertIn("AutonomousGatheringController.pauseForInventoryDump(minecraft);", request)
        self.assertIn("BaritoneFeatureController.pauseForInventoryDump(minecraft);", request)
        resume_gate = request.split("boolean taskCanResume =", 1)[1].split("if (!hasEligibleMainInventoryItems(minecraft))", 1)[0]
        self.assertIn("AutonomousGatheringController.hasInventorySpaceForPausedMining(minecraft)", resume_gate)
        self.assertIn("BaritoneFeatureController.hasInventorySpaceForPausedMaterialGathering(minecraft)", resume_gate)
        self.assertIn("TreeHarvestController.hasInventorySpaceForPausedForestry(minecraft)", resume_gate)
        self.assertIn("public static boolean isPausedForInventorySpace()", mining)
        self.assertIn("public static boolean isMaterialGatheringPausedForInventorySpace()", features)
        self.assertIn("public static boolean isPausedForInventorySpace()", forestry)

    def test_mining_and_forestry_return_commands_are_configurable_and_persisted(self) -> None:
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientConfig.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")
        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        sender = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ServerHomeCommandController.java").read_text(encoding="utf-8")

        self.assertIn('public static String miningReturnCommand = "/home mine";', config)
        self.assertIn('public static String forestryReturnCommand = "/home trees";', config)
        self.assertIn('properties.setProperty("miningReturnCommand", miningReturnCommand);', config)
        self.assertIn('properties.setProperty("forestryReturnCommand", forestryReturnCommand);', config)
        self.assertIn('this.addLabel("RETURN TO MINE AFTER INVENTORY DUMP"', screen)
        self.assertIn('this.addLabel("RETURN TO TREES AFTER INVENTORY DUMP"', screen)
        self.assertIn("ClientConfig.miningReturnCommand = this.miningReturnCommandEdit.getValue().trim();", screen)
        self.assertIn("ClientConfig.forestryReturnCommand = this.forestryReturnCommandEdit.getValue().trim();", screen)
        self.assertIn("forestryActive", dump)
        self.assertIn("ClientConfig.forestryReturnCommand.trim()", dump)
        self.assertIn("ClientConfig.miningReturnCommand.trim()", dump)
        self.assertIn("ServerHomeCommandController.sendCommand(minecraft, command)", dump)
        self.assertIn("public static boolean sendCommand(Minecraft minecraft, String configuredCommand)", sender)
        self.assertIn('state = DumpState.RETURN_COMMAND_WAIT;', dump)

    def test_forestry_full_inventory_and_builder_gather_pause_instead_of_discarding_work(self) -> None:
        forestry = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8")
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")

        forestry_full = forestry.split("if (minecraft.gui.screen() == null && !hasInventorySpace(minecraft))", 1)[1].split("if (exploring && currentTarget == null)", 1)[0]
        self.assertIn("inventorySpacePausePending = true;", forestry_full)
        self.assertIn("PROCESS.deactivate();", forestry_full)
        self.assertNotIn("stopInternal(true);", forestry_full)
        self.assertIn("if (inventorySpacePausePending)", forestry)
        self.assertIn("currentDropTarget.blockPosition()", forestry)
        self.assertIn("PROCESS.setTarget(currentTarget);", forestry)

        gather = features.split('if (activeFeature.equals("Material gathering"))', 1)[1].split('if (activeFeature.equals("Excavation"))', 1)[0]
        self.assertIn("pauseMaterialGatherForInventorySpace(minecraft);", gather)
        self.assertIn("Builder gathering paused: waiting for sell, storage, or a free slot.", gather)
        full_inventory_branch = gather.split("if (minecraft.gui.screen() == null && gatherItem != null", 1)[1].split("if (baritone.getMineProcess().isActive())", 1)[0]
        self.assertNotIn("materialGatherTasks = List.of();", full_inventory_branch)
        self.assertIn("materialGatherSpacePausePending", features)
        self.assertIn("materialGatherSpacePausePending = false;", features)

    def test_builder_inventory_wait_does_not_restart_or_repeat_a_dump(self) -> None:
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")

        pause = features.split("private static void pauseMaterialGatherForInventorySpace(Minecraft minecraft)", 1)[1].split("public static void pauseForInventoryDump(Minecraft minecraft)", 1)[0]
        self.assertIn("primary().getMineProcess().cancel();", pause)
        self.assertIn("materialGatherSpacePausePending = true;", pause)
        self.assertNotIn("materialGatherDumpResumePending = true;", pause)

        dump_pause = features.split("public static void pauseForInventoryDump(Minecraft minecraft)", 1)[1].split("private static void resumeMaterialGatherAfterDump(Minecraft minecraft)", 1)[0]
        self.assertIn("materialGatherSpacePausePending = false;", dump_pause)
        self.assertIn("materialGatherDumpResumePending = true;", dump_pause)

        request = dump.split("public static boolean requestIfNeeded(Minecraft minecraft)", 1)[1].split("public static void tick(Minecraft minecraft)", 1)[0]
        self.assertIn("BaritoneFeatureController.isMaterialGatheringPausedForInventorySpace()", request)

    def test_mining_recovers_nearby_dropped_items_after_inventory_dump(self) -> None:
        gathering = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")

        self.assertIn("BaritoneSettingsGuard.applyNavigationProfile();", gathering)
        self.assertIn("baritone.getFollowProcess().pickup(ItemPickupFilterController::shouldPickup);", gathering)
        self.assertIn("private static void tickInventoryDumpDropRecovery()", gathering)
        self.assertIn("INVENTORY_DUMP_PICKUP_MAX_TICKS = 160", gathering)
        self.assertIn("INVENTORY_DUMP_PICKUP_EMPTY_TICKS = 10", gathering)
        self.assertIn("baritone.getFollowProcess().cancel();", gathering)
        self.assertIn("inventoryDumpResumePending = true;", gathering)

        space_resume = gathering.split("private static boolean resumeAfterInventorySpaceAvailable()", 1)[1].split("private static void stopAfterClaimDenial", 1)[0]
        dump_resume = gathering.split("private static void resumeAfterInventoryDump()", 1)[1].split("private static boolean isRunning()", 1)[0]
        self.assertIn("beginNearbyInventoryDropRecovery(minecraft, baritone)", space_resume)
        self.assertLess(space_resume.index("beginNearbyInventoryDropRecovery("), space_resume.index("baritone.getMineProcess().mine("))
        self.assertIn("activeGatheredBeforeDump += Math.max(0, currentCount - activeStartingCount);", dump_resume)

    def test_builder_auto_crafting_uses_jei_transfer_instead_of_recipe_book_unlocks(self) -> None:
        planner = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/integration/jei/SchematicMaterialPlanner.java").read_text(encoding="utf-8")
        crafter = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/integration/jei/AutoCraftController.java").read_text(encoding="utf-8")

        self.assertIn("RecipeHolder<CraftingRecipe> recipe", planner)
        self.assertIn("IRecipeSlotsView recipeSlots", planner)
        self.assertIn("layout.getRecipeSlotsView()", planner)
        self.assertIn("getRecipeTransferManager().getRecipeTransferHandler(menu, category)", crafter)
        self.assertIn("transferHandler.transferRecipe(", crafter)
        self.assertIn("step.recipeSlots()", crafter)
        self.assertNotIn("RecipeDisplayId", crafter)
        self.assertNotIn("getRecipeBook().getCollections()", crafter)

    def test_crop_farming_uses_bare_hands_and_restores_tool_settings(self) -> None:
        guard = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/baritone/BaritoneSettingsGuard.java").read_text(encoding="utf-8")

        farm_profile = guard.split("public static void applyFarmProfile(", 1)[1].split("public static void applyBuilderProfile()", 1)[0]
        farm_permissions = guard.split("public static void ensureFarmingPermissions()", 1)[1].split("public static void ensureExcavationPermissions()", 1)[0]
        restore = guard.split("public static void restore()", 1)[1].split("private static final class TemporaryNavigationSnapshot", 1)[0]
        capture = guard.split("private static Settings capture()", 1)[1].split("private static void applyNavigationSettings", 1)[0]

        self.assertIn("settings.autoTool.value = false;", farm_profile)
        self.assertIn("settings.assumeExternalAutoTool.value = false;", farm_profile)
        self.assertIn("settings.autoTool.value = false;", farm_permissions)
        self.assertIn("settings.assumeExternalAutoTool.value = false;", farm_permissions)
        self.assertIn("previousAutoTool = settings.autoTool.value;", capture)
        self.assertIn("settings.autoTool.value = previousAutoTool;", restore)

    def test_gathering_junk_cleanup_is_allowlisted_and_protects_important_items(self) -> None:
        cleanup = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/GatheringInventoryCleanup.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientConfig.java").read_text(encoding="utf-8")
        mining = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")
        forestry = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8")

        self.assertIn("instanceof BlockItem", cleanup)
        self.assertIn("allowedItems.contains(itemId)", cleanup)
        self.assertIn("ContainerInput.THROW", cleanup)
        self.assertIn("stack.isDamageableItem()", cleanup)
        self.assertIn("stack.isEnchanted()", cleanup)
        self.assertIn("DataComponents.CUSTOM_NAME", cleanup)
        self.assertIn("DataComponents.FOOD", cleanup)
        self.assertIn("minecraft:cobblestone", config)
        self.assertIn("minecraft:andesite", config)
        self.assertIn("minecraft:tuff", config)
        self.assertIn("GatheringInventoryCleanup.dropConfiguredTrash(", mining)
        self.assertIn("GatheringInventoryCleanup.dropConfiguredTrash(", forestry)

    def test_mining_and_forestry_have_separate_settings_tabs(self) -> None:
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientConfig.java").read_text(encoding="utf-8")

        self.assertIn('MINING("Mining", "Gameplay")', screen)
        self.assertIn('FORESTRY("Forestry", "Gameplay")', screen)
        self.assertIn('if ("GATHERING".equalsIgnoreCase(ClientConfig.lastSettingsTab))', screen)
        self.assertIn("ClientConfig.miningAutoDropJunkEnabled", screen)
        self.assertIn("ClientConfig.forestryAutoDropJunkEnabled", screen)
        self.assertIn("ClientConfig.miningAutoLootChestsEnabled", screen)
        self.assertIn("miningTrashItemIds", config)
        self.assertIn("forestryTrashItemIds", config)

    def test_nearby_dungeon_loot_handles_chests_and_mineshaft_minecarts_safely(self) -> None:
        loot = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/NearbyLootController.java").read_text(encoding="utf-8")
        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        runtime = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientRuntime.java").read_text(encoding="utf-8")

        self.assertIn("hasDungeonFeatureNearby(minecraft, position)", loot)
        self.assertIn("Blocks.SPAWNER", loot)
        self.assertIn("Blocks.COBWEB", loot)
        self.assertIn("Blocks.RAIL", loot)
        self.assertIn("MinecartChest.class", loot)
        self.assertIn("isValuableLoot(stack)", loot)
        self.assertIn("InventoryDumpController.isRegisteredDumpPoint(minecraft, position)", loot)
        self.assertIn("public static boolean isRegisteredDumpPoint", dump)
        self.assertIn("NearbyLootController.tick(minecraft);", runtime)

    def test_dungeon_looter_skips_both_halves_of_registered_double_chests(self) -> None:
        dump = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/inventory/InventoryDumpController.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")

        helper = dump.split("public static boolean isRegisteredDumpPoint", 1)[1].split("public static List<DumpPoint>", 1)[0]
        self.assertIn("registered.distManhattan(position) == 1", helper)
        self.assertIn("instanceof ChestBlock", helper)
        self.assertIn("import com.tato.potatocraft.fabric.client.inventory.NearbyLootController;", screen)
        self.assertIn("this.activeTab == SettingsTab.MINING", screen)
        self.assertIn("this.activeTab == SettingsTab.FORESTRY", screen)
        self.assertNotIn("SettingsTab.GATHERING", screen)

    def test_legacy_shop_and_stockpile_selling_are_removed(self) -> None:
        root = ROOT / "src/client/java/com/tato/potatocraft/fabric/client"
        screen = (root / "gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")
        config = (root / "ClientConfig.java").read_text(encoding="utf-8")
        runtime = (root / "ClientRuntime.java").read_text(encoding="utf-8")
        dump = (root / "inventory/InventoryDumpController.java").read_text(encoding="utf-8")

        self.assertFalse((root / "inventory/CobbleSellController.java").exists())
        self.assertFalse((root / "inventory/ShopPurchaseController.java").exists())
        for source in (screen, config, runtime, dump):
            self.assertNotIn("cobbleSell", source)
            self.assertNotIn("shopPurchase", source)
            self.assertNotIn("COBBLE_SALE", source)
        self.assertNotIn("Shop(\"Shop\"", screen)

    def test_settings_parent_options_screen_does_not_cancel_active_mining(self) -> None:
        pause = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/baritone/BaritoneScreenPauseController.java").read_text(encoding="utf-8")

        self.assertIn("import net.minecraft.client.gui.screens.options.OptionsScreen;", pause)
        self.assertIn("boolean potatoCraftTaskActive = AutonomousGatheringController.isRunning()", pause)
        self.assertIn("boolean potatoCraftSettingsFlowOpen = settingsScreenOpen", pause)
        self.assertIn("(potatoCraftTaskActive && minecraft.gui.screen() instanceof OptionsScreen)", pause)
        self.assertIn("&& !potatoCraftSettingsFlowOpen;", pause)

    def test_mining_permissions_are_reasserted_after_client_controller_ticks(self) -> None:
        runtime = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientRuntime.java").read_text(encoding="utf-8")
        gathering = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")
        mixin = (ROOT / "src/client/java/com/tato/potatocraft/fabric/mixin/client/MineProcessMixin.java").read_text(encoding="utf-8")

        enforcement = gathering.split("public static boolean shouldEnforceMiningPermissions()", 1)[1].split("public static String getStatus()", 1)[0]
        self.assertIn("!inventoryDumpResumePending", enforcement)
        self.assertIn("AutonomousGatheringController.shouldEnforceMiningPermissions()", runtime)
        self.assertGreater(runtime.rindex("BaritoneSettingsGuard.ensureMiningPermissions();"), runtime.rindex("MovementController.tick(minecraft);"))
        self.assertIn('at = @At("HEAD")', mixin)
        self.assertIn('at = @At("TAIL")', mixin)
        self.assertIn("potatoCraft$reassertMiningPermissionsAfterTick", mixin)

    def test_forestry_does_not_wait_for_leaves_held_by_another_trunk(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8")

        self.assertIn("if (state.is(BlockTags.LOGS))", source)
        selection = source.split("for (BlockPos candidate : scanCandidates)", 1)[1].split("BlockPos base =", 1)[0]
        self.assertIn("!allowedLogSet.contains(minecraft.level.getBlockState(candidate).getBlock())", selection)
        self.assertIn("currentTreeHasSharedCanopy = hasNearbyUnharvestedLeafSupportingLogs", selection)

        shared_support = source.split("private static boolean hasNearbyUnharvestedLeafSupportingLogs", 1)[1].split("private static boolean hasNaturalLeavesNearLog", 1)[0]
        self.assertIn("harvested.contains(candidate)", shared_support)
        self.assertIn("hasNaturalLeavesNearLog(minecraft, candidate)", shared_support)

        drop_start = source.split("private static void beginDropRecovery(Minecraft minecraft)", 1)[1].split("private static boolean tickDropRecovery", 1)[0]
        self.assertIn("dropSettleTicks = currentTreeHasSharedCanopy ? 0 : DROP_SETTLE_TICKS;", drop_start)

        drop_recovery = source.split("private static boolean tickDropRecovery(Minecraft minecraft)", 1)[1].split("private static ItemEntity findNearestForestryDrop", 1)[0]
        self.assertIn("SHARED_CANOPY_EMPTY_WAIT_TICKS", drop_recovery)
        self.assertIn("nearby trunks still support shared leaves; moving to the next tree.", drop_recovery)

        finish = source.split("private static void finishCurrentTree(Minecraft minecraft)", 1)[1].split("private static Block resolveSapling", 1)[0]
        self.assertIn("currentTreeHasSharedCanopy = false;", finish)

    def test_auto_tool_only_yields_when_combat_actually_owns_the_player(self) -> None:
        root = ROOT / "src/client/java/com/tato/potatocraft/fabric/client"
        tool = (root / "gathering/AutoToolSwitcher.java").read_text(encoding="utf-8")
        threat = (root / "survival/ThreatHandlingController.java").read_text(encoding="utf-8")

        self.assertNotIn("ThreatHandlingController.hasCurrentThreat()", tool)
        self.assertEqual(tool.count("ThreatHandlingController.isCombatControlActive()"), 2)
        combat_state = threat.split("public static boolean isCombatControlActive()", 1)[1].split("public static boolean hasImmediateThreat()", 1)[0]
        self.assertIn("pauseProcess != null", combat_state)
        self.assertIn("pauseProcess.isActive()", combat_state)
        self.assertIn("!retreating", combat_state)
        self.assertIn("!hazardRetreating", combat_state)
        self.assertIn("!groupRetreating", combat_state)

        enforcer = threat.split("public static void enforceCombatWeaponSelection", 1)[1].split("private static int findBestWeaponSlot", 1)[0]
        self.assertIn("!pauseProcess.isActive()", enforcer)

    def test_forestry_accepts_leafless_fallen_and_mushroom_logs(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gathering/TreeHarvestController.java").read_text(encoding="utf-8")

        selection = source.split("List<BlockPos> cluster = collectConnectedLogs", 1)[1].split("BlockPos base =", 1)[0]
        self.assertIn("hasNaturalLeaves(minecraft, cluster)", selection)
        self.assertIn("!isLeaflessLogCluster(minecraft, cluster)", selection)
        self.assertIn("state.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y", source)
        self.assertIn("hasHorizontalLog(minecraft, logs) && hasNearbyMushrooms(minecraft, logs)", source)
        self.assertIn('path.contains("mushroom") || path.contains("fungus")', source)
        self.assertIn("currentSapling = hasLeaves ? resolveSapling(logType) : null;", source)

    def test_gathering_enforces_allow_break_at_mine_process_tick(self) -> None:
        features = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/BaritoneFeatureController.java").read_text(encoding="utf-8")
        mixin = (ROOT / "src/client/java/com/tato/potatocraft/fabric/mixin/client/MineProcessMixin.java").read_text(encoding="utf-8")
        guard = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/baritone/BaritoneSettingsGuard.java").read_text(encoding="utf-8")
        gathering = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/AutonomousGatheringController.java").read_text(encoding="utf-8")

        self.assertIn('return activeFeature.equals("Material gathering");', features)
        self.assertIn("public static boolean isMiningActive()", gathering)
        self.assertIn("AutonomousGatheringController.isMiningActive()", mixin)
        self.assertIn("BaritoneFeatureController.isMaterialGatheringActive()", mixin)
        self.assertIn("BaritoneSettingsGuard.ensureMiningPermissions();", mixin)
        self.assertIn("settings.allowBreak.value = true;", guard)

    def test_creeper_fuse_raises_shield_before_emergency_retreat(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/ThreatHandlingController.java").read_text(encoding="utf-8")

        self.assertIn("import net.minecraft.world.entity.monster.Creeper;", source)
        tick_start = source.index("public static void tick(Minecraft minecraft)")
        shield_check = source.index("shouldBlockCreeperExplosion(minecraft, player, currentThreat)", tick_start)
        critical_health_check = source.index("if (SurvivalController.isCriticalHealthMode())", shield_check)
        self.assertLess(shield_check, critical_health_check)

        shield_branch = source[shield_check:critical_health_check]
        self.assertIn("holdShield(minecraft, player)", shield_branch)
        self.assertIn("pauseProcess.setRetreatGoal(null);", shield_branch)
        self.assertIn("pauseProcess.setActive(true);", shield_branch)
        self.assertIn('status = "Shielding against creeper explosion";', shield_branch)

        helper_start = source.index("private static boolean shouldBlockCreeperExplosion(")
        helper_end = source.index("private static boolean holdShield(", helper_start)
        helper = source[helper_start:helper_end]
        self.assertIn("creeper.getSwellDir() > 0 || creeper.isIgnited()", helper)
        self.assertIn("player.hasLineOfSight(creeper)", helper)
        self.assertNotIn("AutoTotemController.isTotemEquipped()", helper)
        self.assertIn("public static boolean isShieldBlockingAgainstCreeper()", source)

        totem = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/AutoTotemController.java").read_text(encoding="utf-8")
        self.assertIn("ThreatHandlingController.isShieldBlockingAgainstCreeper()", totem)
        self.assertIn('status = "Creeper shield active; emergency totem remains safely stored";', totem)
        self.assertIn("AutoTotemController.isTotemEquipped()", helper)
        self.assertIn("player.getOffhandItem().is(Items.SHIELD) || findShieldSlot(player) >= 0", helper)

    def test_settings_screen_restores_and_persists_last_tab(self) -> None:
        config = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/ClientConfig.java").read_text(encoding="utf-8")
        screen = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/gui/PotatoCraftSettingsScreen.java").read_text(encoding="utf-8")

        self.assertIn('public static String lastSettingsTab = "GENERAL";', config)
        self.assertIn('readString(properties, "lastSettingsTab", lastSettingsTab, 32)', config)
        self.assertIn('properties.setProperty("lastSettingsTab", lastSettingsTab);', config)
        self.assertIn("this.activeTab = getSavedTab();", screen)
        self.assertIn("SettingsTab.valueOf(ClientConfig.lastSettingsTab)", screen)
        self.assertIn("catch (IllegalArgumentException | NullPointerException exception)", screen)

        select_tab = screen.split("private void selectTab(SettingsTab tab)", 1)[1].split("private int getContentViewportTop()", 1)[0]
        self.assertIn("ClientConfig.lastSettingsTab = tab.name();", select_tab)
        self.assertLess(select_tab.index("ClientConfig.lastSettingsTab = tab.name();"), select_tab.index("this.ClientConfigSave();"))

        close = screen.split("public void onClose()", 1)[1].split("private static double parseDecimal", 1)[0]
        self.assertIn("ClientConfig.lastSettingsTab = this.activeTab.name();", close)
        self.assertIn("ClientConfig.save();", close)

    def test_threat_detection_uses_configured_radius_and_catches_aggro_mobs(self) -> None:
        source = (ROOT / "src/client/java/com/tato/potatocraft/fabric/client/survival/ThreatHandlingController.java").read_text(encoding="utf-8")

        self.assertIn("private static double getThreatDetectionRadiusSquared()", source)
        self.assertIn("double scanRadius = ClientConfig.threatDetectionRadius;", source)
        mining_trigger = source.split("private static double getMiningRetreatTriggerDistanceSquared", 1)[1].split("private static int getThreatPriority", 1)[0]
        self.assertIn("return getThreatDetectionRadiusSquared();", mining_trigger)
        self.assertIn("double radiusSquared = getThreatDetectionRadiusSquared();", source)
        self.assertNotIn("CREEPER_ALERT_DISTANCE", source)
        self.assertNotIn("PRESSURING_HOSTILE_RADIUS", source)
        self.assertIn("mob.getTarget() == player", source)
        self.assertIn("private static boolean isHostileThreat(Mob mob, LocalPlayer player)", source)
        self.assertIn("currentThreat = null;\n                currentThreatLockTicks = 0;", source)
        self.assertIn("default -> ThreatKind.DANGEROUS_NON_MELEE;", source)

    def test_ranged_combat_raises_shield_once_and_keeps_sword_selected(self) -> None:
        root = ROOT / "src/client/java/com/tato/potatocraft/fabric/client"
        threat = (root / "survival/ThreatHandlingController.java").read_text(encoding="utf-8")
        runtime = (root / "ClientRuntime.java").read_text(encoding="utf-8")

        ranged = threat.split("boolean rangedThreat = shouldUseShield", 1)[1].split("if (!rangedThreat)", 1)[0]
        shield = threat.split("private static boolean holdShield", 1)[1].split("/** Lowers the shield", 1)[0]
        self.assertLess(ranged.index("selectWeapon(player);"), ranged.index("if (holdShield(minecraft, player))"))
        self.assertNotIn("restoreSelectedSlot(player);", ranged)
        self.assertIn("pauseProcess.setActive(true);", ranged)
        self.assertIn("if (shieldInventorySlot < 0)", shield)
        self.assertIn("Waiting for the shield swap to be confirmed", shield)
        self.assertIn("SHIELD_SWAP_CONFIRM_TIMEOUT_TICKS", shield)
        self.assertIn("player.getOffhandItem().is(Items.SHIELD)", shield)
        self.assertIn("player.stopUsingItem();", shield)
        self.assertIn("enforceCombatWeaponSelection", threat)
        shield_policy = threat.split("private static boolean shouldUseShield", 1)[1].split("private static int findShieldSlot", 1)[0]
        totem = (root / "survival/AutoTotemController.java").read_text(encoding="utf-8")
        self.assertNotIn("AutoTotemController.isTotemEquipped()", shield_policy)
        self.assertIn("isShieldProtectingAgainstRangedThreat()", totem)
        self.assertLess(totem.index("isShieldProtectingAgainstRangedThreat()"), totem.index("boolean shouldEquip"))
        self.assertGreater(
            runtime.rindex("ThreatHandlingController.enforceCombatWeaponSelection(minecraft);"),
            runtime.rindex("BaritoneFeatureController.tick(minecraft);")
        )
        self.assertGreater(
            runtime.rindex("ThreatHandlingController.enforceCombatWeaponSelection(minecraft);"),
            runtime.rindex("MovementController.tick(minecraft);")
        )

    def test_nuclearcraft_safety_log_is_bounded_and_throttled(self) -> None:
        source = (ROOT / "computercraft" / "nuclearcraft" / "safety.lua").read_text(encoding="utf-8")
        self.assertIn("MAX_LOG_BYTES = 16 * 1024", source)
        self.assertIn("fs.getSize(LOG_FILE) >= MAX_LOG_BYTES", source)
        self.assertIn("READ_ERROR_LOG_INTERVAL_SECONDS = 30", source)
        self.assertIn("now - lastReadErrorLog >= READ_ERROR_LOG_INTERVAL_SECONDS", source)


if __name__ == "__main__":
    unittest.main()
