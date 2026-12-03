package com.tato.potatocraft;

import com.tato.potatocraft.client.PotatoCraftClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(PotatoCraft.MOD_ID)
public final class PotatoCraft {
    public static final String MOD_ID = "potatocraft";

    public PotatoCraft(FMLJavaModLoadingContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            PotatoCraftClient.initialize();
        }
    }
}
