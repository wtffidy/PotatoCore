package com.tato.potatocraft.fabric.client;

import baritone.Baritone;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/** Gracefully stops Baritone's non-daemon path calculation workers when Minecraft exits. */
public final class BaritoneShutdownController {
    private BaritoneShutdownController() {
    }

    /** Stops accepting work and lets any active cache/path tasks finish during client shutdown. */
    public static void shutdown() {
        try {
            Executor executor = Baritone.getExecutor();
            if (executor instanceof ExecutorService service && !service.isShutdown()) {
                service.shutdown();
            }
        } catch (RuntimeException exception) {
            System.err.println("[PotatoCraft] Could not shut down Baritone workers cleanly: " + exception.getMessage());
        }
    }
}
