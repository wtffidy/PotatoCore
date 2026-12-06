package com.tato.potatocraft.fabric.mixin.client;

import com.tato.potatocraft.fabric.client.ui.ZoomController;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void potatocraft$applyZoom(float partialTicks, CallbackInfoReturnable<Float> callback) {
        float multiplier = ZoomController.getMultiplier();
        if (multiplier < 0.999f) {
            callback.setReturnValue(Math.max(5.0f, callback.getReturnValue() * multiplier));
        }
    }
}
