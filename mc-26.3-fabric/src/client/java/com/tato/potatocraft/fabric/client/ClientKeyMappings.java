package com.tato.potatocraft.fabric.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class ClientKeyMappings {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("potatocraft", "general")
    );

    public static final KeyMapping TOGGLE_LEFT_CLICK = register("toggle_left_click", InputConstants.KEY_F6);
    public static final KeyMapping TOGGLE_RIGHT_CLICK = register("toggle_right_click", InputConstants.KEY_F7);
    public static final KeyMapping TOGGLE_MACRO = register("toggle_macro", InputConstants.KEY_F8);
    public static final KeyMapping EMERGENCY_STOP = register("emergency_stop", InputConstants.KEY_PAUSE);
    public static final KeyMapping TOGGLE_SPRINT = register("toggle_sprint", InputConstants.KEY_V);
    public static final KeyMapping TOGGLE_SNEAK = register("toggle_sneak", InputConstants.KEY_B);
    public static final KeyMapping TOGGLE_HUD = register("toggle_hud", InputConstants.KEY_HOME);
    public static final KeyMapping COPY_COORDINATES = register("copy_coordinates", InputConstants.KEY_K);
    public static final KeyMapping TOGGLE_AUTO_TOOL = register("toggle_auto_tool", InputConstants.KEY_R);
    public static final KeyMapping ZOOM = register("zoom", InputConstants.KEY_C);
    public static final KeyMapping OPEN_SETTINGS = register("open_settings", InputConstants.KEY_O);
    public static final KeyMapping START_MINING = register("start_mining", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping START_FORESTRY = register("start_forestry", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping START_CROP_FARMING = register("start_crop_farming", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping START_ITEM_PICKUP = register("start_item_pickup", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping STOP_GATHERING = register("stop_gathering", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping ADD_DUMP_POINT = register("add_dump_point", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping CYCLE_DUMP_CHEST_ROLE = register("cycle_dump_chest_role", InputConstants.UNKNOWN.getValue());

    private ClientKeyMappings() {
    }

    public static void register() {
        // Static field initialization registers all mappings through the Fabric API helper.
    }

    public static boolean isBound(KeyMapping mapping) {
        return !mapping.isUnbound();
    }

    private static KeyMapping register(String name, int keyCode) {
        KeyMapping mapping = new KeyMapping(
            "key.potatocraft." + name,
            InputConstants.Type.KEYBOARD,
            keyCode,
            CATEGORY
        );
        return KeyMappingHelper.registerKeyMapping(mapping);
    }
}
