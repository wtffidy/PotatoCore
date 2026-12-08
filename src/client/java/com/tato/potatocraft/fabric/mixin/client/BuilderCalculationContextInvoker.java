package com.tato.potatocraft.fabric.mixin.client;

import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "baritone.process.BuilderProcess$BuilderCalculationContext", remap = false)
public interface BuilderCalculationContextInvoker {
    @Invoker(value = "getSchematic", remap = false)
    BlockState potatoCraft$getSchematic(int x, int y, int z, BlockState current);
}
