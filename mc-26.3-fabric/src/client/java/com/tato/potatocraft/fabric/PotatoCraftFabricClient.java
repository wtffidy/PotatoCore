package com.tato.potatocraft.fabric;

import com.tato.potatocraft.fabric.client.AutoToolSwitcher;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.ClientKeyMappings;
import com.tato.potatocraft.fabric.client.ClientRuntime;
import com.tato.potatocraft.fabric.client.StatusHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

public final class PotatoCraftFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        ClientKeyMappings.register();

        ClientTickEvents.END_CLIENT_TICK.register(ClientRuntime::onClientTick);
        AttackBlockCallback.EVENT.register((player, level, hand, position, direction) -> {
            if (hand == InteractionHand.MAIN_HAND
                && level.isClientSide()
                && player instanceof LocalPlayer localPlayer) {
                AutoToolSwitcher.switchForBlock(localPlayer, level, position);
            }

            return InteractionResult.PASS;
        });

        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("potatocraft", "status_hud"),
            StatusHud::extract
        );
    }
}
