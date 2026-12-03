package com.tato.potatocraft.client;

import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;

public final class PotatoCraftClient {
    private static boolean initialized;

    private PotatoCraftClient() {
    }

    public static void initialize() {
        if (initialized) {
            return;
        }

        initialized = true;
        ClientConfig.load();

        RegisterKeyMappingsEvent.BUS.addListener(ClientKeyMappings::register);
        TickEvent.ClientTickEvent.Post.BUS.addListener(ClientRuntime::onClientTick);
        AddGuiOverlayLayersEvent.BUS.addListener(StatusHud::register);
        ViewportEvent.ComputeFov.BUS.addListener(ZoomController::onComputeFov);
    }
}
