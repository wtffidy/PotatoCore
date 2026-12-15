package com.tato.potatocraft.fabric.client.inventory;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BlockInteractionGuard;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.gathering.GatheringInventoryCleanup;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Opens nearby mineshaft and dungeon chests during standalone mining and takes only valuable loot.
 * Supports chest blocks and chest minecarts; ordinary storage chests are never opened.
 */
public final class NearbyLootController {
    private static final int SCAN_INTERVAL_TICKS = 20;
    private static final int SCAN_HORIZONTAL_RADIUS = 8;
    private static final int SCAN_VERTICAL_RADIUS = 4;
    private static final int LOOT_RANGE_SQUARED = 25;
    private static final int MENU_SYNC_TICKS = 4;
    private static final int OPEN_TIMEOUT_TICKS = 50;
    private static final int MAX_VISITED_CONTAINERS = 512;
    private static final Set<String> VISITED_CONTAINERS = new LinkedHashSet<>();

    private static boolean running;
    private static LootState state = LootState.IDLE;
    private static BlockPos target;
    private static int scanTicks;
    private static int waitTicks;
    private static int chestSlotCount;
    private static int menuSlot;
    private static int transferSlot = -1;
    private static int transferCount;
    private static String worldKey = "";
    private static String status = "Dungeon chest looting idle";

    private NearbyLootController() {
    }

    private enum LootState {
        IDLE,
        OPENING,
        LOOTING
    }

