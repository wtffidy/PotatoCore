package com.tato.potatocraft.fabric.mixin.client;

import com.tato.potatocraft.fabric.client.gui.PotatoCraftSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(OptionsScreen.class)
public abstract class OptionsScreenMixin extends Screen {
    protected OptionsScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void potatocraft$addSettingsButton(CallbackInfo callback) {
        Screen parent = (Screen)(Object)this;
        this.addRenderableWidget(
            Button.builder(Component.literal("PotatoCraft"), button ->
                Minecraft.getInstance().gui.setScreen(new PotatoCraftSettingsScreen(parent))
            ).bounds(this.width / 2 - 75, this.height - 58, 150, 20).build()
        );
    }
}
