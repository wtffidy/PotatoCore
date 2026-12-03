package com.tato.potatocraft.fabric;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.ClientKeyMappings;
import com.tato.potatocraft.fabric.client.ClientRuntime;
import com.tato.potatocraft.fabric.client.StatusHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

public final class PotatoCraftFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        ClientKeyMappings.register();

        ClientTickEvents.END_CLIENT_TICK.register(ClientRuntime::onClientTick);
        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("potatocraft", "status_hud"),
            StatusHud::extract
        );
    }
}
