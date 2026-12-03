package com.tato.potatocraft.fabric.mixin.client;

import baritone.api.process.PathingCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "baritone.process.MineProcess", remap = false)
public interface MineProcessInvoker {
    @Invoker(value = "updateGoal", remap = false)
    PathingCommand potatoCraft$invokeUpdateGoal();
}
