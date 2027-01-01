package com.botwclimb.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The mod's settings for this player (client side, saved in config/botwclimb-client.toml). Everything is read through the
 * static getters, which fall back to the default while the file is not loaded yet, and written through {@link #set}, which saves.
 * The settings screen (BotwConfigScreen) is the way to change them.
 */
public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue GLIDER_CAMERA, ASCEND_CAMERA, ULTRAHAND_CAMERA;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("glider");
        GLIDER_CAMERA = b.comment("Switch to third person by itself while gliding (off: the view you picked, with F5 or first person, is left alone)").define("autoThirdPerson", true);
        b.pop();
        b.push("ascend");
        ASCEND_CAMERA = b.comment("Switch to third person by itself during an Ascend or Descend (off: the view you picked is left alone)").define("autoThirdPerson", true);
        b.pop();
        b.push("ultrahand");
        ULTRAHAND_CAMERA = b.comment("Switch to third person by itself while Ultrahand is out (off: the view you picked is left alone)").define("autoThirdPerson", true);
        b.pop();
        SPEC = b.build();
    }

    private ClientConfig() {}

    public static boolean gliderCamera() {
        return get(GLIDER_CAMERA, true);
    }

    public static ModConfigSpec.BooleanValue gliderCameraValue() {
        return GLIDER_CAMERA;
    }

    public static boolean ascendCamera() {
        return get(ASCEND_CAMERA, true);
    }

    public static ModConfigSpec.BooleanValue ascendCameraValue() {
        return ASCEND_CAMERA;
    }

    public static boolean ultrahandCamera() {
        return get(ULTRAHAND_CAMERA, true);
    }

    public static ModConfigSpec.BooleanValue ultrahandCameraValue() {
        return ULTRAHAND_CAMERA;
    }

    private static <T> T get(ModConfigSpec.ConfigValue<T> value, T fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) { // the file is not loaded yet
            return fallback;
        }
    }

    // ---- the settings screen's handles on the values: read, write (and save) and reset

    public static <T> void set(ModConfigSpec.ConfigValue<T> value, T v) {
        value.set(v);
        SPEC.save();
    }

    public static void resetAll() {
        reset(GLIDER_CAMERA);
        reset(ASCEND_CAMERA);
        reset(ULTRAHAND_CAMERA);
        SPEC.save();
    }

    private static <T> void reset(ModConfigSpec.ConfigValue<T> v) {
        v.set(v.getDefault());
    }
}
