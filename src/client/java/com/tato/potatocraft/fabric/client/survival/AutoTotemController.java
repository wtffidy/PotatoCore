package com.tato.potatocraft.fabric.client.survival;

import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.inventory.InventoryMenuSlotMapper;

import com.tato.potatocraft.fabric.client.inventory.PlayerIdentitySnapshot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Equips a Totem of Undying during dangerous health or combat states and restores the prior offhand item afterward. */
public final class AutoTotemController {
    private static final float LOW_HEALTH_RATIO = 0.55F;
    private static final float THREAT_HEALTH_RATIO = 0.75F;
    private static final float RESTORE_HEALTH_RATIO = 0.90F;
    private static final int SAFE_RESTORE_TICKS = 80;
    private static final int OFFHAND_SWAP_BUTTON = 40;

    private static PlayerIdentitySnapshot owner;
    private static int displacedSlot = -1;
    private static ItemStack displacedOffhand = ItemStack.EMPTY;
    private static int safeTicks;
    private static String status = "Auto Totem idle";

    private AutoTotemController() {
    }

    /** Maintains an emergency totem in the offhand while health or nearby threats justify it. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            reset();
            return;
        }

        LocalPlayer player = minecraft.player;
        if (owner != null && !owner.matches(player)) {
            boolean slotUnchanged = displacedSlot >= 0
                && displacedSlot < player.getInventory().getContainerSize()
                && matchesSnapshot(player.getInventory().getItem(displacedSlot), displacedOffhand);
            boolean offhandRecoverable = player.getOffhandItem().isEmpty()
                || player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);

            if (slotUnchanged && offhandRecoverable) {
                owner = PlayerIdentitySnapshot.capture(player);
                safeTicks = SAFE_RESTORE_TICKS;
                status = "Recovered totem restoration state after respawn";
            } else {
                clearTracking();
            }
        }

        if (!ClientConfig.autoTotemEnabled) {
            safeTicks = SAFE_RESTORE_TICKS;
            restoreDisplacedOffhand(minecraft, player);
            return;
        }

        if (!player.isAlive() || player.isSpectator() || player.isPassenger()
            || minecraft.gameMode == null || minecraft.gui.screen() != null
            || !(player.containerMenu instanceof InventoryMenu)) {
            return;
        }

        float health = player.getHealth() + player.getAbsorptionAmount();
        float maximumHealth = Math.max(1.0F, player.getMaxHealth());
        boolean critical = SurvivalController.isCriticalHealthMode()
            || health <= maximumHealth * LOW_HEALTH_RATIO;
        boolean threatened = ThreatHandlingController.hasImmediateThreat()
            || ThreatHandlingController.isRetreating();
        if (ThreatHandlingController.isShieldBlockingAgainstCreeper()) {
            safeTicks = 0;
            status = "Creeper shield active; emergency totem remains safely stored";
            return;
        }
        if (ThreatHandlingController.isShieldProtectingAgainstRangedThreat()) {
            safeTicks = 0;
            status = "Ranged-threat shield active; emergency totem remains safely stored";
            return;
        }
        boolean shouldEquip = critical || (threatened && health <= maximumHealth * THREAT_HEALTH_RATIO);

        if (shouldEquip) {
            if (!player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && findTotemSlot(player) >= 0) {
                if (SurvivalController.isAutoEatingActive()) {
                    SurvivalController.stopAutoEatingForSafety(minecraft);
                }
                if (BaritoneFeatureController.isAutoEatingActive()) {
                    BaritoneFeatureController.stopAutoEating(minecraft);
                }
            }
            safeTicks = 0;
            equipTotem(minecraft, player);
            return;
        }

        if (health >= maximumHealth * RESTORE_HEALTH_RATIO && !threatened) {
            safeTicks++;
            if (safeTicks >= SAFE_RESTORE_TICKS) {
                restoreDisplacedOffhand(minecraft, player);
            }
        } else {
            safeTicks = 0;
        }
    }

    /** Returns whether PotatoCraft currently has a totem equipped in the offhand. */
    public static boolean isTotemEquipped() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
    }

    /** Returns the latest automatic totem status for the survival settings tab. */
    public static String getStatus() {
        return status;
    }

    /** Restores a displaced offhand item when possible and clears transient state on world changes. */
    public static void reset() {
        // Keep the displaced-offhand snapshot while disconnected so the next player object
        // can safely rebind it after respawn instead of losing the restoration information.
        if (Minecraft.getInstance().player == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player != null && owner != null && owner.matches(player)) {
            safeTicks = SAFE_RESTORE_TICKS;
            restoreDisplacedOffhand(minecraft, player);
        }
        clearTracking();
        status = "Auto Totem idle";
    }

    private static void equipTotem(Minecraft minecraft, LocalPlayer player) {
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            status = "Totem ready in offhand";
            return;
        }

        int totemSlot = findTotemSlot(player);
        if (totemSlot < 0) {
            status = "Danger detected, but no spare Totem of Undying is available";
            return;
        }

        if (displacedSlot < 0) {
            ThreatHandlingController.prepareForTotemSwap(minecraft, player);
            displacedSlot = totemSlot;
            displacedOffhand = player.getInventory().getItem(40).copy();
            owner = PlayerIdentitySnapshot.capture(player);
        }

        int totemMenuSlot = InventoryMenuSlotMapper.toMenuSlotId(totemSlot);
        if (totemMenuSlot < 0) {
            status = "Could not map the Totem inventory slot";
            clearTracking();
            return;
        }

        minecraft.gameMode.handleContainerInput(
            player.inventoryMenu.containerId,
            totemMenuSlot,
            OFFHAND_SWAP_BUTTON,
            ContainerInput.SWAP,
            player
        );

        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            status = "Emergency totem equipped";
        } else {
            status = "Could not equip the emergency totem";
            if (displacedSlot == totemSlot) clearTracking();
        }
    }

    private static int findTotemSlot(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            if (player.getInventory().getItem(slot).is(Items.TOTEM_OF_UNDYING)) {
                return slot;
            }
        }
        return -1;
    }

    private static void restoreDisplacedOffhand(Minecraft minecraft, LocalPlayer player) {
        if (owner == null || !owner.matches(player) || displacedSlot < 0) {
            return;
        }

        if (minecraft.gameMode == null || minecraft.gui.screen() != null || player.isUsingItem()
            || !(player.containerMenu instanceof InventoryMenu)
            || ThreatHandlingController.isShieldTemporarilyEquipped()) {
            status = "Totem equipped; waiting to restore the previous offhand item";
            return;
        }

        ItemStack currentOffhand = player.getOffhandItem();
        if (!currentOffhand.isEmpty() && !currentOffhand.is(Items.TOTEM_OF_UNDYING)) {
            status = "Offhand changed manually; leaving the current item untouched";
            clearTracking();
            return;
        }

        ItemStack current = player.getInventory().getItem(displacedSlot);
        if (matchesSnapshot(current, displacedOffhand)) {
            int displacedMenuSlot = InventoryMenuSlotMapper.toMenuSlotId(displacedSlot);
            if (displacedMenuSlot >= 0) {
                minecraft.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId,
                    displacedMenuSlot,
                    OFFHAND_SWAP_BUTTON,
                    ContainerInput.SWAP,
                    player
                );
                status = "Restored previous offhand item";
            } else {
                status = "Could not map the previous offhand inventory slot; leaving it untouched";
            }
        } else {
            status = "Totem safety ended; inventory slot changed, so it was left untouched";
        }

        clearTracking();
    }

    private static boolean matchesSnapshot(ItemStack current, ItemStack snapshot) {
        if (current.isEmpty() || snapshot.isEmpty()) {
            return current.isEmpty() && snapshot.isEmpty();
        }

        return ItemStack.isSameItemSameComponents(current, snapshot)
            && current.getCount() == snapshot.getCount();
    }

    private static void clearTracking() {
        owner = null;
        displacedSlot = -1;
        displacedOffhand = ItemStack.EMPTY;
        safeTicks = 0;
    }
}
