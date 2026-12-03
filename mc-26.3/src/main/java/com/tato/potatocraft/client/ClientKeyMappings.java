package com.tato.potatocraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;

public final class ClientKeyMappings {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("potatocraft", "general")
    );

    public static final KeyMapping TOGGLE_LEFT_CLICK = new KeyMapping(
        "key.potatocraft.toggle_left_click", InputConstants.Type.KEYBOARD, InputConstants.KEY_F6, CATEGORY
    );
    public static final KeyMapping TOGGLE_RIGHT_CLICK = new KeyMapping(
        "key.potatocraft.toggle_right_click", InputConstants.Type.KEYBOARD, InputConstants.KEY_F7, CATEGORY
    );
    public static final KeyMapping TOGGLE_MACRO = new KeyMapping(
        "key.potatocraft.toggle_macro", InputConstants.Type.KEYBOARD, InputConstants.KEY_F8, CATEGORY
    );
    public static final KeyMapping EMERGENCY_STOP = new KeyMapping(
        "key.potatocraft.emergency_stop", InputConstants.Type.KEYBOARD, InputConstants.KEY_PAUSE, CATEGORY
    );
    public static final KeyMapping TOGGLE_SPRINT = new KeyMapping(
        "key.potatocraft.toggle_sprint", InputConstants.Type.KEYBOARD, InputConstants.KEY_V, CATEGORY
    );
    public static final KeyMapping TOGGLE_SNEAK = new KeyMapping(
        "key.potatocraft.toggle_sneak", InputConstants.Type.KEYBOARD, InputConstants.KEY_B, CATEGORY
    );
    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
        "key.potatocraft.toggle_hud", InputConstants.Type.KEYBOARD, InputConstants.KEY_HOME, CATEGORY
    );
    public static final KeyMapping COPY_COORDINATES = new KeyMapping(
        "key.potatocraft.copy_coordinates", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, CATEGORY
    );
    public static final KeyMapping HOLD_TO_ZOOM = new KeyMapping(
        "key.potatocraft.hold_to_zoom", InputConstants.Type.KEYBOARD, InputConstants.KEY_C, CATEGORY
    );

    private ClientKeyMappings() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_LEFT_CLICK);
        event.register(TOGGLE_RIGHT_CLICK);
        event.register(TOGGLE_MACRO);
        event.register(EMERGENCY_STOP);
        event.register(TOGGLE_SPRINT);
        event.register(TOGGLE_SNEAK);
        event.register(TOGGLE_HUD);
        event.register(COPY_COORDINATES);
        event.register(HOLD_TO_ZOOM);
    }
}
