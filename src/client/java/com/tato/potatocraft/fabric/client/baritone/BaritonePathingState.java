package com.tato.potatocraft.fabric.client.baritone;

import baritone.api.IBaritone;

/** Shared check for an active or currently calculating Baritone path. */
public final class BaritonePathingState {
    private BaritonePathingState() {
    }

    public static boolean isPathActive(IBaritone baritone) {
        return baritone != null
            && (baritone.getPathingBehavior().hasPath()
                || baritone.getPathingBehavior().getInProgress().isPresent());
    }
}
