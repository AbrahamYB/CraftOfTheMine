package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.ultrahand.Ultrahand;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Everything Ultrahand puts in the world. Movable blocks are washed orange, the one aimed at or held green; the arm glows and lights the
 * ground; a grab draws jagged rings of pixels in onto the block; a braid of light holds it; glue reaches for the block it would stick to; and a
 * star and a bright seam show that it stuck.
 * <p>
 * The held block itself goes through the game's buffers, so it is lit like the world. All light is flat colour, drawn after the finished
 * level straight to the screen, so a shader pack leaves its colours alone (as with the ribbons of an Ascend).
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class UltraWorld {
    private UltraWorld() {}

    static final int ORANGE = 0xFF9664, GREEN = 0x3CDC96, MINT = 0x69E6B4, CORE = 0xEBFFF5, EDGE = 0x78FF3C, GLUE = 0xCDF5AF, SPARK = 0xFCFC96, SEAM = 0x2DF596;

    // ------------------------------------------------------------------------------------------------ what is movable nearby

    private static final int AROUND = 22, UP = 14, MOST = 900;
    private static List<BlockPos> movable = List.of();
    private static int scanned = -100;

    /** Looks for movable blocks round the player, a few times a second. */
    static void scan(Minecraft mc, int clock) {
        if (clock - scanned < 8 && clock >= scanned) return;
        scanned = clock;
        BlockPos me = mc.player.blockPosition();
        var found = new ArrayList<BlockPos>();
        var at = new BlockPos.MutableBlockPos();
        for (int y = -UP; y <= UP; y++) for (int x = -AROUND; x <= AROUND; x++) for (int z = -AROUND; z <= AROUND; z++) {
            at.set(me.getX() + x, me.getY() + y, me.getZ() + z);
            BlockState s = mc.level.getBlockState(at);
            if (s.is(Ultrahand.GLOWS) && Ultrahand.movable(s, mc.level, at)) found.add(at.immutable());
        }
        if (found.size() > MOST) {
            found.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(me)));
            found.subList(MOST, found.size()).clear();
        }
        movable = found;
    }

    // ------------------------------------------------------------------------------------------------ drawing

    private static final ByteBufferBuilder BLEND = new ByteBufferBuilder(1 << 18), LIGHT = new ByteBufferBuilder(1 << 18), LEAVES = new ByteBufferBuilder(1 << 16);
    /** Blended colour, and light that is added. Coordinates are relative to the camera. */
    private static BufferBuilder blend, light, leaves;
    private static Vec3 cam;
    private static Vector3f right, up, toward;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || UltraClient.ACTS.isEmpty() && UltraClient.LOOSE.isEmpty() && UltraClient.STUCK.isEmpty()) {
            UltraShape.forget();
            LET_GO.clear();
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) held(mc, event);
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        cam = ClientCompat.cameraPos();
        var c = mc.gameRenderer.getMainCamera();
        right = new Vector3f(c.getLeftVector()).negate();
        up = new Vector3f(c.getUpVector());
        toward = new Vector3f(c.getLookVector()).negate();
        blend = new BufferBuilder(BLEND, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        light = new BufferBuilder(LIGHT, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        leaves = new BufferBuilder(LEAVES, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float pt = ClientCompat.partialTick(false);
        UltraClient.Act mine = UltraClient.mine();
        if (mine != null && mine.phase != Ultrahand.PULL) tints(mc, mine);
        for (var e : UltraClient.ACTS.entrySet()) act(mc, e.getValue(), e.getValue() == mine && mc.options.getCameraType().isFirstPerson() ? null : UltraPose.LIMBS.get(e.getKey()), event.getProjectionMatrix(), pt);
        for (var s : UltraClient.STUCK) stuck(mc, s);
        UltraMobs.collect(mc, mine, cam, pt);
        UltraMobs.prepare();

        var view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(-1f, -4f);
        RenderSystem.defaultBlendFunc();
        flush(blend);
        UltraMobs.draw();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        flush(light);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        flush(leaves);
        RenderSystem.defaultBlendFunc();
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.restoreProjectionMatrix();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        lateGlove();
    }

    private static void flush(BufferBuilder b) {
        var mesh = b.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    private static void v(BufferBuilder b, double x, double y, double z, int rgb, float a) {
        b.addVertex((float) x, (float) y, (float) z).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) (255 * Mth.clamp(a, 0f, 1f)));
    }

    private static void quad(BufferBuilder b, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, int rgb, float a) {
        v(b, p0.x, p0.y, p0.z, rgb, a);
        v(b, p1.x, p1.y, p1.z, rgb, a);
        v(b, p2.x, p2.y, p2.z, rgb, a);
        v(b, p3.x, p3.y, p3.z, rgb, a);
    }

    /** A square facing the camera. */
    private static void dot(BufferBuilder b, Vector3f at, float half, int rgb, float a) {
        Vector3f r = new Vector3f(right).mul(half), u = new Vector3f(up).mul(half);
        quad(b, new Vector3f(at).sub(r).sub(u), new Vector3f(at).add(r).sub(u), new Vector3f(at).add(r).add(u), new Vector3f(at).sub(r).add(u), rgb, a);
    }

    private static int mix(int a, int b, float k) {
        k = Mth.clamp(k, 0f, 1f);
        return (int) Mth.lerp(k, a >> 16 & 255, b >> 16 & 255) << 16 | (int) Mth.lerp(k, a >> 8 & 255, b >> 8 & 255) << 8 | (int) Mth.lerp(k, a & 255, b & 255);
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    private static float hash(int i, int salt) {
        int h = i * 374761393 + salt * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535f;
    }

    /** Smooth noise from -1 to 1 along x. */
    private static float noise(float x, int salt) {
        int i = Mth.floor(x);
        return Mth.lerp(smooth(x - i), hash(i, salt), hash(i + 1, salt)) * 2f - 1f;
    }

    private static Vector3f rel(Vec3 p) {
        return new Vector3f((float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z));
    }

    // ---- the held block, and the tints

    private static void held(Minecraft mc, RenderLevelStageEvent event) {
        var buffers = mc.renderBuffers().bufferSource();
        float pt = ClientCompat.partialTick(false);
        PoseStack ps = event.getPoseStack();
        Vec3 c = ClientCompat.cameraPos();
        for (UltraClient.Act a : UltraClient.ACTS.values()) if (a.at != null && a.block != null && a.phase >= Ultrahand.HOLD) block(mc, ps, buffers, a.block, a.at(pt).subtract(c), a.at(pt), a.turn(pt), round(a));
        LET_GO.keySet().retainAll(UltraClient.LOOSE.keySet());
        for (var e : UltraClient.LOOSE.entrySet()) {
            var entity = mc.level.getEntity(e.getKey());
            if (entity == null) continue;
            Vec3 at = entity.getPosition(pt).add(0, 0.49, 0);
            float now = UltraClient.now(), since = LET_GO.computeIfAbsent(e.getKey(), id -> now);
            block(mc, ps, buffers, e.getValue(), at.subtract(c), at, new Quaternionf(), 1f - smooth((now - since) / 5f));
        }
        for (var s : UltraClient.STUCK) if (UltraClient.now() - s.since() < 4f && mc.level.getBlockState(s.pos()).is(s.state().getBlock())) { // until the world is drawn with it
            Vec3 at = Vec3.atCenterOf(s.pos());
            block(mc, ps, buffers, s.state(), at.subtract(c), at, new Quaternionf(), 0f);
        }
        buffers.endBatch();
    }

    /** When each falling block was let go: it is square again soon after. */
    private static final java.util.Map<Integer, Float> LET_GO = new java.util.HashMap<>();

    /** How round a held block is: it becomes so as it is taken, and is square again as it reaches its place. */
    private static float round(UltraClient.Act a) {
        return a.phase == Ultrahand.HOLD ? smooth(a.age() / 5f) : 1f - smooth(a.age() / (Ultrahand.PULL_TICKS - 1.5f));
    }

    private static void block(Minecraft mc, PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buffers, BlockState s, Vec3 rel, Vec3 at, Quaternionf turn, float round) {
        ps.pushPose();
        ps.translate(rel.x, rel.y, rel.z);
        ps.mulPose(turn);
        ps.translate(-0.5, -0.5, -0.5);
        BlockPos half = Ultrahand.half(s);
        int light = lightAt(mc, half != null && half.getY() > 0 ? at.add(0, 0.7, 0) : at);
        if (!UltraShape.draw(mc, s, ps, buffers, round, light)) {
            mc.getBlockRenderer().renderSingleBlock(s, ps, buffers, light, OverlayTexture.NO_OVERLAY);
            if (half != null && s.getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL) { // a door, a tall plant; a bed is drawn whole
                ps.translate(half.getX(), half.getY(), half.getZ());
                mc.getBlockRenderer().renderSingleBlock(Ultrahand.otherHalf(s), ps, buffers, light, OverlayTexture.NO_OVERLAY);
            }
        }
        ps.popPose();
    }

    /** The light at a point between the blocks: the brightest round it, so it does not go dark as it passes close to a wall. */
    private static int lightAt(Minecraft mc, Vec3 at) {
        int sky = 0, lamp = 0;
        for (int i = -1; i < 6; i++) {
            Vec3 p = i < 0 ? at : at.add(Vec3.atLowerCornerOf(Direction.from3DDataValue(i).getNormal()).scale(0.55));
            int l = LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
            sky = Math.max(sky, l >> 16 & 0xFFFF);
            lamp = Math.max(lamp, l & 0xFFFF);
        }
        return sky << 16 | lamp;
    }

    private static void tints(Minecraft mc, UltraClient.Act a) {
        float in = smooth((UltraClient.now() - a.started) / 3f) * 0.42f;
        for (BlockPos p : movable) if (!p.equals(a.target) && Ultrahand.movable(mc.level.getBlockState(p), mc.level, p)) tint(mc, p, ORANGE, in);
        if (a.target != null) tint(mc, a.target, GREEN, in * 1.35f);
    }

    /** The colour on a block of the world: a plate with round corners on each side that can be seen. The block under it stays as the world draws it. */
    private static void tint(Minecraft mc, BlockPos p, int rgb, float alpha) {
        BlockState s = mc.level.getBlockState(p);
        BlockPos half = Ultrahand.half(s);
        if (half != null && rgb == ORANGE && half.getX() + half.getY() + half.getZ() < 0 && mc.level.getBlockState(p.offset(half)).is(s.getBlock())) return; // its other half has both
        var shape = s.getShape(mc.level, p);
        if (shape.isEmpty()) return;
        AABB box = UltraShape.box(mc, s, p).inflate(0.002);
        boolean full = net.minecraft.world.level.block.Block.isShapeFullBlock(shape);
        double x = p.getX() - cam.x, y = p.getY() - cam.y, z = p.getZ() - cam.z, far = x * x + y * y + z * z;
        int steps = rgb == GREEN || far < 64 ? 5 : far < 196 ? 2 : 1;
        for (Direction d : Direction.values()) {
            Direction.Axis axis = d.getAxis();
            double plane = (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(axis) : box.min(axis)) + axis.choose(x, y, z);
            if (plane * d.getAxisDirection().getStep() > 0) continue; // it looks away
            BlockPos n = p.relative(d);
            if (full && mc.level.getBlockState(n).isSolidRender(mc.level, n)) continue;
            float shade = d == Direction.DOWN ? 0.7f : d == Direction.UP ? 1f : axis == Direction.Axis.Z ? 0.92f : 0.82f;
            plate(axis, plane, box, x, y, z, steps, mix(0, rgb, shade), alpha);
        }
    }

    /** A side of a box with its corners cut round, in slices. */
    private static void plate(Direction.Axis axis, double plane, AABB box, double x, double y, double z, int steps, int rgb, float a) {
        Direction.Axis i = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X, j = axis == Direction.Axis.Y ? Direction.Axis.Z : Direction.Axis.Y;
        double i0 = box.min(i) + i.choose(x, y, z), i1 = box.max(i) + i.choose(x, y, z), j0 = box.min(j) + j.choose(x, y, z), j1 = box.max(j) + j.choose(x, y, z);
        float r = i1 - i0 < 0.5 || j1 - j0 < 0.5 ? 0f : UltraShape.ROUND; // a thin side stays as it is
        if (r == 0f) {
            slice(axis, plane, i0, i1, j0, i0, i1, j1, rgb, a);
            return;
        }
        float under = a * 0.5f; // the block's own corners stay in the world: with less colour they step back, with none they would stand out
        slice(axis, plane, i0, i1, j0, i0, i1, j1, rgb, under);
        a = 1f - (1f - a) / (1f - under);
        double in = r, up = 0;
        for (int k = 1; k <= steps; k++) {
            float t = Mth.HALF_PI * k / steps;
            double in2 = r * (1 - Mth.sin(t)), up2 = r * (1 - Mth.cos(t));
            slice(axis, plane, i0 + in, i1 - in, j0 + up, i0 + in2, i1 - in2, j0 + up2, rgb, a);
            slice(axis, plane, i0 + in, i1 - in, j1 - up, i0 + in2, i1 - in2, j1 - up2, rgb, a);
            in = in2;
            up = up2;
        }
        slice(axis, plane, i0, i1, j0 + r, i0, i1, j1 - r, rgb, a);
    }

    private static void slice(Direction.Axis axis, double plane, double a0, double a1, double aj, double b0, double b1, double bj, int rgb, float a) {
        for (int k = 0; k < 4; k++) {
            double i = k == 0 ? a0 : k == 1 ? a1 : k == 2 ? b1 : b0, j = k < 2 ? aj : bj;
            switch (axis) {
                case X -> v(blend, plane, j, i, rgb, a);
                case Y -> v(blend, i, plane, j, rgb, a);
                case Z -> v(blend, i, j, plane, rgb, a);
            }
        }
    }

    private static void face(BufferBuilder b, Matrix4f m, AABB x, Direction d, int rgb, float a) {
        float x0 = (float) x.minX, y0 = (float) x.minY, z0 = (float) x.minZ, x1 = (float) x.maxX, y1 = (float) x.maxY, z1 = (float) x.maxZ;
        float[][] c = switch (d) {
            case DOWN -> new float[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}};
            case UP -> new float[][] {{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case NORTH -> new float[][] {{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}};
            case SOUTH -> new float[][] {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
            case WEST -> new float[][] {{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
            case EAST -> new float[][] {{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}};
        };
        for (float[] p : c) {
            Vector3f at = m.transformPosition(new Vector3f(p[0], p[1], p[2]));
            v(b, at.x, at.y, at.z, rgb, a);
        }
    }

    // ---- one player's hand

    /** {@code l} null: the player's body is not drawn. Their own eyes then see the light come from the hand at the edge of the view. */
    private static void act(Minecraft mc, UltraClient.Act a, UltraPose.Limbs l, Matrix4f projection, float pt) {
        float age = a.age();
        if (l == null && a == UltraClient.mine()) {
            float wide = 1f / projection.m11(); // the hand is drawn with a view of 70 degrees, whatever the world has
            Vector3f hand = new Vector3f(toward).mul(-1.1f).add(new Vector3f(right).mul(0.96f * wide)).add(new Vector3f(up).mul(-0.47f * wide));
            float held = a.phase == Ultrahand.AIM ? 0f : smooth(age / 3f);
            if (held < 1f) ground(mc, hand, smooth((UltraClient.now() - a.started) / 3f) * (1f - held));
            if (a.phase == Ultrahand.HOLD && a.at != null) beam(a, hand, new Vector3f(hand).normalize().add(new Vector3f(up).mul(0.12f)).normalize(), pt, age); // straight away from the eye: the turns round the arm stay behind the hand
        }
        if (l != null) {
            Matrix4f shift = new Matrix4f().translation((float) (l.camera().x - cam.x), (float) (l.camera().y - cam.y), (float) (l.camera().z - cam.z));
            float out = a.phase == Ultrahand.PULL ? 1f - smooth(age / 5f) : smooth((UltraClient.now() - a.started) / 3f), held = a.phase == Ultrahand.AIM ? 0f : smooth(age / 3f);
            arm(new Matrix4f(shift).mul(l.arm()), new Matrix4f(shift).mul(l.hand()), l.slim(), out, held);
            air(new Matrix4f(shift).mul(l.hand()), l.slim(), out, held);
            Vector3f hand = new Matrix4f(shift).mul(l.hand()).transformPosition(new Vector3f(l.slim() ? -0.5f / 16f : -1f / 16f, 6f / 16f, 0f));
            if (held < 1f) {
                ground(mc, hand, out * (1f - held));
                for (Matrix4f m : new Matrix4f[] {l.legR(), l.legL()}) lit(new Matrix4f(shift).mul(m), -2, 0, 2, 6, hand, out * (1f - held));
                for (Matrix4f m : new Matrix4f[] {l.shinR(), l.shinL()}) lit(new Matrix4f(shift).mul(m), -2, 0, 2, 6, hand, out * (1f - held));
                lit(new Matrix4f(shift).mul(l.body()), -4, 0, 4, 12, hand, out * (1f - held));
            }
            if (a.phase == Ultrahand.HOLD && a.at != null) {
                ring(hand, age);
                beam(a, hand, new Matrix4f(shift).mul(l.hand()).transformDirection(new Vector3f(0f, 1f, 0f)).normalize(), pt, age);
            }
        }
        if (a.at == null) return;
        if (a.phase == Ultrahand.HOLD) {
            Vec3 at = a.at(pt);
            if (a.block != null) {
                Matrix4f m = new Matrix4f().translation(rel(at)).rotate(a.turn(pt)).translate(-0.5f, -0.5f, -0.5f);
                UltraShape.shell(UltraShape.box(mc, a.block, BlockPos.containing(at)).inflate(0.004), round(a), (p0, p1, p2, p3, n) -> {
                    float y = m.transformDirection(new Vector3f(n)).y;
                    quad(blend, m.transformPosition(new Vector3f(p0)), m.transformPosition(new Vector3f(p1)), m.transformPosition(new Vector3f(p2)), m.transformPosition(new Vector3f(p3)), mix(0, GREEN, 0.86f + 0.14f * y), 0.55f);
                });
            }
            burst(rel(at), age);
        }
        if (a.side != null && a.phase >= Ultrahand.HOLD) glue(a, pt);
    }

    /** Which of an arm's 4 x 12 pixels carry the light, from the shoulder down: a winding line. Each side of the arm starts a pixel further along. */
    private static final String[] LINE = {"1100", "0100", "0111", "0001", "1101", "1001", "1011", "0010", "1110", "1000", "1011", "1101"};

    /** The arm: dark green and mint, wound round with pale light, the colours of the ribbons that come from it; while looking for something the forearm burns brighter. */
    private static void arm(Matrix4f upper, Matrix4f lower, boolean slim, float out, float held) {
        if (out <= 0.01f) return;
        float x0 = slim ? -2f : -3f, e = 0.45f, t = UltraClient.now();
        int w = slim ? 3 : 4;
        for (int side = 0; side < 4; side++) for (int row = 0; row < 12; row++) {
            int cells = side % 2 == 0 ? w : 4;
            Matrix4f m = row < 6 ? upper : lower;
            float y = row < 6 ? row - 2f : row - 6f;
            for (int c = 0; c < cells; c++) {
                boolean on = LINE[(row + side * 3) % 12].charAt(c) == '1';
                float pulse = 0.85f + 0.15f * Mth.sin(t * 0.35f - row * 0.7f + side), speck = hash(row * 16 + c + side * 211, 5);
                int base = speck < 0.4f ? 0x1E8C5F : speck < 0.75f ? 0x37B983 : MINT, line = mix(MINT, CORE, pulse * 1.6f - 0.7f);
                if (row >= 5) { // the forearm
                    float white = noise(c * 0.45f + side * 3.1f + t * 0.03f, 6) + noise(row * 0.4f - t * 0.05f, 7) * 0.8f;
                    int hot = speck < 0.16f ? 0x1E5A37 : white > 0.12f ? 0xF8FFF5 : white > -0.25f ? 0xAAFFBE : 0x50F082;
                    base = mix(hot, base, held);
                    line = mix(hot, line, held);
                }
                Vector3f[] q = new Vector3f[4];
                float a0 = c, a1 = c + 1f, z0 = -2f - e, z1 = 2f + e, lo = x0 - e, hi = x0 + w + e;
                for (int k = 0; k < 4; k++) {
                    float u = k == 0 || k == 3 ? a0 : a1, vv = y + (k < 2 ? 0f : row == 11 ? 1.36f : 1f);
                    float wide = (u / cells) * (side % 2 == 0 ? hi - lo : z1 - z0);
                    Vector3f at = switch (side) {
                        case 0 -> new Vector3f(lo + wide, vv, z1);
                        case 1 -> new Vector3f(hi, vv, z1 - wide);
                        case 2 -> new Vector3f(hi - wide, vv, z0);
                        default -> new Vector3f(lo, vv, z0 + wide);
                    };
                    q[k] = m.transformPosition(at.div(16f));
                }
                quad(blend, q[0], q[1], q[2], q[3], on ? line : base, out);
                if (on || row >= 5) quad(light, q[0], q[1], q[2], q[3], mix(0x28FF50, GREEN, held), out * 0.25f * pulse);
            }
        }
        // the end of the fist
        Vector3f[] q = new Vector3f[4];
        float[][] end = {{x0 - e, -2f - e}, {x0 + w + e, -2f - e}, {x0 + w + e, 2f + e}, {x0 - e, 2f + e}};
        for (int k = 0; k < 4; k++) q[k] = lower.transformPosition(new Vector3f(end[k][0] / 16f, 6.36f / 16f, end[k][1] / 16f));
        quad(blend, q[0], q[1], q[2], q[3], mix(0x8CFFAA, CORE, held), out);
    }

    private static final ByteBufferBuilder GLOVE = new ByteBufferBuilder(1 << 15), GLOVE_LIGHT = new ByteBufferBuilder(1 << 15);

    /** The player's own hand, seen with their own eyes: the same light on it. It goes round the arm and hides it, so it is drawn first. */
    @SubscribeEvent
    public static void onHand(net.neoforged.neoforge.client.event.RenderArmEvent event) {
        UltraClient.Act a = UltraClient.mine();
        if (a == null || event.getArm() != net.minecraft.world.entity.HumanoidArm.RIGHT) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(event.getPlayer()) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer r)) return;
        boolean slim = event.getPlayer().getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        var part = r.getModel().rightArm;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(part.getInitialPose().x / 16f, part.getInitialPose().y / 16f, part.getInitialPose().z / 16f);
        ps.mulPose(new Quaternionf().rotationZ(0.1f)); // as vanilla holds it there
        Matrix4f upper = new Matrix4f(ps.last().pose());
        ps.popPose();
        if (com.botwclimb.client.ascend.TotkRibbons.shaders()) { // the pack would paint it over: it is drawn on the finished picture instead
            glove = new Glove(upper, new Matrix4f(RenderSystem.getModelViewMatrix()), new Matrix4f(RenderSystem.getProjectionMatrix()), slim);
            return;
        }
        glove(a, upper, slim);
    }

    /** The first-person hand of this frame, and how it was seen. */
    private record Glove(Matrix4f upper, Matrix4f view, Matrix4f projection, boolean slim) {}

    private static Glove glove;

    /** On the finished picture: before anything in the world, as the hand is. */
    private static void lateGlove() {
        Glove g = glove;
        glove = null;
        UltraClient.Act a = UltraClient.mine();
        if (g == null || a == null) return;
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(g.view);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(g.projection, VertexSorting.DISTANCE_TO_ORIGIN);
        org.lwjgl.opengl.GL11.glDepthRange(0, 0.02);
        glove(a, g.upper, g.slim);
        org.lwjgl.opengl.GL11.glDepthRange(0, 1);
        RenderSystem.restoreProjectionMatrix();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    private static void glove(UltraClient.Act a, Matrix4f upper, boolean slim) {
        BufferBuilder blendWas = blend, lightWas = light;
        blend = new BufferBuilder(GLOVE, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        light = new BufferBuilder(GLOVE_LIGHT, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float out = a.phase == Ultrahand.PULL ? 1f - smooth(a.age() / 5f) : smooth((UltraClient.now() - a.started) / 3f);
        arm(upper, new Matrix4f(upper).translate(0f, 0.25f, 0f), slim, out, a.phase == Ultrahand.AIM ? 0f : smooth(a.age() / 3f));
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515);
        RenderSystem.depthMask(out > 0.99f);
        RenderSystem.disableCull();
        flush(blend);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        flush(light);
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        blend = blendWas;
        light = lightWas;
    }

    /** The air round the fist. */
    private static void air(Matrix4f lower, boolean slim, float out, float held) {
        float x0 = slim ? -2f : -3f;
        int w = slim ? 3 : 4;
        for (int i = 3; i > 0; i--) dot(light, lower.transformPosition(new Vector3f((x0 + w / 2f) / 16f, 2.5f / 16f, 0f)), 0.13f * i, mix(0x3CFF6E, GREEN, held), 0.09f * out * (1f - 0.35f * held));
    }

    /** The hand's light on a box of the body (model pixels), fading with the distance from the hand. */
    private static void lit(Matrix4f m, float x0, float y0, float x1, float y1, Vector3f hand, float a) {
        float e = 0.3f;
        for (int side = 0; side < 4; side++) for (int row = 0; row < 3; row++) for (int c = 0; c < 2; c++) for (int k = 0; k < 4; k++) {
            float u = (c + (k == 0 || k == 3 ? 0 : 1)) / 2f, y = Mth.lerp((row + (k < 2 ? 0 : 1)) / 3f, y0, y1), lo = x0 - e, hi = x1 + e, z = 2f + e;
            Vector3f at = m.transformPosition((switch (side) {
                case 0 -> new Vector3f(Mth.lerp(u, lo, hi), y, z);
                case 1 -> new Vector3f(hi, y, Mth.lerp(u, z, -z));
                case 2 -> new Vector3f(Mth.lerp(u, hi, lo), y, -z);
                default -> new Vector3f(lo, y, Mth.lerp(u, -z, z));
            }).div(16f));
            float near = Math.max(0f, 1f - at.distance(hand) / 1.55f);
            v(light, at.x, at.y, at.z, 0x14E650, a * near * near * 0.95f);
        }
    }

    /** The hand's light on the ground: a pool of yellow green, over whatever ground there is. */
    private static void ground(Minecraft mc, Vector3f hand, float a) {
        double hx = hand.x + cam.x, hy = hand.y + cam.y, hz = hand.z + cam.z;
        float reach = 2.3f, step = 0.25f;
        int n = (int) (reach / step);
        var at = new BlockPos.MutableBlockPos();
        for (int i = -n; i < n; i++) for (int j = -n; j < n; j++) {
            double x = (Math.floor(hx / step) + i) * step, z = (Math.floor(hz / step) + j) * step;
            if (fall(x + step / 2, z + step / 2, hx, hz, reach) <= 0f) continue;
            double top = Double.NaN;
            for (int y = Mth.floor(hy); y > hy - 3; y--) {
                at.set(Mth.floor(x + 0.01), y, Mth.floor(z + 0.01));
                var shape = mc.level.getBlockState(at).getCollisionShape(mc.level, at);
                if (shape.isEmpty()) continue;
                top = y + shape.max(Direction.Axis.Y);
                break;
            }
            if (Double.isNaN(top) || top > hy + 0.2) continue;
            float down = (float) Mth.clamp(1.3 - (hy - top) * 0.4, 0, 1), y = (float) (top + 0.004 - cam.y);
            for (int k = 0; k < 4; k++) {
                double cx = x + (k == 1 || k == 2 ? step : 0), cz = z + (k > 1 ? step : 0);
                v(light, cx - cam.x, y, cz - cam.z, 0x96F000, a * down * fall(cx, cz, hx, hz, reach) * 1.05f);
            }
        }
        // the plants in it catch it too, leaf by leaf
        var random = net.minecraft.util.RandomSource.create();
        for (int x = Mth.floor(hx - reach); x <= hx + reach; x++) for (int z = Mth.floor(hz - reach); z <= hz + reach; z++) for (int y = Mth.floor(hy) - 2; y <= hy; y++) {
            at.set(x, y, z);
            BlockState s = mc.level.getBlockState(at);
            if (s.isAir() || !(s.getBlock() instanceof net.minecraft.world.level.block.BushBlock)) continue;
            Vec3 off = s.getOffset(mc.level, at);
            random.setSeed(s.getSeed(at));
            for (var q : mc.getBlockRenderer().getBlockModel(s).getQuads(s, null, random)) {
                int[] d = q.getVertices();
                for (int k = 0; k < 4; k++) {
                    double vx = x + off.x + Float.intBitsToFloat(d[k * 8]), vy = y + off.y + Float.intBitsToFloat(d[k * 8 + 1]), vz = z + off.z + Float.intBitsToFloat(d[k * 8 + 2]);
                    leaves.addVertex((float) (vx - cam.x), (float) (vy - cam.y), (float) (vz - cam.z)).setUv(Float.intBitsToFloat(d[k * 8 + 4]), Float.intBitsToFloat(d[k * 8 + 5]))
                            .setColor(190, 255, 20, (int) (255 * Mth.clamp(a * 1.1f * fall(vx, vz, hx, hz, 1.8f), 0f, 1f)));
                }
            }
        }
    }

    private static float fall(double x, double z, double hx, double hz, float reach) {
        float d = (float) Math.sqrt((x - hx) * (x - hx) + (z - hz) * (z - hz)) / reach;
        return d >= 1f ? 0f : (1f - d) * (1f - d);
    }

    // ---- the grab

    /** A curve round {@code c} in the plane of the screen, drawn as squares of a grid. {@code from}..{@code to}: how much of the turn, from straight right counted up. */
    private static void loop(BufferBuilder b, Vector3f c, float rx, float ry, float jag, int salt, float from, float to, float px, int rgb, float a) {
        Set<Long> seen = new HashSet<>();
        int n = (int) Math.ceil(Mth.TWO_PI * Math.max(rx, ry) * Math.abs(to - from) / px * 1.6f) + 4;
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n, an = Mth.TWO_PI * Mth.lerp(k, from, to), r = 1f + jag * noise(an * 2.4f, salt) + jag * 0.5f * noise(an * 6f, salt + 1);
            int gx = Math.round(rx * r * Mth.cos(an) / px), gy = Math.round(ry * r * Mth.sin(an) / px);
            if (!seen.add((long) gx << 32 ^ gy & 0xFFFFFFFFL)) continue;
            float ends = smooth(Math.min(k, 1f - k) * 6f);
            if (hash(gx * 31 + gy, salt) > ends * 1.4f) continue;
            dot(b, new Vector3f(c).add(new Vector3f(right).mul(gx * px)).add(new Vector3f(up).mul(gy * px)), px * 0.5f, rgb, a * (0.65f + 0.35f * hash(gx * 17 + gy * 5, salt + 3)) * ends);
        }
    }

    /** The jagged rings that close in on the block just grabbed, and end as two bars of light at its sides. */
    private static void burst(Vector3f at, float age) {
        if (age < 2.5f || age > 15f) return;
        Vector3f c = new Vector3f(at).add(new Vector3f(toward).mul(0.75f)); // in front of the block
        float in = Mth.clamp((age - 2.5f) / 7f, 0f, 1f), r = Mth.lerp(in * in * (3f - 2f * in), 3.1f, 0.85f), flat = smooth((age - 8.5f) / 2f), gone = 1f - smooth((age - 12f) / 3f);
        int rgb = mix(0x9CF5D7, 0x3CF56E, in);
        float a = 0.9f * smooth((age - 2.5f) * 1.5f) * gone, px = Mth.lerp(flat, Mth.lerp(in, 0.19f, 0.13f), 0.17f);
        for (BufferBuilder b : new BufferBuilder[] {blend, light}) {
            float s = b == light ? 0.35f : 1f;
            loop(b, c, r * (1f + 0.5f * flat), r * (1f - 0.86f * flat), 0.13f, 3 + (int) (age / 2f), -0.06f, 0.56f, px, rgb, a * s);
            loop(b, c, r * (1.18f + 0.6f * flat), r * (1.12f - 0.9f * flat), 0.30f, 11 + (int) (age / 2f), 0.02f, 0.34f, px, rgb, a * 0.8f * s);
            loop(b, c, r * (1.25f + 0.5f * flat), r * (1f - 0.9f * flat), 0.26f, 23 + (int) (age / 2f), 0.27f, 0.57f, px, rgb, a * 0.75f * s);
        }
    }

    /** The thin pale ring that opens round the hand as it grabs. */
    private static void ring(Vector3f hand, float age) {
        if (age > 11f) return;
        float k = age / 11f, r = Mth.lerp(1f - (1f - k) * (1f - k), 0.25f, 0.85f);
        loop(blend, hand, r, r, 0.07f, 41, 0.06f, 0.95f, 0.045f, 0xE6FAAF, 0.9f * (1f - k * k));
    }

    // ---- the braid of light

    /** Three broad ribbons, a white one, and four white shards that each run only part of the way. */
    private static final int STRANDS = 8;
    /** The side of one pixel of the ribbons, in blocks, as on the Ascend's spirals; and how far down the forearm they begin. */
    private static final float PIXEL = 0.0625f, WRAP = 0.34f;

    /**
     * The braid that holds the block: it winds round the forearm, leaves over the hand the way the arm points, and takes hold of the block.
     * Made like the ribbons of an Ascend: every strand is cut in columns a pixel long, and {@code q} moves a column from a piece of the smooth
     * line (0, in the braid's heart) to whole squares on one pixel grid (1, toward its edges and at both ends). {@code arm}: the forearm's direction.
     */
    private static void beam(UltraClient.Act a, Vector3f hand, Vector3f arm, float pt, float age) {
        Vector3f end = rel(a.at(pt)), way = new Vector3f(end).sub(hand);
        float len = way.length(), t = UltraClient.now(), grown = smooth((age - 1f) / 6f), young = 1f - smooth((age - 3f) / 6f);
        if (len < 0.2f || grown <= 0f) return;
        way.div(len);
        Vector3f lead = new Vector3f(arm).mul(Math.min(0.8f, len * 0.3f)).add(hand), bend = rel(a.midO.lerp(a.mid, pt)).lerp(hand, 0.4f); // the middle hangs behind when the block moves
        AABB hull = null; // the held block's own box: the strands lie on it and do not go in
        Quaternionf back = a.turn(pt).conjugate();
        if (a.block != null) {
            var shape = a.block.getShape(Minecraft.getInstance().level, BlockPos.containing(a.at(pt)));
            hull = (shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds()).move(-0.5, -0.5, -0.5).inflate(0.035);
        }
        Vector3f leave = new Vector3f(toward).sub(way), leaveIn = back.transform(leave.lengthSquared() < 0.01f ? leave.set(toward) : leave.normalize(), new Vector3f());
        // the line down the middle, a point a pixel: on the forearm (k below 0), then through the air (k from 0 to 1)
        int wrap = Math.round(WRAP / PIXEL), n = wrap + Math.max(8, (int) Math.ceil(len / PIXEL));
        Vector3f[] line = new Vector3f[n + 1], side = new Vector3f[n + 1], over = new Vector3f[n + 1];
        float[] ks = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float k = ks[i] = i < wrap ? (i - wrap) * PIXEL : (i - wrap) / (float) (n - wrap), u = 1f - k;
            line[i] = k < 0f ? new Vector3f(arm).mul(k).add(hand) : new Vector3f(hand).mul(u * u * u).add(new Vector3f(lead).mul(3f * u * u * k)).add(new Vector3f(bend).mul(3f * u * k * k)).add(new Vector3f(end).mul(k * k * k));
        }
        for (int i = 0; i <= n; i++) {
            Vector3f along = new Vector3f(line[Math.min(n, i + 1)]).sub(line[Math.max(0, i - 1)]);
            side[i] = along.normalize().cross(new Vector3f(line[i]).negate().normalize(), new Vector3f()); // flat to the eye
            Vector3f last = i == 0 ? right : side[i - 1];
            if (i > 0 && side[i].dot(last) < 0f) side[i].negate();
            side[i].add(new Vector3f(last).sub(new Vector3f(along).mul(last.dot(along))).mul(0.5f)).normalize(); // seen end on it keeps the way it had, instead of spinning round
            over[i] = new Vector3f(side[i]).cross(along).normalize();
        }
        Vector3f[] at = new Vector3f[n + 1];
        float[] off = new float[n + 1], half = new float[n + 1], qs = new float[n + 1], whole = new float[n + 1];
        for (int s = 0; s < STRANDS; s++) {
            float ph = s * Mth.TWO_PI / STRANDS + hash(s, 2) * 0.8f, own = hash(s, 7), dir = s % 2 == 0 ? 1f : -1f, wide = s < 3 ? Mth.lerp(own, 0.075f, 0.105f) : s == 3 ? 0.055f : 0.04f;
            float part = s < 4 ? 0f : (s - 4) * 0.24f + 0.04f * Mth.sin(t * 0.05f + s), share = s < 4 ? 1f : 0.3f; // where a shard starts, and how long it is
            for (int i = 0; i <= n; i++) {
                float k = ks[i], air = Math.max(0f, k), turnBy = ph + dir * (air * (3.4f + own) + (k < 0f ? k * 5f : 0f) + t * (0.10f + 0.05f * own));
                float loose = smooth(air * len / 0.7f), hook = smooth((k - 0.8f) / 0.2f); // tight round the arm, wider in the air
                float spread = Mth.lerp(loose, 0.16f, 0.15f + 0.12f * (float) Math.pow(Math.sin(Math.PI * Math.min(1f, air * 0.85f + 0.02f)), 0.7)), cos = Mth.cos(turnBy), sin = Mth.sin(turnBy);
                if (young > 0f && k > 0f) { // the first strands are scratches: straight strokes with corners
                    cos = Mth.lerp(young, cos, noise(k * 5f, s * 7 + 1));
                    sin = Mth.lerp(young, sin, noise(k * 5f, s * 7 + 2));
                }
                off[i] = cos * spread * (1f + hook * 0.9f);
                Vector3f p = new Vector3f(line[i]).add(new Vector3f(side[i]).mul(off[i])).add(new Vector3f(over[i]).mul(sin * spread * Mth.lerp(loose, 1f, 0.7f)));
                p.sub(new Vector3f(way).mul(0.42f * hook)).add(new Vector3f(toward).mul(0.30f * hook)); // it takes hold of the side that faces the hand
                if (hull != null && k > 0f) {
                    Vector3f in = back.transform(new Vector3f(p).sub(end));
                    if (hull.contains(in.x, in.y, in.z)) p.add(new Vector3f(leave).mul((float) Math.min(out(in.x, leaveIn.x, hull.minX, hull.maxX), Math.min(out(in.y, leaveIn.y, hull.minY, hull.maxY), out(in.z, leaveIn.z, hull.minZ, hull.maxZ)))));
                }
                at[i] = p;
                half[i] = wide * (0.45f + 0.55f * Math.abs(Mth.sin(air * 4.2f + ph * 1.7f + t * 0.06f))) * (1f - 0.55f * smooth((k - 0.85f) / 0.15f)) + 0.006f;
                if (s >= 4) { // pointed at both ends
                    float in = (k - part) / share;
                    half[i] = in <= 0f || in >= 1f ? 0f : wide * Mth.sin(Mth.PI * in);
                }
                whole[i] = k < 0f ? smooth((k + WRAP) / 0.2f + 0.2f) : smooth((grown - k) / 0.10f + 0.15f);
                qs[i] = Math.max(smooth((Math.abs(cos) - 0.1f) / 0.3f), Math.max(1f - smooth((k * len - 0.2f) / 0.5f), smooth((k - 0.8f) / 0.1f)));
            }
            for (int i = 0; i < n && ks[i] < grown; i++) column(s, i, at, side, off, half, qs[i + 1], whole[i + 1], s >= 3 ? CORE : MINT, wide);
        }
    }

    /** One column of a strand, a pixel long: its body, the light side of a broad one, and a soft edge of yellow green. */
    private static void column(int s, int i, Vector3f[] at, Vector3f[] side, float[] off, float[] half, float q, float whole, int rgb, float wide) {
        int j = i + 1;
        float w = (half[i] + half[j]) * 0.5f, mid = (off[i] + off[j]) * 0.5f;
        if (w < 0.012f || q > 0.5f && hash(j * 13 + s, 97) > whole * 1.15f) return;
        int cells = Math.max(1, Math.round(2f * w / PIXEL)), first = Math.round(mid / PIXEL - cells * 0.5f); // on the grid all strands share
        float lo = first * PIXEL, hi = lo + cells * PIXEL, fade = q > 0.5f ? 1f : whole;
        float a0 = Mth.lerp(q, -half[i], lo - off[i]), a1 = Mth.lerp(q, half[i], hi - off[i]), b0 = Mth.lerp(q, -half[j], lo - off[j]), b1 = Mth.lerp(q, half[j], hi - off[j]);
        boolean broad = rgb == MINT && wide >= 0.085f && cells > 1;
        if (q < 0.5f) {
            across(blend, at[i], at[j], side[i], side[j], a0, a1, b0, b1, rgb, 0.94f * fade, 0.94f * fade);
            if (broad) across(blend, at[i], at[j], side[i], side[j], Mth.lerp(0.62f, a1, a0), Mth.lerp(0.9f, a1, a0), Mth.lerp(0.62f, b1, b0), Mth.lerp(0.9f, b1, b0), CORE, 0.75f * fade, 0.75f * fade);
        } else for (int c = 0; c < cells; c++) { // each square has its own shade
            float k0 = c / (float) cells, k1 = (c + 1f) / cells;
            int tone = mix(0, broad && c == 0 ? mix(MINT, CORE, 0.8f) : rgb, 1f - (rgb == MINT ? 0.26f : 0.14f) * q * hash(j * 7 + s * 31 + first + c, 95));
            across(blend, at[i], at[j], side[i], side[j], Mth.lerp(k0, a0, a1), Mth.lerp(k1, a0, a1), Mth.lerp(k0, b0, b1), Mth.lerp(k1, b0, b1), tone, 0.96f, 0.96f);
        }
        float halo = 0.022f + wide * 0.35f;
        across(light, at[i], at[j], side[i], side[j], a0 - halo, a0, b0 - halo, b0, EDGE, 0f, 0.5f * fade);
        across(light, at[i], at[j], side[i], side[j], a1 + halo, a1, b1 + halo, b1, EDGE, 0f, 0.5f * fade);
    }

    /** A piece between two points of a strand, from one distance sideways to another at each. {@code lit0}, {@code lit1}: how strong it is along those two sides. */
    private static void across(BufferBuilder b, Vector3f p, Vector3f r, Vector3f sp, Vector3f sr, float p0, float p1, float r0, float r1, int rgb, float lit0, float lit1) {
        v(b, p.x + sp.x * p0, p.y + sp.y * p0, p.z + sp.z * p0, rgb, lit0);
        v(b, r.x + sr.x * r0, r.y + sr.y * r0, r.z + sr.z * r0, rgb, lit0);
        v(b, r.x + sr.x * r1, r.y + sr.y * r1, r.z + sr.z * r1, rgb, lit1);
        v(b, p.x + sp.x * p1, p.y + sp.y * p1, p.z + sp.z * p1, rgb, lit1);
    }

    /** How far it is along one axis from a point inside to the outside, going {@code by} a step. */
    private static double out(double at, double by, double min, double max) {
        return Math.abs(by) < 1e-4 ? Double.MAX_VALUE : ((by > 0 ? max : min) - at) / by;
    }

    // ---- the glue

    private static void glue(UltraClient.Act a, float pt) {
        Direction d = a.side;
        Vec3 foot = Vec3.atCenterOf(a.glue).subtract(Vec3.atLowerCornerOf(d.getNormal()).scale(0.49));
        Vector3f from = rel(foot), to = rel(a.at(pt)), n = d.step();
        Vector3f way = new Vector3f(to).sub(from);
        float len = Math.max(0f, way.length() - 0.5f), t = UltraClient.now(), in = smooth((t - a.glueSince) / 3f), px = 0.0625f;
        if (a.phase == Ultrahand.PULL) in *= 1f - smooth((a.age() - 6f) / 3f);
        if (in <= 0f) return;
        way.normalize();
        // the splat on the block: a ragged patch of pixels on its side
        Vector3f u = d.getAxis() == Direction.Axis.Y ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
        int step = (int) (t / 3f);
        for (int layer = 0; layer < 4; layer++) for (int x = -5; x <= 5; x++) for (int y = -5; y <= 5; y++) {
            float r = Mth.sqrt(x * x + y * y) * px, an = (float) Math.atan2(y, x), rim = (0.25f + 0.08f * noise(an * 1.6f + 20f + step * 0.15f, 3)) * in - layer * 0.05f;
            if (r > rim) continue;
            box(new Vector3f(from).add(new Vector3f(u).mul(x * px)).add(new Vector3f(w).mul(y * px)).add(new Vector3f(n).mul(px * layer)), u, w, n, px * 0.5f, px, mix(0, GLUE, 0.92f + 0.08f * hash(x * 13 + y, 8)), 0.97f);
        }
        // and the string of it that reaches for the held block, thin in the middle
        int m = (int) (len / px);
        for (int i = 0; i <= m; i++) {
            float k = m == 0 ? 0f : i / (float) m, thick = (0.055f + 0.10f * (float) Math.pow(Math.abs(k - 0.4f) * 1.8f, 1.5)) * in * (0.85f + 0.15f * hash(i + step * 3, 4)) / Math.max(1f, len * 0.8f);
            if (k > in) break;
            Vector3f at = new Vector3f(from).add(new Vector3f(way).mul(i * px + 0.03f));
            float snap = px * 0.5f;
            thick = Math.max(snap, Math.round(thick / snap) * snap);
            dot(blend, at, thick, GLUE, 0.97f);
        }
    }

    /** A small flat box, drawn as its front and four thin sides. */
    private static void box(Vector3f c, Vector3f u, Vector3f w, Vector3f n, float half, float high, int rgb, float a) {
        Vector3f[] top = new Vector3f[4], foot = new Vector3f[4];
        for (int k = 0; k < 4; k++) {
            Vector3f p = new Vector3f(c).add(new Vector3f(u).mul(k == 0 || k == 3 ? -half : half)).add(new Vector3f(w).mul(k < 2 ? -half : half));
            foot[k] = p;
            top[k] = new Vector3f(p).add(new Vector3f(n).mul(high));
        }
        quad(blend, top[0], top[1], top[2], top[3], rgb, a);
        for (int k = 0; k < 4; k++) quad(blend, foot[k], foot[(k + 1) % 4], top[(k + 1) % 4], top[k], mix(0, rgb, 0.85f), a);
    }

    /** It stuck: a star of short strokes flies out from the joint, and the seam shines and narrows away. */
    private static void stuck(Minecraft mc, UltraClient.Stuck s) {
        float age = UltraClient.now() - s.since();
        if (age > 70f) return;
        Vector3f n = s.side().step(), c = rel(Vec3.atCenterOf(s.pos())).sub(new Vector3f(n).mul(0.5f));
        float seam = smooth((age - 1f) / 2f) * (1f - 0.78f * smooth((age - 5f) / 8f)) * (1f - smooth((age - 50f) / 20f)); // a thin line of it stays a while
        if (seam > 0f) {
            float h = 0.075f * seam, g = 0.512f;
            boolean x = s.side().getAxis() == Direction.Axis.X, y = s.side().getAxis() == Direction.Axis.Y, z = s.side().getAxis() == Direction.Axis.Z;
            AABB slab = new AABB(-(x ? h : g), -(y ? h : g), -(z ? h : g), x ? h : g, y ? h : g, z ? h : g);
            Matrix4f m = new Matrix4f().translation(c);
            for (Direction d : Direction.values()) {
                face(blend, m, slab, d, SEAM, 0.98f);
                face(light, m, slab.inflate(0.035), d, SEAM, 0.25f * seam);
            }
        }
        float k = (age - 0.5f) / 6f;
        if (k <= 0f || k >= 1f) return;
        float ease = 1f - (1f - k) * (1f - k), len = 0.46f * smooth(k * 4f) * (1f - smooth((k - 0.45f) / 0.55f)), thick = 0.10f * (1f - 0.45f * k);
        c.add(new Vector3f(toward).mul(0.72f));
        for (int i = 0; i < 7; i++) {
            float an = i * Mth.TWO_PI / 7f + 0.25f + 0.3f * hash(i, 77), r = 0.22f + 0.40f * ease;
            Vector3f out = new Vector3f(right).mul(Mth.cos(an)).add(new Vector3f(up).mul(Mth.sin(an))), over = new Vector3f(right).mul(-Mth.sin(an)).add(new Vector3f(up).mul(Mth.cos(an)));
            for (int part = 0; part < 2; part++) { // a stroke with its corners taken off
                float cut = part == 0 ? 0f : thick * 0.45f, wide = part == 0 ? thick * 0.55f : thick;
                Vector3f a = new Vector3f(c).add(new Vector3f(out).mul(r + cut)), b = new Vector3f(c).add(new Vector3f(out).mul(r + Math.max(cut, len - cut))), o = new Vector3f(over).mul(wide);
                quad(blend, new Vector3f(a).sub(o), new Vector3f(b).sub(o), new Vector3f(b).add(o), new Vector3f(a).add(o), SPARK, 1f);
            }
        }
    }
}
