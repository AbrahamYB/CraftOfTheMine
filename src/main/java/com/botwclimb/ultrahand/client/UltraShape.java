package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.ultrahand.Ultrahand;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * How a block looks while Ultrahand has it: its own model with the corners and edges of its box crushed inward, so it is round there and nowhere
 * else. Only looks: the block, its state and its collision stay as they are.
 * <p>
 * The model is taken down once, as the game draws it (chests and beds too), cut finer near the edges, bent, and kept for as long as Ultrahand is
 * in use. A side of the box shorter than half a block is not rounded: a repeater or a dust line gets round corners on its plate, and what stands on it stays.
 */
final class UltraShape {
    private UltraShape() {}

    /** How far in from its edges a block is round, in blocks, and in how many steps. */
    static final float ROUND = 3f / 16f;
    private static final int STEPS = 3;

    // ---- the bend

    /** Moves a point of a block with this box to where it is when the block is round. {@code n}: the way its face looks, turned with it when the point is on the outside. */
    private static void bend(Vector3f p, Vector3f n, AABB box) {
        float ex = part(p.x, box.minX, box.maxX), ey = part(p.y, box.minY, box.maxY), ez = part(p.z, box.minZ, box.maxZ);
        float most = Math.max(Math.abs(ex), Math.max(Math.abs(ey), Math.abs(ez))), len = Mth.sqrt(ex * ex + ey * ey + ez * ez);
        if (most < 1e-4f || most > 1.03f || len - most < 1e-4f) return; // in the middle of a side, or sticking out of the box (a chest's latch)
        float k = ROUND * (most / len - 1f);
        p.add(ex * k, ey * k, ez * k);
        if (most > 0.97f && (n.x * ex + n.y * ey + n.z * ez) / len > 0.5f) n.set(ex / len, ey / len, ez / len);
    }

    /** Where a point is in the round margin along one axis: 0 further in, 1 (or -1) at the edge. */
    private static float part(float at, double min, double max) {
        if (max - min < 0.5) return 0f;
        float in = Mth.clamp(at, (float) min + ROUND, (float) max - ROUND);
        return (at - in) / ROUND;
    }

    /** The places from 0 to 1 between two corners where a face has to be cut so that it can bend. */
    private static float[] cuts(Vector3f from, Vector3f to, AABB box) {
        var at = new TreeSet<Float>();
        at.add(0f);
        at.add(1f);
        for (int axis = 0; axis < 3; axis++) {
            float a = from.get(axis), b = to.get(axis), min = (float) box.min(Direction.Axis.VALUES[axis]), max = (float) box.max(Direction.Axis.VALUES[axis]);
            if (Math.abs(b - a) < 1e-4f || max - min < 0.5f) continue;
            for (int s = 1; s <= STEPS; s++) for (float plane : new float[] {min + ROUND * s / STEPS, max - ROUND * s / STEPS}) {
                float k = (plane - a) / (b - a);
                if (k > 1e-3f && k < 0.999f) at.add(k);
            }
        }
        float[] out = new float[at.size()];
        int n = 0;
        for (float k : at) if (n == 0 || k - out[n - 1] > 1e-3f) out[n++] = k;
        return java.util.Arrays.copyOf(out, n);
    }

    // ---- a block's model, taken down and bent

