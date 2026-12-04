package com.tato.potatocraft.fabric.client;

import baritone.api.IBaritone;
import com.tato.potatocraft.fabric.mixin.client.BaritoneMiningProgress;

/** Reads optional MineProcess telemetry without requiring the optional mixin to be present. */
public final class BaritoneMiningTelemetry {
    private BaritoneMiningTelemetry() {
    }

    /** Returns the live mined-block count, or -1 when the optional Baritone mixin is unavailable. */
    public static int getCurrentMinedBlocks(IBaritone baritone) {
        if (baritone == null || !(baritone.getMineProcess() instanceof BaritoneMiningProgress progress)) {
            return -1;
        }

        return progress.potatoCraft$getCurrentMinedBlocks();
    }

    /** Returns the previous MineProcess completion count, or -1 when telemetry is unavailable. */
    public static int getLastCompletedMinedBlocks(IBaritone baritone) {
        if (baritone == null || !(baritone.getMineProcess() instanceof BaritoneMiningProgress progress)) {
            return -1;
        }

        return progress.potatoCraft$getLastCompletedMinedBlocks();
    }
}
