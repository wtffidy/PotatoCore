package com.tato.potatocraft.fabric.client.integration.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.Identifier;

/** Exposes JEI's recipe catalogue to PotatoCraft without making JEI a required dependency. */
@JeiPlugin
public final class PotatoCraftJeiPlugin implements IModPlugin {
    private static volatile IJeiRuntime runtime;
    private static volatile String runtimeStatus = "JEI plugin entrypoint has not received a runtime callback.";


    @Override
    public Identifier getPluginUid() {
        return Identifier.fromNamespaceAndPath("potatocraft", "jei_plugin");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
        runtimeStatus = jeiRuntime == null ? "JEI supplied an empty runtime." : "JEI runtime ready.";
    }

    @Override
    public void onRuntimeRefreshed() {
        runtimeStatus = runtime == null ? runtimeStatus : "JEI runtime ready; recipe data refreshed.";
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
        runtimeStatus = "JEI runtime is unavailable. JEI may be stopping or the player is disconnected.";
    }

    public static IJeiRuntime getRuntime() {
        return runtime;
    }

    public static String getRuntimeStatus() {
        return runtime == null ? runtimeStatus : "JEI runtime ready.";
    }
}