    /** Everything a block draws with one render type. Per corner: place, colour, u, v, light, normal, bent place, bent normal. */
    private static final class Part implements VertexConsumer {
        private static final int SIZE = 16;
        float[] at = new float[SIZE * 256];
        int[] colour = new int[256], light = new int[256];
        int n;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n == colour.length) {
                at = java.util.Arrays.copyOf(at, at.length * 2);
                colour = java.util.Arrays.copyOf(colour, n * 2);
                light = java.util.Arrays.copyOf(light, n * 2);
            }
            at[n * SIZE] = x;
            at[n * SIZE + 1] = y;
            at[n * SIZE + 2] = z;
            colour[n] = -1;
            n++;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            colour[n - 1] = a << 24 | r << 16 | g << 8 | b;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            at[(n - 1) * SIZE + 3] = u;
            at[(n - 1) * SIZE + 4] = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            light[n - 1] = u & 0xFFFF | v << 16;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            at[(n - 1) * SIZE + 5] = x;
            at[(n - 1) * SIZE + 6] = y;
            at[(n - 1) * SIZE + 7] = z;
            return this;
        }

        private Vector3f place(int i) {
            return new Vector3f(at[i * SIZE], at[i * SIZE + 1], at[i * SIZE + 2]);
        }

        /** The same, cut fine enough and with the bent places filled in. */
        Part bent(AABB box) {
            Part out = new Part();
            for (int q = 0; q + 4 <= n; q += 4) {
                float[] us = cuts(place(q), place(q + 1), box), vs = cuts(place(q), place(q + 3), box);
                for (int i = 0; i + 1 < us.length; i++) for (int j = 0; j + 1 < vs.length; j++) {
                    out.corner(this, q, us[i], vs[j], box);
                    out.corner(this, q, us[i + 1], vs[j], box);
                    out.corner(this, q, us[i + 1], vs[j + 1], box);
                    out.corner(this, q, us[i], vs[j + 1], box);
                }
            }
            return out;
        }

        private void corner(Part of, int q, float u, float v, AABB box) {
            float[] w = {(1f - u) * (1f - v), u * (1f - v), u * v, (1f - u) * v}, sum = new float[8];
            for (int k = 0; k < 4; k++) for (int c = 0; c < 8; c++) sum[c] += w[k] * of.at[(q + k) * SIZE + c];
            addVertex(sum[0], sum[1], sum[2]);
            int i = n - 1;
            colour[i] = of.colour[q];
            light[i] = of.light[q];
            System.arraycopy(sum, 3, at, i * SIZE + 3, 5);
            Vector3f p = new Vector3f(sum[0], sum[1], sum[2]), normal = new Vector3f(sum[5], sum[6], sum[7]);
            bend(p, normal, box);
            float[] b = {p.x, p.y, p.z, normal.x, normal.y, normal.z};
            System.arraycopy(b, 0, at, i * SIZE + 8, 6);
        }

        void draw(VertexConsumer to, Matrix4f m, Matrix3f nm, float round, int lit) {
            Vector3f p = new Vector3f(), nn = new Vector3f();
            for (int i = 0, o = 0; i < n; i++, o += SIZE) {
                m.transformPosition(Mth.lerp(round, at[o], at[o + 8]), Mth.lerp(round, at[o + 1], at[o + 9]), Mth.lerp(round, at[o + 2], at[o + 10]), p);
                nm.transform(Mth.lerp(round, at[o + 5], at[o + 11]), Mth.lerp(round, at[o + 6], at[o + 12]), Mth.lerp(round, at[o + 7], at[o + 13]), nn).normalize();
                int own = light[i], l = Math.max(lit & 0xFFFF, own & 0xFFFF) | Math.max(lit >>> 16, own >>> 16) << 16; // what shines of itself goes on shining
                to.addVertex(p.x, p.y, p.z, colour[i], at[o + 3], at[o + 4], OverlayTexture.NO_OVERLAY, l, nn.x, nn.y, nn.z);
            }
        }
    }

    /** A block as it is drawn; {@code parts} null: it can only be drawn the game's own way. */
    private record Model(Map<RenderType, Part> parts) {}

    private static final Map<BlockState, Model> MODELS = new HashMap<>();

    /** Nothing is held any more: the next one is taken down afresh (the resource packs may have changed). */
    static void forget() {
        if (!MODELS.isEmpty()) MODELS.clear();
    }

    /** The whole of a block, both halves of a door or a tall plant, in the space of the half that is held. */
    static AABB box(Minecraft mc, BlockState s, BlockPos at) {
        var shape = s.getShape(mc.level, at);
        AABB box = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        BlockPos half = Ultrahand.half(s);
        if (half == null) return box;
        var other = Ultrahand.otherHalf(s).getShape(mc.level, at.offset(half));
        return box.minmax((other.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : other.bounds()).move(half));
    }

    private static Model take(Minecraft mc, BlockState s) {
        Map<RenderType, Part> got = new LinkedHashMap<>();
        MultiBufferSource source = type -> got.computeIfAbsent(type, t -> new Part());
        try {
            PoseStack ps = new PoseStack();
            mc.getBlockRenderer().renderSingleBlock(s, ps, source, 0, OverlayTexture.NO_OVERLAY);
            BlockPos half = Ultrahand.half(s);
            if (half != null && s.getRenderShape() == RenderShape.MODEL) { // a door, a tall plant; a bed is drawn whole
                ps.translate(half.getX(), half.getY(), half.getZ());
                mc.getBlockRenderer().renderSingleBlock(Ultrahand.otherHalf(s), ps, source, 0, OverlayTexture.NO_OVERLAY);
            }
        } catch (RuntimeException ex) {
            BotwClimb.LOGGER.warn("Ultrahand leaves {} as square as it is: {}", s, ex.toString());
            return new Model(null);
        }
        got.values().removeIf(p -> p.n == 0);
        for (var type : got.keySet()) if (type.mode() != VertexFormat.Mode.QUADS) return new Model(null);
        AABB box = box(mc, s, BlockPos.ZERO);
        if (s.getBlock() instanceof BedBlock) { // drawn where its item is, not where its halves are
            box = null;
            for (Part p : got.values()) for (int i = 0; i < p.n; i++) {
                AABB one = new AABB(p.at[i * Part.SIZE], p.at[i * Part.SIZE + 1], p.at[i * Part.SIZE + 2], p.at[i * Part.SIZE], p.at[i * Part.SIZE + 1], p.at[i * Part.SIZE + 2]);
                box = box == null ? one : box.minmax(one);
            }
        }
        for (var e : got.entrySet()) e.setValue(e.getValue().bent(box));
        return new Model(got);
    }

    /** Draws a block, {@code round} of the way (0 to 1) from its own shape to the round one. The pose is that of its lowest corner. False: it cannot be done, and nothing was drawn. */
    static boolean draw(Minecraft mc, BlockState s, PoseStack ps, MultiBufferSource buffers, float round, int light) {
        Model model = MODELS.get(s);
        if (model == null) MODELS.put(s, model = take(mc, s));
        if (model.parts == null) return false;
        for (var e : model.parts.entrySet()) e.getValue().draw(buffers.getBuffer(e.getKey()), ps.last().pose(), ps.last().normal(), round, light);
        return true;
    }

    // ---- the colour over it

    interface Face {
        void quad(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Vector3f normal);
    }

    /** The outside of a round block with this box, a piece at a time. */
    static void shell(AABB box, float round, Face to) {
        for (Direction d : Direction.values()) {
            Vector3f[] c = side(box, d);
            float[] us = cuts(c[0], c[1], box), vs = cuts(c[0], c[3], box);
            Vector3f[][] at = new Vector3f[us.length][vs.length], normal = new Vector3f[us.length][vs.length];
            for (int i = 0; i < us.length; i++) for (int j = 0; j < vs.length; j++) {
                Vector3f p = new Vector3f(c[0]).lerp(c[1], us[i]).add(new Vector3f(c[3]).sub(c[0]).mul(vs[j])), was = new Vector3f(p), n = d.step();
                bend(p, n, box);
                at[i][j] = was.lerp(p, round);
                normal[i][j] = n;
            }
            for (int i = 0; i + 1 < us.length; i++) for (int j = 0; j + 1 < vs.length; j++)
                to.quad(at[i][j], at[i + 1][j], at[i + 1][j + 1], at[i][j + 1], new Vector3f(normal[i][j]).add(normal[i + 1][j + 1]).normalize());
        }
    }

    private static Vector3f[] side(AABB b, Direction d) {
        List<Vector3f> out = new ArrayList<>(4);
        int a = d.getAxis().ordinal(), i = (a + 1) % 3, j = (a + 2) % 3;
        float[] lo = {(float) b.minX, (float) b.minY, (float) b.minZ}, hi = {(float) b.maxX, (float) b.maxY, (float) b.maxZ};
        for (int k = 0; k < 4; k++) {
            float[] p = new float[3];
            p[a] = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? hi[a] : lo[a];
            p[i] = k == 1 || k == 2 ? hi[i] : lo[i];
            p[j] = k > 1 ? hi[j] : lo[j];
            out.add(new Vector3f(p[0], p[1], p[2]));
        }
        return out.toArray(new Vector3f[0]);
    }
}