    /** Scans only during autonomous mining and handles one nearby dungeon container at a time. */
    public static void tick(Minecraft minecraft) {
        if (!ClientConfig.miningAutoLootChestsEnabled || !canRunWorld(minecraft)) {
            if (running) stopForSafety("Dungeon chest looting paused for safety.");
            scanTicks = 0;
            return;
        }

        updateWorldKey(minecraft);
        if (running) {
            if (minecraft.gui.screen() != null && !(minecraft.player.containerMenu instanceof ChestMenu)) {
                finish(minecraft, "Dungeon chest screen changed; mining can resume.");
                return;
            }
            tickActive(minecraft);
            return;
        }

        if (minecraft.gui.screen() != null || !AutonomousGatheringController.isMiningActive()
            || InventoryDumpController.isRunning() || CobbleSellController.isRunning()
            || ShopPurchaseController.isRunning()) {
            return;
        }

        if (++scanTicks < SCAN_INTERVAL_TICKS) return;
        scanTicks = 0;

        ChestTarget chest = findNearbyDungeonChest(minecraft);
        if (chest == null) return;

        target = chest.position();
        markVisited(chest);
        AutonomousGatheringController.pauseForInventoryDump(minecraft);
        running = true;
        state = LootState.OPENING;
        waitTicks = 0;
        chestSlotCount = 0;
        menuSlot = 0;
        transferSlot = -1;
        transferCount = 0;

        if (chest.minecart() != null) {
            MinecartChest minecart = chest.minecart();
            minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, minecart.position());
            EntityHitResult hit = new EntityHitResult(minecart, minecart.position());
            minecraft.gameMode.interact(minecraft.player, minecart, hit, InteractionHand.MAIN_HAND);
            status = "Opening mineshaft chest minecart near " + format(target) + ".";
        } else {
            minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, chest.hit().aimPoint());
            minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND, chest.hit().hit());
            status = "Opening dungeon chest at " + format(target) + ".";
        }
    }

    /** Stops a loot interaction without discarding items that remain in the container. */
    public static void stopForSafety(String reason) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }
        resetActiveState();
        status = reason == null || reason.isBlank() ? "Dungeon chest looting stopped." : reason;
    }

    public static void stop() {
        stopForSafety("Dungeon chest looting stopped.");
    }

    public static boolean isRunning() {
        return running;
    }

    public static String getStatus() {
        return status;
    }

    private static void tickActive(Minecraft minecraft) {
        if (state == LootState.OPENING) {
            if (minecraft.player.containerMenu instanceof ChestMenu chestMenu) {
                chestSlotCount = chestMenu.getContainer().getContainerSize();
                menuSlot = 0;
                waitTicks = 0;
                state = LootState.LOOTING;
                status = "Checking dungeon/mineshaft container for valuable items.";
                return;
            }
            if (++waitTicks >= OPEN_TIMEOUT_TICKS) {
                finish(minecraft, "Could not open nearby dungeon/mineshaft container; leaving it untouched.");
            }
            return;
        }

        if (state != LootState.LOOTING) {
            finish(minecraft, "Dungeon chest looting ended safely.");
            return;
        }
        if (!(minecraft.player.containerMenu instanceof ChestMenu chestMenu)) {
            finish(minecraft, "Dungeon chest closed; mining can resume.");
            return;
        }

        if (transferSlot >= 0) {
            if (waitTicks > 0 && --waitTicks > 0) return;
            ItemStack current = chestMenu.getSlot(transferSlot).getItem();
            boolean sourceReduced = current.isEmpty() || current.getCount() < transferCount;
            menuSlot = sourceReduced && !current.isEmpty() ? transferSlot : transferSlot + 1;
            transferSlot = -1;
            transferCount = 0;
        }

        while (menuSlot < chestSlotCount) {
            ItemStack stack = chestMenu.getSlot(menuSlot).getItem();
            if (stack.isEmpty() || !isValuableLoot(stack)) {
                menuSlot++;
                continue;
            }

            if (!hasRoomFor(minecraft, stack)) {
                int dropped = GatheringInventoryCleanup.dropConfiguredTrash(
                    minecraft,
                    ClientConfig.miningAutoDropJunkEnabled,
                    ClientConfig.miningTrashItemIds
                );
                if (dropped == 0 || !hasRoomFor(minecraft, stack)) {
                    finish(minecraft, "Inventory full; valuable chest loot was left safely in the chest.");
                    return;
                }
            }

            transferSlot = menuSlot;
            transferCount = stack.getCount();
            minecraft.gameMode.handleContainerInput(
                chestMenu.containerId,
                menuSlot,
                0,
                ContainerInput.QUICK_MOVE,
                minecraft.player
            );
            waitTicks = MENU_SYNC_TICKS;
            status = "Taking valuable loot: " + stack.getHoverName().getString() + ".";
            return;
        }

        finish(minecraft, "Dungeon chest checked. Valuable loot collected; mining can resume.");
    }

    private static boolean canRunWorld(Minecraft minecraft) {
        return minecraft != null && minecraft.player != null && minecraft.level != null && minecraft.gameMode != null
            && minecraft.player.isAlive() && !minecraft.player.isPassenger()
            && !AutoClutchController.isClutchPending()
            && !ThreatHandlingController.hasCurrentThreat()
            && !ThreatHandlingController.isRetreating()
            && !SurvivalController.isCriticalHealthMode();
    }

    private static ChestTarget findNearbyDungeonChest(Minecraft minecraft) {
        BlockPos playerPosition = minecraft.player.blockPosition();
        ChestTarget nearest = null;
        double nearestDistance = Double.MAX_VALUE;

        for (int y = -SCAN_VERTICAL_RADIUS; y <= SCAN_VERTICAL_RADIUS; y++) {
            for (int x = -SCAN_HORIZONTAL_RADIUS; x <= SCAN_HORIZONTAL_RADIUS; x++) {
                for (int z = -SCAN_HORIZONTAL_RADIUS; z <= SCAN_HORIZONTAL_RADIUS; z++) {
                    BlockPos position = playerPosition.offset(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)
                        || !(minecraft.level.getBlockState(position).getBlock() instanceof ChestBlock)
                        || InventoryDumpController.isRegisteredDumpPoint(minecraft, position)
                        || VISITED_CONTAINERS.contains(blockKey(position))) {
                        continue;
                    }

                    double distance = minecraft.player.distanceToSqr(Vec3.atCenterOf(position));
                    if (distance > LOOT_RANGE_SQUARED || distance >= nearestDistance
                        || !hasDungeonFeatureNearby(minecraft, position)) {
                        continue;
                    }

                    BlockInteractionGuard.TargetHit hit = BlockInteractionGuard.findVisibleHit(minecraft, position);
                    if (hit == null) continue;
                    nearest = new ChestTarget(position.immutable(), hit, null);
                    nearestDistance = distance;
                }
            }
        }

        AABB searchArea = minecraft.player.getBoundingBox().inflate(
            SCAN_HORIZONTAL_RADIUS,
            SCAN_VERTICAL_RADIUS,
            SCAN_HORIZONTAL_RADIUS
        );
        for (MinecartChest minecart : minecraft.level.getEntitiesOfClass(
            MinecartChest.class,
            searchArea,
            candidate -> candidate.isAlive()
        )) {
            if (VISITED_CONTAINERS.contains(minecartKey(minecart))) continue;
            double distance = minecraft.player.distanceToSqr(minecart);
            BlockPos position = minecart.blockPosition();
            if (distance > LOOT_RANGE_SQUARED || distance >= nearestDistance
                || !hasDungeonFeatureNearby(minecraft, position)) {
                continue;
            }

            nearest = new ChestTarget(position.immutable(), null, minecart);
            nearestDistance = distance;
        }

        return nearest;
    }

    private static boolean hasDungeonFeatureNearby(Minecraft minecraft, BlockPos chest) {
        for (int y = -3; y <= 3; y++) {
            for (int x = -8; x <= 8; x++) {
                for (int z = -8; z <= 8; z++) {
                    BlockPos position = chest.offset(x, y, z);
                    if (!minecraft.level.hasChunkAt(position)) continue;
                    BlockState blockState = minecraft.level.getBlockState(position);
                    if (blockState.is(Blocks.SPAWNER) || blockState.is(Blocks.COBWEB)
                        || blockState.is(Blocks.RAIL) || blockState.is(Blocks.POWERED_RAIL)
                        || blockState.is(Blocks.DETECTOR_RAIL) || blockState.is(Blocks.ACTIVATOR_RAIL)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isValuableLoot(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.isEnchanted() || stack.has(DataComponents.CUSTOM_NAME) || stack.has(DataComponents.LORE)) return true;

        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        return path.startsWith("raw_") || path.startsWith("diamond_") || path.startsWith("netherite_")
            || path.startsWith("music_disc_") || path.startsWith("smithing_template_")
            || path.endsWith("_horse_armor") || path.endsWith("_potion") || path.endsWith("_ore")
            || Set.of(
                "diamond", "emerald", "iron_ingot", "gold_ingot", "copper_ingot", "iron_nugget", "gold_nugget",
                "lapis_lazuli", "redstone", "coal", "charcoal", "quartz", "amethyst_shard", "ancient_debris",
                "netherite_scrap", "netherite_ingot", "enchanted_book", "golden_apple", "apple", "bread",
                "name_tag", "saddle", "lead", "disc_fragment_5", "echo_shard", "heart_of_the_sea",
                "nautilus_shell", "trident", "bow", "crossbow", "rail", "powered_rail", "detector_rail",
                "activator_rail", "torch", "string", "gunpowder", "bone", "arrow", "spectral_arrow",
                "experience_bottle", "ominous_bottle", "golden_carrot", "iron_pickaxe", "golden_pickaxe",
                "diamond_pickaxe", "beetroot_seeds", "pumpkin_seeds", "melon_seeds", "glow_berries",
                "compass", "clock", "map", "iron_horse_armor", "golden_horse_armor", "diamond_horse_armor"
            ).contains(path);
    }

    private static boolean hasRoomFor(Minecraft minecraft, ItemStack wanted) {
        for (ItemStack stack : minecraft.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty() || (ItemStack.isSameItemSameComponents(stack, wanted)
                && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    private static void finish(Minecraft minecraft, String finalStatus) {
        if (minecraft != null && minecraft.player != null && minecraft.player.containerMenu instanceof ChestMenu) {
            minecraft.player.closeContainer();
        }
        resetActiveState();
        status = finalStatus;
    }

    private static void resetActiveState() {
        running = false;
        state = LootState.IDLE;
        target = null;
        waitTicks = 0;
        chestSlotCount = 0;
        menuSlot = 0;
        transferSlot = -1;
        transferCount = 0;
    }

    private static void updateWorldKey(Minecraft minecraft) {
        String server = minecraft.getCurrentServer() == null ? "singleplayer" : minecraft.getCurrentServer().ip;
        String world = minecraft.getSingleplayerServer() == null
            ? server
            : minecraft.getSingleplayerServer().getWorldData().getLevelName();
        String current = world + "|" + minecraft.level.dimension();
        if (!current.equals(worldKey)) {
            worldKey = current;
            VISITED_CONTAINERS.clear();
        }
    }

    private static void markVisited(ChestTarget chest) {
        String key = chest.minecart() == null ? blockKey(chest.position()) : minecartKey(chest.minecart());
        VISITED_CONTAINERS.add(key);
        if (VISITED_CONTAINERS.size() > MAX_VISITED_CONTAINERS) {
            VISITED_CONTAINERS.remove(VISITED_CONTAINERS.iterator().next());
        }
        if (chest.minecart() == null) {
            VISITED_CONTAINERS.add(blockKey(chest.position().east()));
            VISITED_CONTAINERS.add(blockKey(chest.position().west()));
            VISITED_CONTAINERS.add(blockKey(chest.position().north()));
            VISITED_CONTAINERS.add(blockKey(chest.position().south()));
        }
    }

    private static String minecartKey(MinecartChest minecart) {
        return "minecart:" + minecart.getUUID();
    }

    private static String blockKey(BlockPos position) {
        return "block:" + position.getX() + ":" + position.getY() + ":" + position.getZ();
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private record ChestTarget(BlockPos position, BlockInteractionGuard.TargetHit hit, MinecartChest minecart) {
    }
}
