package com.tato.potatocraft.fabric;

import com.tato.potatocraft.fabric.client.gathering.AutoToolSwitcher;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.ClientKeyMappings;
import com.tato.potatocraft.fabric.client.ClientRuntime;
import com.tato.potatocraft.fabric.client.ClaimProtectionTracker;
import com.tato.potatocraft.fabric.client.ui.StatusHud;
import com.tato.potatocraft.fabric.client.gui.PotatoCraftSettingsScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.tato.potatocraft.fabric.client.BaritoneShutdownController;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

public final class PotatoCraftFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        ClientKeyMappings.register();

        ClientTickEvents.END_CLIENT_TICK.register(ClientRuntime::onClientTick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> BaritoneShutdownController.shutdown());
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> ClaimProtectionTracker.record(message));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClaimProtectionTracker.resetSession());
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof OptionsScreen) {
                Button settingsButton = Button.builder(
                    Component.translatable("menu.potatocraft.settings"),
                    button -> client.gui.setScreen(new PotatoCraftSettingsScreen(screen))
                ).bounds(scaledWidth / 2 - 75, scaledHeight - 54, 150, 20).build();

                Screens.getWidgets(screen).add(settingsButton);
            }
        });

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
