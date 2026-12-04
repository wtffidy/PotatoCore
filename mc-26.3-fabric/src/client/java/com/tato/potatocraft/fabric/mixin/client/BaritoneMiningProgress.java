package com.tato.potatocraft.fabric.mixin.client;

/** Optional telemetry exposed by PotatoCraft's MineProcess mixin. */
public interface BaritoneMiningProgress {
    int potatoCraft$getCurrentMinedBlocks();

    int potatoCraft$getLastCompletedMinedBlocks();
}
