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
 * Everything Ultrahand puts in the world. Movable blocks are orange with a bright rim, the one aimed at or held green; the
 * ground is red with lines that wander over it ({@link UltraField}); a grab draws rings of pixels in onto the block; a braid of light, blue at the hand
 * and green far from it, holds it over a green patch where it would come down; glue reaches for the block it would stick to; and a splash, a green
 * bubble and a ring of glue show that it stuck.
 * <p>
 * The held block itself goes through the game's buffers, so it is lit like the world. All light is flat colour, drawn after the finished
 * level straight to the screen, so a shader pack leaves its colours alone (as with the ribbons of an Ascend).
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class UltraWorld {
    private UltraWorld() {}

    /** Measured in the game itself, with the effect on and off over the same ground. */
    static final int ORANGE = 0xD27A0A, ORANGE_RIM = 0xFF9F0C, GREEN = 0x04B06A, GREEN_RIM = 0x12F584, MINT = 0x82D0A4, CORE = 0xEBFFF8, CYAN = 0x14F0F0, CYAN_CORE = 0xA3FCF9, LIME = 0x05FA4B,
            GLUE = 0x86FC7E, POINT = 0xFFB948, SPARK = 0xF6FEB8, BALL = 0x00FD9A, SEAM = 0x2FB87C, SEAM_RIM = 0xE8F884;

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

    private static final ByteBufferBuilder BLEND = new ByteBufferBuilder(1 << 18), LIGHT = new ByteBufferBuilder(1 << 18), LINES = new ByteBufferBuilder(1 << 17), OVER = new ByteBufferBuilder(1 << 15);
    /** Blended colour, and light that is added. Coordinates are relative to the camera. */
    private static BufferBuilder blend, light, lines, over;
    /** How much of the colour on the world there is: it comes and goes with the hand. */
    private static float field, fieldAt;
    private static Vec3 cam;
    private static Vector3f right, up, toward;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || UltraClient.ACTS.isEmpty() && UltraClient.LOOSE.isEmpty() && UltraClient.STUCK.isEmpty() && UltraChosen.SHOWN.isEmpty() && field <= 0f) {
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
        lines = new BufferBuilder(LINES, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        over = new BufferBuilder(OVER, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float pt = ClientCompat.partialTick(false);
        UltraClient.Act mine = UltraClient.mine();
        float now = UltraClient.now(), gone = Mth.clamp(now - fieldAt, 0f, 5f);
        fieldAt = now;
        field = Mth.clamp(field + (mine != null && mine.phase != Ultrahand.PULL ? gone / 4f : -gone / 4f), 0f, 1f);
        if (field > 0f) {
            UltraField.paint(now);
            tints(mc, mine);
        }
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
        UltraField.draw(mc, cam, smooth(field), pt);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        flush(blend);
        if (UltraField.thing() != null) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, UltraField.thing());
            flush(lines);
        }
        UltraMobs.draw();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        flush(light);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        flush(over); // seen through what is before it
        RenderSystem.enableDepthTest();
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

    /** Soft light round a point. */
    private static void glow(BufferBuilder b, Vector3f at, float r, int rgb, float a) {
        for (int ring = 0; ring < 3; ring++) for (int i = 0; i < 20; i++) {
            float r0 = r * ring / 3f, r1 = r * (ring + 1) / 3f, a0 = a * fallOff(ring / 3f), a1 = a * fallOff((ring + 1) / 3f);
            for (int k = 0; k < 4; k++) {
                float an = Mth.TWO_PI * (i + (k == 1 || k == 2 ? 1 : 0)) / 20f, d = k < 2 ? r0 : r1;
                v(b, at.x + (right.x * Mth.cos(an) + up.x * Mth.sin(an)) * d, at.y + (right.y * Mth.cos(an) + up.y * Mth.sin(an)) * d, at.z + (right.z * Mth.cos(an) + up.z * Mth.sin(an)) * d, rgb, k < 2 ? a0 : a1);
            }
        }
    }

    /** Soft light along a line, the same distance all round it. */
    private static void halo(BufferBuilder b, Vector3f from, Vector3f to, float r, int rgb, float a) {
        Vector3f eye = new Vector3f(from).add(to).mul(-0.5f).normalize(), along = new Vector3f(to).sub(from);
        along.sub(new Vector3f(eye).mul(along.dot(eye)));
        if (along.lengthSquared() < 1e-6f) along.set(up);
        along.normalize();
        Vector3f side = new Vector3f(along).cross(eye);
        int half = 8, n = half * 2 + 2; // round one end, along, round the other
        for (int ring = 0; ring < 5; ring++) for (int i = 0; i < n; i++) {
            float k0 = ring / 5f, k1 = (ring + 1) / 5f;
            for (int k = 0; k < 4; k++) {
                int c = (i + (k == 1 || k == 2 ? 1 : 0)) % n;
                boolean far = c <= half;
                float an = Mth.PI * (far ? c / (float) half : 1f + (c - half - 1) / (float) half), d = r * (k < 2 ? k0 : k1);
                Vector3f p = new Vector3f(far ? to : from).add(new Vector3f(side).mul(Mth.cos(an) * d)).add(new Vector3f(along).mul(Mth.sin(an) * d));
                v(b, p.x, p.y, p.z, rgb, a * fallOff(Math.max(0f, ((k < 2 ? k0 : k1) - 0.4f) / 0.6f)));
            }
        }
    }

    private static float fallOff(float k) {
        return (1f - k) * (1f - k);
    }

    static int mix(int a, int b, float k) {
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
        for (var e : UltraChosen.SHOWN.entrySet()) {
            Vec3 at = Vec3.atCenterOf(e.getKey());
            block(mc, ps, buffers, e.getValue().state, at.subtract(c), at, new Quaternionf(), e.getValue().round(pt));
        }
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
        return a.phase == Ultrahand.HOLD ? a == UltraClient.mine() ? 1f : smooth(a.age() / 5f) : // one's own was round already as it was aimed at
                 1f - smooth(a.age() / (Ultrahand.PULL_TICKS - 1.5f));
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
        float in = smooth(field) * 0.60f;
        BlockPos target = a == null ? null : a.target;
        for (BlockPos p : movable) if (!p.equals(target) && !UltraChosen.SHOWN.containsKey(p) && Ultrahand.movable(mc.level.getBlockState(p), mc.level, p)) tint(mc, p, ORANGE, in);
        if (target != null && !UltraChosen.SHOWN.containsKey(target)) tint(mc, target, GREEN, in * 1.1f);
        float pt = ClientCompat.partialTick(false);
        for (var e : UltraChosen.SHOWN.entrySet()) { // green while it is aimed at, then orange again if it was
            float k = e.getValue().round(pt), much = e.getValue().state.is(Ultrahand.GLOWS) ? 1f : k;
            cover(mc, e.getValue().state, new Matrix4f().translation(rel(Vec3.atLowerCornerOf(e.getKey()))), k, mix(ORANGE, GREEN, k), mix(ORANGE_RIM, GREEN_RIM, k), in * 1.06f * much, smooth(field) * much, true);
        }
    }

    /** The colour on a round block, and the bright line round it. {@code m}: where its lowest corner is. */
    private static void cover(Minecraft mc, BlockState s, Matrix4f m, float round, int rgb, int rim, float a, float line, boolean stands) {
        AABB whole = UltraShape.box(mc, s, BlockPos.ZERO);
        var all = UltraShape.boxes(mc, s, BlockPos.ZERO);
        for (AABB box : all) {
            UltraShape.shell(box.inflate(0.004), whole.inflate(0.004), round, (p0, p1, p2, p3, n) -> {
                Vector3f q = m.transformPosition(new Vector3f(p0)), out = m.transformDirection(new Vector3f(n));
                if (out.dot(q) < 0f) quad(blend, q, m.transformPosition(new Vector3f(p1)), m.transformPosition(new Vector3f(p2)), m.transformPosition(new Vector3f(p3)), mix(0, rgb, 0.86f + 0.14f * out.y), a);
            });
            UltraShape.outline(box.inflate(0.004), all, whole.inflate(0.004), round, m, stands, (p, outP, q, outQ) ->
                    quad(blend, p, q, new Vector3f(outQ).mul((float) RIM).add(q), new Vector3f(outP).mul((float) RIM).add(p), rim, line));
        }
    }

    /** A bright rim round the outline of a box: its far sides, a little larger, seen past its edges. */
    private static void rim(double x0, double y0, double z0, double x1, double y1, double z1, int rgb, float a) {
        double g = RIM;
        x0 -= g;
        y0 -= g;
        z0 -= g;
        x1 += g;
        y1 += g;
        z1 += g;
        double x = x0 + x1 > 0 ? x1 : x0, y = y0 + y1 > 0 ? y1 : y0, z = z0 + z1 > 0 ? z1 : z0;
        for (int k = 0; k < 4; k++) v(blend, x, k < 2 ? y0 : y1, k == 1 || k == 2 ? z1 : z0, rgb, a);
        for (int k = 0; k < 4; k++) v(blend, k == 1 || k == 2 ? x1 : x0, y, k < 2 ? z0 : z1, rgb, a);
        for (int k = 0; k < 4; k++) v(blend, k == 1 || k == 2 ? x1 : x0, k < 2 ? y0 : y1, z, rgb, a);
    }

    private static final double RIM = 0.03;

    /** The colour on a block of the world: on each side that can be seen. The block under it stays as the world draws it, corners and all. */
    private static void tint(Minecraft mc, BlockPos p, int rgb, float alpha) {
        BlockState s = mc.level.getBlockState(p);
        BlockPos half = Ultrahand.half(s);
        if (half != null && rgb == ORANGE && half.getX() + half.getY() + half.getZ() < 0 && mc.level.getBlockState(p.offset(half)).is(s.getBlock())) return; // its other half has both
        var shape = s.getShape(mc.level, p);
        if (shape.isEmpty()) return;
        AABB box = UltraShape.box(mc, s, p).inflate(0.002);
        boolean full = net.minecraft.world.level.block.Block.isShapeFullBlock(shape), green = rgb == GREEN;
        double x = p.getX() - cam.x, y = p.getY() - cam.y, z = p.getZ() - cam.z;
        for (Direction d : Direction.values()) {
            Direction.Axis axis = d.getAxis();
            double plane = (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(axis) : box.min(axis)) + axis.choose(x, y, z);
            if (plane * d.getAxisDirection().getStep() > 0) continue; // it looks away
            BlockPos n = p.relative(d);
            if (full && mc.level.getBlockState(n).isSolidRender(mc.level, n)) continue;
            if (!green) for (int k = 0; k < 4; k++) { // the lines that wander over it
                boolean i = k == 1 || k == 2, j = k > 1;
                double lx = axis == Direction.Axis.X ? plane - x : i ? box.maxX : box.minX, ly = axis == Direction.Axis.Y ? plane - y : (axis == Direction.Axis.X ? i : j) ? box.maxY : box.minY, lz = axis == Direction.Axis.Z ? plane - z : j ? box.maxZ : box.minZ;
                double wx = p.getX() + lx, wy = p.getY() + ly, wz = p.getZ() + lz;
                lines.addVertex((float) (lx + x), (float) (ly + y), (float) (lz + z)).setUv((float) ((axis == Direction.Axis.X ? wy : wx) / 16 + 0.37), (float) ((axis == Direction.Axis.Z ? wy : wz) / 16 + 0.11)).setColor(255, 255, 255, (int) (255 * Mth.clamp(alpha * 1.2f, 0f, 1f)));
            }
            float shade = d == Direction.DOWN ? 0.7f : d == Direction.UP ? 1f : axis == Direction.Axis.Z ? 0.92f : 0.82f;
            Direction.Axis i = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X, j = axis == Direction.Axis.Y ? Direction.Axis.Z : Direction.Axis.Y;
            slice(axis, plane, box.min(i) + i.choose(x, y, z), box.max(i) + i.choose(x, y, z), box.min(j) + j.choose(x, y, z), box.max(j) + j.choose(x, y, z), mix(0, rgb, shade), alpha);
        }
        rim(box.minX + x, box.minY + y, box.minZ + z, box.maxX + x, box.maxY + y, box.maxZ + z, green ? GREEN_RIM : ORANGE_RIM, Math.min(1f, alpha * 1.6f));
    }

    private static void slice(Direction.Axis axis, double plane, double i0, double i1, double j0, double j1, int rgb, float a) {
        for (int k = 0; k < 4; k++) {
            double i = k == 1 || k == 2 ? i1 : i0, j = k < 2 ? j0 : j1;
            switch (axis) {
                case X -> v(blend, plane, j, i, rgb, a);
                case Y -> v(blend, i, plane, j, rgb, a);
                case Z -> v(blend, i, j, plane, rgb, a);
            }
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
            if (a.phase == Ultrahand.HOLD && a.at != null) beam(a, hand, new Vector3f(hand).normalize().add(new Vector3f(up).mul(0.12f)).normalize(), pt, age); // straight away from the eye: the turns round the arm stay behind the hand
        }
        if (l != null) {
            Matrix4f shift = new Matrix4f().translation((float) (l.camera().x - cam.x), (float) (l.camera().y - cam.y), (float) (l.camera().z - cam.z));
            float out = a.phase == Ultrahand.PULL ? 1f - smooth(age / 5f) : smooth((UltraClient.now() - a.started) / 3f), held = a.phase == Ultrahand.AIM ? 0f : smooth(age / 3f);
            arm(new Matrix4f(shift).mul(l.arm()), new Matrix4f(shift).mul(l.hand()), l.slim(), out, held);
            air(new Matrix4f(shift).mul(l.hand()), l.slim(), out, held);
            Vector3f hand = new Matrix4f(shift).mul(l.hand()).transformPosition(new Vector3f(l.slim() ? -0.5f / 16f : -1f / 16f, 6f / 16f, 0f));
            if (held < 1f) {
                for (Matrix4f m : new Matrix4f[] {l.legR(), l.legL()}) lit(new Matrix4f(shift).mul(m), -2, 0, 2, 6, hand, out * (1f - held) * 0.4f);
                for (Matrix4f m : new Matrix4f[] {l.shinR(), l.shinL()}) lit(new Matrix4f(shift).mul(m), -2, 0, 2, 6, hand, out * (1f - held) * 0.4f);
                lit(new Matrix4f(shift).mul(l.body()), -4, 0, 4, 12, hand, out * (1f - held) * 0.4f);
            }
            if (a.phase == Ultrahand.HOLD && a.at != null) {
                beam(a, hand, new Matrix4f(shift).mul(l.hand()).transformDirection(new Vector3f(0f, 1f, 0f)).normalize(), pt, age);
            }
        }
        if (a.at == null) return;
        Vec3 at = a.at(pt);
        float let = a.phase == Ultrahand.PULL ? 1f - smooth((age - 1.5f) / 3f) : 1f; // let go to stick it: orange like the others, then itself again
        if (a.block != null && let > 0f) {
            Matrix4f m = new Matrix4f().translation(rel(at)).rotate(a.turn(pt)).translate(-0.5f, -0.5f, -0.5f);
            boolean on = a.phase == Ultrahand.HOLD;
            cover(mc, a.block, m, round(a), on ? GREEN : ORANGE, on ? GREEN_RIM : ORANGE_RIM, 0.62f * let, let, false);
        }
        if (a.phase == Ultrahand.HOLD) {
            under(mc, a, at, smooth((age - 6f) / 4f));
            burst(rel(at), l == null ? null : hand(l), age);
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
                int base = speck < 0.4f ? 0x159A8E : speck < 0.75f ? 0x1FCDC4 : CYAN, line = mix(CYAN, CYAN_CORE, pulse * 1.6f - 0.5f);
                if (row >= 5) { // the forearm
                    float white = noise(c * 0.45f + side * 3.1f + t * 0.03f, 6) + noise(row * 0.4f - t * 0.05f, 7) * 0.8f;
                    int hot = speck < 0.16f ? 0x2F7F68 : white > 0.3f ? 0xB4F2D2 : white > -0.2f ? 0x82D0A4 : 0x4DB28A;
                    base = mix(hot, base, held);
                    line = mix(hot, line, held);
                } else { // calmer while it only looks
                    base = mix(mix(base, 0x2F8F74, 0.6f), base, held);
                    line = mix(mix(line, MINT, 0.7f), line, held);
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
                if (on || row >= 5) quad(light, q[0], q[1], q[2], q[3], mix(MINT, CYAN, held), out * Mth.lerp(held, 0.10f, 0.22f) * pulse);
            }
        }
        // the end of the fist
        Vector3f[] q = new Vector3f[4];
        float[][] end = {{x0 - e, -2f - e}, {x0 + w + e, -2f - e}, {x0 + w + e, 2f + e}, {x0 - e, 2f + e}};
        for (int k = 0; k < 4; k++) q[k] = lower.transformPosition(new Vector3f(end[k][0] / 16f, 6.36f / 16f, end[k][1] / 16f));
        quad(blend, q[0], q[1], q[2], q[3], mix(0xB4F5D2, CYAN_CORE, held), out);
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

    /** The light that clings to the forearm and the hand: brightest on them, gone a hand's breadth away. */
    private static void air(Matrix4f lower, boolean slim, float out, float held) {
        float x0 = slim ? -2f : -3f;
        int w = slim ? 3 : 4;
        Vector3f elbow = lower.transformPosition(new Vector3f((x0 + w / 2f) / 16f, -3f / 16f, 0f)), fist = lower.transformPosition(new Vector3f((x0 + w / 2f) / 16f, 4.6f / 16f, 0f));
        halo(blend, elbow, fist, 0.32f, mix(0x6FEFC8, CYAN, held), 0.60f * out);
        halo(light, elbow, fist, 0.27f, mix(0x2E8F78, 0x0A8C9C, held), 0.45f * out);
    }

    /** The hand's light on a box of the body (model pixels), fading with the distance from the hand. */
    private static void lit(Matrix4f m, float x0, float y0, float x1, float y1, Vector3f hand, float a) {
        float e = 0.3f;
        Vector3f mid = m.transformPosition(new Vector3f((x0 + x1) / 32f, (y0 + y1) / 32f, 0f));
        for (int side = 0; side < 4; side++) for (int row = 0; row < 3; row++) for (int c = 0; c < 2; c++) for (int k = 0; k < 4; k++) {
            if (m.transformDirection(new Vector3f(side == 1 ? 1f : side == 3 ? -1f : 0f, 0f, side == 0 ? 1f : side == 2 ? -1f : 0f)).dot(mid) > -0.12f * mid.length()) continue; // seen from behind or from the edge it would be a line beside the body
            float u = (c + (k == 0 || k == 3 ? 0 : 1)) / 2f, y = Mth.lerp((row + (k < 2 ? 0 : 1)) / 3f, y0, y1), lo = x0 - e, hi = x1 + e, z = 2f + e;
            Vector3f at = m.transformPosition((switch (side) {
                case 0 -> new Vector3f(Mth.lerp(u, lo, hi), y, z);
                case 1 -> new Vector3f(hi, y, Mth.lerp(u, z, -z));
                case 2 -> new Vector3f(Mth.lerp(u, hi, lo), y, -z);
                default -> new Vector3f(lo, y, Mth.lerp(u, -z, z));
            }).div(16f));
            float near = Math.max(0f, 1f - at.distance(hand) / 1.55f);
            v(light, at.x, at.y, at.z, 0x50C896, a * near * near * 0.95f);
        }
    }

    /** The way the hand of this player is, from the camera. */
    private static Vector3f hand(UltraPose.Limbs l) {
        Matrix4f shift = new Matrix4f().translation((float) (l.camera().x - cam.x), (float) (l.camera().y - cam.y), (float) (l.camera().z - cam.z));
        return shift.mul(l.hand()).transformPosition(new Vector3f(l.slim() ? -0.5f / 16f : -1f / 16f, 6f / 16f, 0f));
    }

    /** The green patch under what is held, on whatever is there: where it would come down. */
    private static void under(Minecraft mc, UltraClient.Act a, Vec3 at, float in) {
        if (in <= 0f) return;
        AABB box = a.block == null ? new AABB(0, 0, 0, a.prey.getBbWidth(), a.prey.getBbHeight(), a.prey.getBbWidth()) : UltraShape.box(mc, a.block, BlockPos.containing(at));
        double wx = box.getXsize() / 2, wz = box.getZsize() / 2, low = at.y - (a.block == null ? box.getYsize() / 2 : 0.5) + 0.05, mx = at.x + (a.block == null ? 0 : (box.minX + box.maxX) / 2 - 0.5), mz = at.z + (a.block == null ? 0 : (box.minZ + box.maxZ) / 2 - 0.5);
        var turned = a.turn(1f).transform(new Vector3f(1f, 0f, 0f));
        if (Math.abs(turned.x) < 0.5f) {
            double w = wx;
            wx = wz;
            wz = w;
        }
        double step = 1 / 16.0;
        int i0 = (int) Math.round((mx - wx) / step), i1 = (int) Math.round((mx + wx) / step), j0 = (int) Math.round((mz - wz) / step), j1 = (int) Math.round((mz + wz) / step);
        var tops = new java.util.HashMap<Long, Double>();
        var p = new BlockPos.MutableBlockPos();
        for (int j = j0; j < j1; j++) {
            int off = Math.min(j - j0, j1 - 1 - j), cut = off == 0 ? 3 : off == 1 ? 2 : off == 2 ? 1 : 0; // round corners
            for (int i = i0 + cut; i < i1 - cut; ) {
                int bx = Math.floorDiv(i, 16), bz = Math.floorDiv(j, 16), end = Math.min(i1 - cut, (bx + 1) * 16);
                double top = tops.computeIfAbsent(BlockPos.asLong(bx, 0, bz), k -> {
                    for (int y = Mth.floor(low); y > low - 24; y--) {
                        var shape = mc.level.getBlockState(p.set(bx, y, bz)).getCollisionShape(mc.level, p);
                        if (!shape.isEmpty() && y + shape.max(Direction.Axis.Y) <= low + 0.1) return y + shape.max(Direction.Axis.Y);
                    }
                    return Double.NaN;
                });
                if (!Double.isNaN(top)) {
                    float y = (float) (top + 0.012 - cam.y);
                    for (int k = 0; k < 4; k++) v(blend, (k == 1 || k == 2 ? end : i) * step - cam.x, y, (k > 1 ? j + 1 : j) * step - cam.z, 0x9AF07C, 0.62f * in);
                }
                i = end;
            }
        }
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

    /**
     * The grab: a pale ring opens round the hand in a flash of green, great strokes of blue green close in from far out, both become one green ring,
     * and that draws together on the block while splinters fly off. {@code hand} null: seen with their own eyes, from behind it.
     */
    private static void burst(Vector3f at, Vector3f hand, float age) {
        if (age < 1f || age > 14f) return;
        Vector3f front = new Vector3f(at).add(new Vector3f(toward).mul(0.75f)), c = hand == null ? front : new Vector3f(hand).lerp(front, 0.35f + 0.65f * smooth((age - 5f) / 4.5f));
        float shut = smooth((age - 7.2f) / 3.4f), gone = 1f - smooth((age - 10f) / 3f), salt = (int) (age / 1.5f);
        // the flash
        float flash = smooth((age - 1.6f) / 1.2f) * (1f - smooth((age - 4f) / 4.5f));
        glow(blend, c, 3.6f, 0x3CE682, 0.80f * flash);
        glow(blend, c, 1.6f, 0xBEFFD2, 0.85f * flash);
        glow(light, c, 2.4f, 0x008C3C, 0.5f * flash);
        // the ring from the hand
        float open = 1f - (1f - Mth.clamp((age - 1f) / 6f, 0f, 1f)) * (1f - Mth.clamp((age - 1f) / 6f, 0f, 1f)), r = Mth.lerp(shut, Mth.lerp(open, 0.4f, 1.75f), 0.6f), young = 1f - smooth((age - 3f) / 4f);
        for (BufferBuilder b : new BufferBuilder[] {blend, light}) {
            float s = (b == light ? 0.4f : 1f) * gone;
            loop(b, c, r, r * 0.9f, 0.06f, 41 + (int) salt, 0f, 1f, 0.075f, mix(LIME, 0xDCFFE1, young), 0.95f * s);
            loop(b, c, r * 1.09f, r * 0.99f, 0.09f, 51 + (int) salt, 0.05f, 0.95f, 0.085f, mix(0x21FB32, 0x46F078, young), 0.9f * s);
        }
        // the strokes from far out
        if (age > 2.4f) {
            float in = Mth.clamp((age - 2.4f) / 4.8f, 0f, 1f), far = Mth.lerp(shut, Mth.lerp(1f - (1f - in) * (1f - in), 5.4f, 1.9f), 0.62f), a = smooth((age - 2.4f) * 1.5f) * gone;
            int rgb = mix(mix(0x5CFFC4, 0x46FA8F, in), 0x10FB1C, smooth((age - 6f) / 2.5f)), pale = mix(0xAAFFEE, 0x5CFD9A, smooth((age - 6f) / 3f));
            float px = Mth.lerp(in, 0.12f, 0.075f);
            for (int k = 0; k < 11; k++) { // like the strokes of a dry brush
                float own = hash(k, 61), rr = far * (0.90f + 0.030f * k), start = -0.12f + 0.52f * hash(k, 62), len = Mth.lerp(shut, 0.12f + 0.20f * own, 0.75f);
                for (BufferBuilder b : new BufferBuilder[] {blend, light}) loop(b, c, rr, rr * 0.94f, 0.05f + 0.07f * shut, 71 + k * 5 + (int) salt, start, start + len, px * (0.7f + 0.6f * own), k % 3 == 1 ? pale : rgb, a * (b == light ? 0.4f : 0.95f));
            }
        }
        // the splinters
        float t = age - 3f;
        if (t > 0f) for (int i = 0; i < 30; i++) {
            float life = 5f + 5f * hash(i, 31), k = t / life;
            if (k >= 1f) continue;
            float an = Mth.TWO_PI * hash(i, 32), d = 1.1f + (1.4f + 2.4f * hash(i, 33)) * (1f - (1f - k) * (1f - k)), half = 0.10f * (1f - k) + 0.03f;
            Vector3f out = new Vector3f(right).mul(Mth.cos(an)).add(new Vector3f(up).mul(Mth.sin(an))), side = new Vector3f(right).mul(-Mth.sin(an)).add(new Vector3f(up).mul(Mth.cos(an))).mul(0.022f), p = new Vector3f(c).add(new Vector3f(out).mul(d));
            out.mul(half);
            quad(blend, new Vector3f(p).sub(out).sub(side), new Vector3f(p).add(out).sub(side), new Vector3f(p).add(out).add(side), new Vector3f(p).sub(out).add(side), i % 5 == 0 ? CYAN : 0x3CFF46, 1f - k * k);
        }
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
            float ph = s * Mth.TWO_PI / STRANDS + hash(s, 2) * 0.8f, own = hash(s, 7), dir = s % 2 == 0 ? 1f : -1f, wide = s < 3 ? Mth.lerp(own, 0.045f, 0.070f) : s == 3 ? 0.036f : 0.03f;
            float part = s < 4 ? 0f : (s - 4) * 0.24f + 0.04f * Mth.sin(t * 0.05f + s), share = s < 4 ? 1f : 0.3f; // where a shard starts, and how long it is
            for (int i = 0; i <= n; i++) {
                float k = ks[i], air = Math.max(0f, k), turnBy = ph + dir * (air * (3.4f + own) + (k < 0f ? k * 5f : 0f) + t * (0.10f + 0.05f * own));
                float loose = smooth(air * len / 0.7f), hook = smooth((k - 0.8f) / 0.2f); // tight round the arm, wider in the air
                float spread = Mth.lerp(loose, 0.16f, 0.10f + 0.13f * (float) Math.pow(Math.sin(Math.PI * Math.min(1f, air * 0.85f + 0.02f)), 0.7)), cos = Mth.cos(turnBy), sin = Mth.sin(turnBy);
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
            for (int i = 0; i < n && ks[i] < grown; i++) column(s, i, at, side, off, half, qs[i + 1], whole[i + 1], s >= 3, wide, smooth((ks[i] - 0.04f) / 0.34f) * smooth((len - 2.2f) / 2f));
        }
    }

    /** One column of a strand, a pixel long: its body, the light side of a broad one, and a soft edge. {@code green}: how far it has turned from the hand's blue. */
    private static void column(int s, int i, Vector3f[] at, Vector3f[] side, float[] off, float[] half, float q, float whole, boolean white, float wide, float green) {
        int j = i + 1;
        float w = (half[i] + half[j]) * 0.5f, mid = (off[i] + off[j]) * 0.5f;
        if (w < 0.012f || q > 0.5f && hash(j * 13 + s, 97) > whole * 1.15f) return;
        int body = mix(CYAN, LIME, green), pale = mix(CYAN_CORE, 0xAAFFF3, green), rgb = white ? pale : body;
        int cells = Math.max(1, Math.round(2f * w / PIXEL)), first = Math.round(mid / PIXEL - cells * 0.5f); // on the grid all strands share
        float lo = first * PIXEL, hi = lo + cells * PIXEL, fade = q > 0.5f ? 1f : whole;
        float a0 = Mth.lerp(q, -half[i], lo - off[i]), a1 = Mth.lerp(q, half[i], hi - off[i]), b0 = Mth.lerp(q, -half[j], lo - off[j]), b1 = Mth.lerp(q, half[j], hi - off[j]);
        boolean broad = !white && wide >= 0.055f && cells > 1;
        if (q < 0.5f) {
            across(blend, at[i], at[j], side[i], side[j], a0, a1, b0, b1, rgb, 0.90f * fade, 0.90f * fade);
            if (broad) across(blend, at[i], at[j], side[i], side[j], Mth.lerp(0.62f, a1, a0), Mth.lerp(0.9f, a1, a0), Mth.lerp(0.62f, b1, b0), Mth.lerp(0.9f, b1, b0), pale, 0.75f * fade, 0.75f * fade);
        } else for (int c = 0; c < cells; c++) { // each square has its own shade
            float k0 = c / (float) cells, k1 = (c + 1f) / cells;
            int tone = mix(0, broad && c == 0 ? mix(body, pale, 0.8f) : rgb, 1f - (white ? 0.12f : 0.24f) * q * hash(j * 7 + s * 31 + first + c, 95));
            across(blend, at[i], at[j], side[i], side[j], Mth.lerp(k0, a0, a1), Mth.lerp(k1, a0, a1), Mth.lerp(k0, b0, b1), Mth.lerp(k1, b0, b1), tone, 0.84f, 0.84f);
        }
        float halo = 0.022f + wide * 0.35f;
        int soft = mix(0x00B4DC, 0x00E632, green);
        across(light, at[i], at[j], side[i], side[j], a0 - halo, a0, b0 - halo, b0, soft, 0f, 0.45f * fade);
        across(light, at[i], at[j], side[i], side[j], a1 + halo, a1, b1 + halo, b1, soft, 0f, 0.45f * fade);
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

    /** The middle of what is held, which for a door or a bed is not the middle of its block. */
    private static Vec3 middle(UltraClient.Act a, float pt) {
        Vec3 at = a.at(pt);
        if (a.block == null) return at;
        Vec3 c = UltraShape.box(Minecraft.getInstance(), a.block, BlockPos.ZERO).getCenter();
        Vector3f off = a.turn(pt).transform(new Vector3f((float) c.x - 0.5f, (float) c.y - 0.5f, (float) c.z - 0.5f));
        return at.add(off.x, off.y, off.z);
    }

    /** How far its outside is from its middle, on the way to {@code from}. */
    private static float reach(UltraClient.Act a, float pt, Vec3 from) {
        AABB box = a.block == null ? new AABB(0, 0, 0, a.prey == null ? 1 : a.prey.getBbWidth(), a.prey == null ? 1 : a.prey.getBbHeight(), a.prey == null ? 1 : a.prey.getBbWidth()) : UltraShape.box(Minecraft.getInstance(), a.block, BlockPos.ZERO);
        Vec3 d = from.subtract(middle(a, pt));
        if (d.lengthSqr() < 1e-6) return 0f;
        Vector3f w = d.normalize().toVector3f();
        if (a.block != null) a.turn(pt).conjugate(new Quaternionf()).transform(w);
        float x = (float) box.getXsize() / 2f / Math.max(1e-3f, Math.abs(w.x)), y = (float) box.getYsize() / 2f / Math.max(1e-3f, Math.abs(w.y)), z = (float) box.getZsize() / 2f / Math.max(1e-3f, Math.abs(w.z));
        return Math.min(x, Math.min(y, z));
    }

    private static void glue(UltraClient.Act a, float pt) {
        Direction d = a.side;
        Vec3 foot = Vec3.atCenterOf(a.glue).subtract(Vec3.atLowerCornerOf(d.getNormal()).scale(0.49));
        Vector3f from = rel(foot), to = rel(middle(a, pt)), n = d.step();
        Vector3f way = new Vector3f(to).sub(from);
        float len = Math.max(0f, way.length() - reach(a, pt, foot)), t = UltraClient.now(), in = smooth((t - a.glueSince) / 3f), px = 0.0625f;
        if (a.phase == Ultrahand.PULL) in *= 1f - smooth((a.age() - 6f) / 3f);
        if (in <= 0f) return;
        way.normalize();
        neck(from, new Vector3f(from).add(new Vector3f(way).mul(len + 0.05f)), n, len, in, t);
        // two points of light where they would meet, and a dotted line from one to the other, seen through both
        Vector3f here = new Vector3f(to).sub(new Vector3f(way).mul(Math.max(0f, new Vector3f(to).distance(from) - len - 0.08f))), there = new Vector3f(from).add(new Vector3f(n).mul(0.06f)), line = new Vector3f(here).sub(there);
        float whole = line.length();
        line.div(Math.max(0.01f, whole));
        Vector3f across = new Vector3f(line).cross(new Vector3f(there).normalize()), bend = new Vector3f(there).add(new Vector3f(n).mul(whole * BEND));
        if (across.lengthSquared() > 1e-4f) {
            across.normalize().mul(0.016f);
            for (float dash = (t * 0.02f) % 0.2f - 0.2f; dash < whole; dash += 0.2f) {
                float d0 = Math.max(0f, dash), d1 = Math.min(whole, dash + 0.11f);
                if (d1 <= d0) continue;
                Vector3f p = curve(there, bend, here, d0 / whole), q = curve(there, bend, here, d1 / whole);
                quad(over, new Vector3f(p).sub(across), new Vector3f(q).sub(across), new Vector3f(q).add(across), new Vector3f(p).add(across), mix(POINT, 0xFFE279, 0.5f + 0.5f * Mth.sin(dash * 9f)), 0.95f * in);
            }
        }
        for (Vector3f p : new Vector3f[] {here, there}) {
            glow(over, p, 0.17f, POINT, 0.95f * in);
            halo(over, p, p, 0.055f, 0xFFFDE6, in);
        }
    }

    /** How far straight up from its foot the glue starts, before it bends toward what is held. */
    private static final float BEND = 0.35f;

    private static Vector3f curve(Vector3f a, Vector3f b, Vector3f c, float k) {
        float v = 1f - k;
        return new Vector3f(a).mul(v * v).add(new Vector3f(b).mul(2f * v * k)).add(new Vector3f(c).mul(k * k));
    }

    /**
     * The glue between the two: a puddle on the block, from which a skin of it is drawn up to what is held. The skin is clear, only its edges
     * are green; toward the puddle it fills. Farther off it is thinner, and then only the puddle is left.
     */
    private static void neck(Vector3f from, Vector3f to, Vector3f n, float len, float in, float t) {
        float torn = smooth((len - 1.35f) / 0.5f), tall = Mth.lerp(torn, len + 0.05f, 0.10f), thin = Mth.lerp(smooth(len / 1.3f), 0.17f, 0.065f) * (1f - torn), foot = Mth.lerp(smooth(len / 1.6f), 0.42f, 0.28f) * in, head = Math.min(0.30f, thin + 0.10f) * (1f - torn);
        Vector3f u = Math.abs(n.y) > 0.5f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
        int round = 28, rows = 6 + Math.max(4, Math.round(tall / 0.05f));
        Vector3f bend = new Vector3f(from).add(new Vector3f(n).mul(tall * BEND)), end = torn > 0f ? new Vector3f(to).lerp(new Vector3f(from).add(new Vector3f(n).mul(tall)), torn) : to;
        Vector3f[][] at = new Vector3f[rows + 1][round], away = new Vector3f[rows + 1][round];
        float[] high = new float[rows + 1];
        for (int row = 0; row <= rows; row++) {
            float h = row < 6 ? tall * 0.22f * row * row / 36f : tall * Mth.lerp((row - 6f) / (rows - 6f), 0.22f, 1f), k = h / tall; // close together where it curves
            high[row] = h;
            Vector3f c = curve(from, bend, end, k);
            for (int i = 0; i < round; i++) {
                float an = Mth.TWO_PI * i / round, edge = foot * (1f + 0.22f * Mth.sin(2f * an + 0.7f) * 0.6f + 0.13f * Mth.sin(3f * an + 2.1f + t * 0.05f) + 0.06f * Mth.sin(5f * an - t * 0.07f));
                float base = (float) Math.exp(-h / (0.05f + foot * 0.28f)), top = (float) Math.exp(-(tall - h) / 0.11f) * (1f - torn);
                float r = row == rows && torn > 0.99f ? 0f : thin + (edge - thin) * base + (head - thin) * top * (1f - base);
                Vector3f out = new Vector3f(u).mul(Mth.cos(an)).add(new Vector3f(w).mul(Mth.sin(an)));
                at[row][i] = new Vector3f(out).mul(r).add(c);
                away[row][i] = out;
            }
        }
        for (int row = 0; row < rows; row++) for (int i = 0; i < round; i++) {
            int j = (i + 1) % round;
            Vector3f a = at[row][i], b = at[row][j], c = at[row + 1][j], d = at[row + 1][i];
            Vector3f face = new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a));
            if (face.lengthSquared() < 1e-12f) face.set(n);
            face.normalize();
            if (face.dot(away[row][i]) < 0f) face.negate();
            float seen = -face.dot(new Vector3f(a).normalize());
            if (seen < -0.05f) continue; // its far side
            float h = (high[row] + high[row + 1]) / 2f, fill = 1f - smooth((h - 0.07f) / (0.12f + 0.20f * Math.min(1f, tall))), rim = smooth((0.80f - seen) / 0.40f), much = Math.max(0.14f, Math.max(fill * 0.93f, rim * 0.95f));
            quad(blend, a, b, c, d, mix(mix(0x5CCB6A, GLUE, Math.max(fill, rim)), 0xC4FFB4, rim * (1f - fill) * 0.35f), much * in);
        }
    }


    /** It stuck: glue splashes out, a green bubble swells at the joint and is gone, and a ring of glue stays round it for a while. */
    private static void stuck(Minecraft mc, UltraClient.Stuck s) {
        float age = UltraClient.now() - s.since();
        if (age > 70f) return;
        Vector3f n = s.side().step(), c = rel(Vec3.atCenterOf(s.pos())).sub(new Vector3f(n).mul(0.5f));
        float px = 0.0625f, ring = smooth((age - 3f) / 2f) * (1f - smooth((age - 58f) / 12f));
        if (ring > 0f) {
            Direction.Axis ax = s.side().getAxis();
            Vector3f u = ax == Direction.Axis.Y ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
            for (int side = 0; side < 4; side++) for (int i = -10; i < 10; i++) { // a bead of it along each edge of the joint, in half pixels, the same all round at the corners
                float free = Mth.clamp((9 - Math.abs(i + 0.5f)) / 3f, 0f, 1f), out = 0.5f + px * (1.5f + 0.5f * Math.round(2.4f * free * noise((i + side * 20) * 0.22f, 88))), high = px * (1.5f + 0.5f * Math.round(2f * free * noise((i + side * 20) * 0.26f, 89))) * ring;
                Vector3f along = side % 2 == 0 ? u : w, away = new Vector3f(side % 2 == 0 ? w : u).mul(side < 2 ? 1f : -1f);
                Vector3f p = new Vector3f(c).add(new Vector3f(along).mul((i + 0.5f) * px)).add(new Vector3f(away).mul(Mth.lerp(ring, 0.5f, out)));
                Vector3f a = new Vector3f(along).mul(px * 0.5f), h = new Vector3f(n).mul(high), rim = new Vector3f(n).mul(px * 0.6f), in = new Vector3f(away).mul(Mth.lerp(ring, 0f, out - 0.5f));
                quad(blend, new Vector3f(p).sub(a).sub(h), new Vector3f(p).add(a).sub(h), new Vector3f(p).add(a).add(h), new Vector3f(p).sub(a).add(h), SEAM, 0.96f * ring);
                for (int e = -1; e < 2; e += 2) {
                    Vector3f top = new Vector3f(p).add(new Vector3f(h).mul(e)), lip = new Vector3f(top).add(new Vector3f(rim).mul(e));
                    quad(blend, new Vector3f(top).sub(a), new Vector3f(top).add(a), new Vector3f(lip).add(a), new Vector3f(lip).sub(a), SEAM_RIM, ring);
                    quad(blend, new Vector3f(lip).sub(a), new Vector3f(lip).add(a), new Vector3f(lip).add(a).sub(in), new Vector3f(lip).sub(a).sub(in), mix(SEAM, SEAM_RIM, 0.45f), ring);
                }
            }
        }
        if (age > 9f) return;
        Vector3f front = new Vector3f(c).add(new Vector3f(toward).mul(0.72f));
        // its light on everything round it
        float shine = smooth(age / 1.2f) * (1f - smooth((age - 2f) / 6f));
        glow(blend, front, 2.4f, 0x00E678, 0.75f * shine);
        glow(light, front, 1.6f, 0x00823C, 0.5f * shine);
        // the splash: long drops of pale glue, and green splinters farther out
        float k = age / 5.5f;
        if (k < 1f) for (int i = 0; i < 18; i++) {
            boolean drop = i < 9;
            float an = (drop ? i * Mth.TWO_PI / 9f : (i - 9) * Mth.TWO_PI / 9f + 0.35f) + 0.5f * hash(i, 77), ease = 1f - (1f - k) * (1f - k), r = (drop ? 0.30f + 0.62f * ease : 0.62f + 0.85f * ease) * (0.8f + 0.4f * hash(i, 78));
            float len = (drop ? 0.24f + 0.18f * hash(i, 79) : 0.12f) * (1f - 0.6f * k), thick = (drop ? 0.055f : 0.028f) * (1f - k * k);
            Vector3f out = new Vector3f(right).mul(Mth.cos(an)).add(new Vector3f(up).mul(Mth.sin(an))), over = new Vector3f(right).mul(-Mth.sin(an)).add(new Vector3f(up).mul(Mth.cos(an)));
            for (int part = 0; part < 3; part++) { // thick in the middle, in steps
                float a0 = len * (part == 0 ? 0.25f : part == 1 ? 0.1f : 0f), wide = thick * (part == 0 ? 1f : part == 1 ? 0.66f : 0.33f);
                Vector3f a = new Vector3f(front).add(new Vector3f(out).mul(r - len / 2 + a0)), b = new Vector3f(front).add(new Vector3f(out).mul(r + len / 2 - a0)), o = new Vector3f(over).mul(wide);
                quad(blend, new Vector3f(a).sub(o), new Vector3f(b).sub(o), new Vector3f(b).add(o), new Vector3f(a).add(o), drop ? SPARK : 0x3CF53C, 1f);
            }
        }
        // the bubble, in pixels, in front of whatever block is there
        front.add(new Vector3f(toward).mul(0.3f));
        float r = 0.60f * smooth((age - 0.4f) / 0.8f) * (1f - 0.55f * smooth((age - 1.6f) / 3f)) * (1f - smooth((age - 4.6f) / 1.2f));
        if (r < 0.05f) return;
        int cells = (int) (r * 1.4f / px) + 2;
        for (int x = -cells; x <= cells; x++) for (int y = -cells; y <= cells; y++) {
            float an = (float) Math.atan2(y, x), rr = r * (1f + 0.16f * Mth.cos(2f * an) + 0.07f * Mth.sin(3f * an + 0.8f + age * 0.5f)), d = Mth.sqrt(x * x + y * y) * px;
            if (d > rr) continue;
            float hx = x * px + rr * 0.32f, hy = y * px - rr * 0.22f;
            boolean edge = d > rr - px * 1.05f, shiny = hx * hx * 0.5f + hy * hy < rr * rr * 0.018f;
            dot(blend, new Vector3f(front).add(new Vector3f(right).mul(x * px)).add(new Vector3f(up).mul(y * px)).add(new Vector3f(toward).mul(0.02f)), px * 0.5f, edge ? 0xFDFEC4 : shiny ? 0xF0FFFA : mix(BALL, 0x50FFC8, y * px / rr * 0.5f), 1f);
        }
    }
}
