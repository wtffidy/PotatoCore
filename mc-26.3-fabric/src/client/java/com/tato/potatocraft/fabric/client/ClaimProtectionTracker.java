package com.tato.potatocraft.fabric.client;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Recognizes server-side claim denial messages without depending on a specific protection plugin. */
public final class ClaimProtectionTracker {
    private static final int MAX_DENIED_TARGETS = 4096;
    private static volatile long denialCount;
    private static volatile String lastMessage = "";
    private static volatile BlockPos lastDeniedTarget;
    private static final Set<BlockPos> DENIED_TARGETS = ConcurrentHashMap.newKeySet();

    private ClaimProtectionTracker() {
    }

    /** Records a likely claim denial received from the server. */
    public static void record(Component message) {
        if (message == null) {
            return;
        }
        String value = message.getString();
        String normalized = value.toLowerCase(Locale.ROOT);
        boolean permissionDenied = normalized.contains("permission to do that")
            && (normalized.contains("don't have") || normalized.contains("do not have"));
        boolean claimDenied = normalized.contains("you don't have permission")
            || normalized.contains("you do not have permission")
            || normalized.contains("not permitted to")
            || normalized.contains("cannot build here")
            || normalized.contains("can't build here")
            || normalized.contains("you are not allowed to");
        if (permissionDenied || claimDenied) {
            denialCount++;
            lastMessage = value;
            lastDeniedTarget = null;
            try {
                IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
                if (baritone != null && baritone.getMineProcess().isActive()) {
                    lastDeniedTarget = baritone.getPlayerContext().getSelectedBlock().orElse(null);
                    if (lastDeniedTarget != null) {
                        lastDeniedTarget = lastDeniedTarget.immutable();
                        if (DENIED_TARGETS.size() >= MAX_DENIED_TARGETS) {
                            DENIED_TARGETS.clear();
                        }
                        DENIED_TARGETS.add(lastDeniedTarget);
                    }
                }
            } catch (RuntimeException ignored) {
                // A claim message can arrive while Baritone is shutting down or changing worlds.
            }
        }
    }

    /** Returns the number of claim denial messages received during this client session. */
    public static long getDenialCount() {
        return denialCount;
    }

    /** Returns the block position associated with the most recent denial, when Baritone was targeting one. */
    public static BlockPos getLastDeniedTarget() {
        return lastDeniedTarget;
    }

    /** Returns whether Baritone should ignore a previously denied block position. */
    public static boolean isDeniedTarget(BlockPos position) {
        return position != null && DENIED_TARGETS.contains(position);
    }

    /** Returns the number of unique protected block positions skipped this session. */
    public static int getDeniedTargetCount() {
        return DENIED_TARGETS.size();
    }

    /** Clears server-specific claim positions after disconnecting. */
    public static void resetSession() {
        denialCount = 0;
        lastMessage = "";
        lastDeniedTarget = null;
        DENIED_TARGETS.clear();
    }

    /** Returns the most recently recognized claim denial message. */
    public static String getLastMessage() {
        return lastMessage;
    }
}
