package com.tato.potatocraft.fabric.client;

import net.minecraft.network.chat.Component;
import java.util.Locale;

/** Recognizes server-side claim denial messages without depending on a specific protection plugin. */
public final class ClaimProtectionTracker {
    private static long denialCount;
    private static String lastMessage = "";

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
        }
    }

    /** Returns the number of claim denial messages received during this client session. */
    public static long getDenialCount() {
        return denialCount;
    }

    /** Returns the most recently recognized claim denial message. */
    public static String getLastMessage() {
        return lastMessage;
    }
}
