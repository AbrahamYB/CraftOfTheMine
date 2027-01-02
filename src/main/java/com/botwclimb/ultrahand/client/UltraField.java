package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * The bright lines that wander over what can be moved, like the lines of a map.
 * <p>
 * They are a picture of 16 pixels to the block that repeats every 16 blocks. It never changes but for its colours: each pixel has a height, and the
 * heights that are lit move on.
 */
final class UltraField {
    private UltraField() {}

    private static final int SIZE = 256;

    /** A picture of heights, and how bright its lines are in each place. */
    private static byte[] height, bright;
    private static DynamicTexture thing;
    private static ResourceLocation thingAt;
    private static int painted = -100;

    private static float cell(int x, int y, int cells, int salt) {
        int h = Math.floorMod(x, cells) * 374761393 + Math.floorMod(y, cells) * 668265263 + salt * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535f;
    }

    /** Smooth noise that repeats after {@code cells}. */
    private static float noise(float x, float y, int cells, int salt) {
        x = x * cells / SIZE;
        y = y * cells / SIZE;
        int i = Mth.floor(x), j = Mth.floor(y);
        float u = x - i, v = y - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        return Mth.lerp(v, Mth.lerp(u, cell(i, j, cells, salt), cell(i + 1, j, cells, salt)), Mth.lerp(u, cell(i, j + 1, cells, salt), cell(i + 1, j + 1, cells, salt)));
    }

    private static void make() {
        height = new byte[SIZE * SIZE];
        bright = new byte[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
            float wx = x + 14f * (noise(x, y, 16, 5) - 0.5f), wy = y + 14f * (noise(x, y, 16, 6) - 0.5f);
            height[y * SIZE + x] = (byte) (int) (256 * (4.3f * noise(wx, wy, 5, 1) + 1.0f * noise(wx, wy, 11, 2) + 0.16f * noise(x, y, 40, 3) + 0.05f * noise(x, y, 128, 4)));
            bright[y * SIZE + x] = (byte) (int) (255 * Mth.clamp(noise(x, y, 9, 7) * 1.7f - 0.35f, 0f, 1f));
        }
        thing = new DynamicTexture(new NativeImage(SIZE, SIZE, false));
        thingAt = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_thing");
        Minecraft.getInstance().getTextureManager().register(thingAt, thing);
    }

    private static int abgr(int rgb, float a) {
        return (int) (255 * Mth.clamp(a, 0f, 1f)) << 24 | (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
    }

    /** Colours the picture for this moment. */
    static void paint(float now) {
        if (height == null) make();
        int step = (int) (now / 2f);
        if (step == painted) return;
        painted = step;
        int[][] o = new int[256][8];
        for (int i = 0; i < 256; i++) for (int b = 0; b < 8; b++) {
            float d = i / 256f, near = Math.min(d, 1f - d), k = b / 7f; // a sharp line, and a glow that trails off to one side of it
            float line = (float) Math.exp(-near * near / 0.0011f) * k, glow = (float) Math.exp(-d / 0.26f) * (0.3f + 0.7f * k);
            o[i][b] = abgr(UltraWorld.mix(0xE88A10, 0xFFB428, line), 0.9f * Math.max(line, glow * 0.75f) * (0.3f + 0.7f * k));
        }
        NativeImage oi = thing.getPixels();
        int t = (int) (now * 2.6f);
        for (int y = 0, i = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++, i++) {
            int b = (bright[i] & 255) >> 5;
            oi.setPixelRGBA(x, y, o[height[i] - t & 255][b]);
        }
        thing.upload();
    }

    /** The picture for what can be moved. */
    static ResourceLocation thing() {
        return thingAt;
    }
}
