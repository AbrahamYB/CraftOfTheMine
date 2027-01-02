package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What the ground does while the hand is out: it turns red round the player, and bright lines wander over it like the lines of a map. The same lines, in
 * orange, run over what can be moved.
 * <p>
 * The lines are a picture of 16 pixels to the block that repeats every 16 blocks. It never changes but for its colours: each pixel has a height, and the
 * heights that are lit move on. The faces it lies on are looked up a few times a second and kept.
 */
final class UltraField {
    private UltraField() {}

    private static final int SIZE = 256, FAR = 11;

    /** A picture of heights, and how bright its lines are in each place. */
    private static byte[] height, bright;
    private static DynamicTexture ground, thing;
    private static ResourceLocation groundAt, thingAt;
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
        ground = new DynamicTexture(new NativeImage(SIZE, SIZE, false));
        thing = new DynamicTexture(new NativeImage(SIZE, SIZE, false));
        groundAt = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_ground");
        thingAt = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_thing");
        Minecraft.getInstance().getTextureManager().register(groundAt, ground);
        Minecraft.getInstance().getTextureManager().register(thingAt, thing);
    }

    private static int abgr(int rgb, float a) {
        return (int) (255 * Mth.clamp(a, 0f, 1f)) << 24 | (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
    }

    /** Colours the pictures for this moment. */
    static void paint(float now) {
        if (height == null) make();
        int step = (int) (now / 2f);
        if (step == painted) return;
        painted = step;
        int[][] g = new int[256][8], o = new int[256][8];
        for (int i = 0; i < 256; i++) for (int b = 0; b < 8; b++) {
            float d = i / 256f, near = Math.min(d, 1f - d), k = b / 7f; // a sharp line, and a glow that trails off to one side of it
            float line = (float) Math.exp(-near * near / 0.0011f) * k, glow = (float) Math.exp(-d / 0.26f) * (0.3f + 0.7f * k);
            float lit = Math.max(line, glow * 0.72f);
            g[i][b] = abgr(UltraWorld.mix(UltraWorld.mix(0xB83A06, 0xF25A18, glow), 0xFF8A26, line), 0.33f + 0.50f * lit);
            o[i][b] = abgr(UltraWorld.mix(0xE88A10, 0xFFB428, line), 0.9f * Math.max(line, glow * 0.75f) * (0.3f + 0.7f * k));
        }
        NativeImage gi = ground.getPixels(), oi = thing.getPixels();
        int t = (int) (now * 1.9f), t2 = (int) (now * 2.6f);
        for (int y = 0, i = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++, i++) {
            int b = (bright[i] & 255) >> 5;
            gi.setPixelRGBA(x, y, g[height[i] - t & 255][b]);
            oi.setPixelRGBA(x, y, o[height[i] - t2 & 255][b]);
        }
        ground.upload();
        thing.upload();
    }

    // ------------------------------------------------------------------------------------------------ the ground it lies on

    /** The sides of blocks near the player that the colour lies on: four corners each, with the place in the picture. */
    private static float[] faces = new float[20 * 1024], plants = new float[20 * 512];
    private static int count, leaves;
    private static BlockPos from = BlockPos.ZERO;
    private static int looked = -100;

    private static float[] room(float[] a, int n) {
        return n * 20 + 20 > a.length ? java.util.Arrays.copyOf(a, a.length * 2) : a;
    }

    /** Looks up the ground round the player again, when they have moved on or a while has passed. */
    static void look(Minecraft mc, int clock) {
        BlockPos me = mc.player.blockPosition();
        if (clock >= looked && clock - looked < (me.distManhattan(from) > 1 ? 3 : 12)) return;
        looked = clock;
        from = me;
        count = leaves = 0;
        var at = new BlockPos.MutableBlockPos();
        var next = new BlockPos.MutableBlockPos();
        var random = RandomSource.create();
        for (int x = -FAR; x <= FAR; x++) for (int z = -FAR; z <= FAR; z++) {
            if (x * x + z * z > FAR * FAR) continue;
            for (int y = -5; y <= 3; y++) {
                at.set(me.getX() + x, me.getY() + y, me.getZ() + z);
                BlockState s = mc.level.getBlockState(at);
                if (s.isAir()) continue;
                if (s.getBlock() instanceof BushBlock) {
                    if (leaves < 700) plant(mc, s, at, x, y, z, random);
                    continue;
                }
                if (s.is(com.botwclimb.ultrahand.Ultrahand.GLOWS)) continue; // it has its own colour
                var shape = s.getCollisionShape(mc.level, at);
                if (shape.isEmpty()) continue;
                boolean full = net.minecraft.world.level.block.Block.isShapeFullBlock(shape);
                for (Direction d : Direction.values()) {
                    if (d == Direction.DOWN || !full && d != Direction.UP) continue;
                    next.setWithOffset(at, d);
                    if (mc.level.getBlockState(next).isSolidRender(mc.level, next)) continue;
                    faces = room(faces, count);
                    var b = shape.bounds();
                    side(faces, count++, d, x + b.minX, y + b.minY, z + b.minZ, x + b.maxX, y + b.maxY, z + b.maxZ, me);
                }
            }
        }
    }

    private static void side(float[] to, int n, Direction d, double x0, double y0, double z0, double x1, double y1, double z1, BlockPos me) {
        for (int k = 0; k < 4; k++) {
            boolean a = k == 1 || k == 2, b = k > 1;
            double x = d == Direction.EAST ? x1 : d == Direction.WEST ? x0 : a ? x1 : x0;
            double y = d == Direction.UP ? y1 : b ? y1 : y0;
            double z = d == Direction.SOUTH ? z1 : d == Direction.NORTH ? z0 : d == Direction.UP ? b ? z1 : z0 : a ? z1 : z0;
            double u = me.getX() + x, v = me.getZ() + z;
            if (d.getAxis() == Direction.Axis.X) u += me.getY() + y; // down a wall it goes on as it came to its edge
            else if (d.getAxis() == Direction.Axis.Z) v += me.getY() + y;
            corner(to, n, k, x, y, z, u / 16, v / 16);
        }
    }

    private static void corner(float[] to, int n, int k, double x, double y, double z, double u, double v) {
        int o = n * 20 + k * 5;
        to[o] = (float) x;
        to[o + 1] = (float) y;
        to[o + 2] = (float) z;
        to[o + 3] = (float) u;
        to[o + 4] = (float) v;
    }

    private static void plant(Minecraft mc, BlockState s, BlockPos at, int x, int y, int z, RandomSource random) {
        Vec3 off = s.getOffset(mc.level, at);
        random.setSeed(s.getSeed(at));
        for (var q : mc.getBlockRenderer().getBlockModel(s).getQuads(s, null, random)) {
            int[] d = q.getVertices();
            plants = room(plants, leaves);
            for (int k = 0; k < 4; k++)
                corner(plants, leaves, k, x + off.x + Float.intBitsToFloat(d[k * 8]), y + off.y + Float.intBitsToFloat(d[k * 8 + 1]), z + off.z + Float.intBitsToFloat(d[k * 8 + 2]), Float.intBitsToFloat(d[k * 8 + 4]), Float.intBitsToFloat(d[k * 8 + 5]));
            leaves++;
        }
    }

    private static final ByteBufferBuilder BUFFER = new ByteBufferBuilder(1 << 18);

    /** Draws it, {@code a} strong. The state for blended light in the world is set. */
    static void draw(Minecraft mc, Vec3 cam, float a, float pt) {
        if (a <= 0.01f || count == 0 || height == null) return;
        Vec3 me = mc.player.getPosition(pt);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, groundAt);
        put(faces, count, cam, me, 255, 255, 255, a);
        if (leaves == 0) return;
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        put(plants, leaves, cam, me, 255, 92, 40, a * 0.5f);
    }

    private static void put(float[] of, int n, Vec3 cam, Vec3 me, int r, int g, int b, float a) {
        var out = new BufferBuilder(BUFFER, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        double dx = from.getX() - cam.x, dy = from.getY() - cam.y, dz = from.getZ() - cam.z, mx = from.getX() - me.x, mz = from.getZ() - me.z;
        for (int i = 0, o = 0; i < n * 4; i++, o += 5) {
            double x = of[o] + mx, z = of[o + 2] + mz;
            float d = (float) Math.sqrt(x * x + z * z) + 1.6f * (noise((from.getX() + of[o]) * 16, (from.getZ() + of[o + 2]) * 16, 32, 9) - 0.5f), fade = Mth.clamp((FAR - 0.6f - d) / 3.2f, 0f, 1f);
            out.addVertex((float) (of[o] + dx), (float) (of[o + 1] + dy), (float) (of[o + 2] + dz)).setUv(of[o + 3], of[o + 4]).setColor(r, g, b, (int) (255 * a * fade));
        }
        var mesh = out.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    /** The picture for what can be moved. */
    static ResourceLocation thing() {
        return thingAt;
    }
}
