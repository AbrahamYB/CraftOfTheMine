package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.ultrahand.Ultrahand;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Animals (and boats, carts, items) and Ultrahand: they are washed in the same orange and green as the blocks, and one that is held is drawn where the
 * hand has it. The wash is the entity's own shape, taken down as it is drawn a second time, in one flat colour, and laid on once: where a leg goes into
 * a body, or wool lies over skin, only what is in front is coloured.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
final class UltraMobs {
    private UltraMobs() {}

    private static final int MOST = 24;
    private static final double AROUND = 20;

    /** One piece to draw: the corners (x, y, z, u, v) of everything with one texture and one colour. */
    private static final class Piece implements VertexConsumer {
        final RenderType type;
        final int rgb;
        final float alpha;
        float[] at = new float[2048];
        int n, texture;

        Piece(RenderType type, int rgb, float alpha) {
            this.type = type;
            this.rgb = rgb;
            this.alpha = alpha;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n + 5 > at.length) at = java.util.Arrays.copyOf(at, at.length * 2);
            at[n] = x;
            at[n + 1] = y;
            at[n + 2] = z;
            n += 5;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            if (n >= 5) {
                at[n - 2] = u;
                at[n - 1] = v;
            }
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    /** Everything with one texture and one colour goes to the graphics card once a frame, and is drawn from there twice. */
    private record Batch(int texture, int rgb, float alpha) {}

    private static final ByteBufferBuilder BYTES = new ByteBufferBuilder(1 << 16);
    private static final List<VertexBuffer> BUFFERS = new ArrayList<>();
    /** Parts of an entity that are light or shine laid over the whole of it, not its shape. */
    private static final Map<RenderType, Boolean> SHAPE = new java.util.WeakHashMap<>();
    private static final List<Piece> PIECES = new ArrayList<>();
    /** Kinds of entity another mod draws in a way that cannot be taken down: they simply have no wash. */
    private static final Set<EntityType<?>> LEAVE = new HashSet<>();

    /** Takes down what is to be washed this frame. */
    static void collect(Minecraft mc, UltraClient.Act mine, Vec3 cam, float pt) {
        PIECES.clear();
        if (mine != null && mine.phase != Ultrahand.PULL) {
            float in = Mth.clamp((UltraClient.now() - mine.started) / 3f, 0f, 1f) * 0.42f;
            var near = new ArrayList<>(mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(AROUND), e -> Ultrahand.movable(e) && !e.isInvisible() && !isHeld(e) && seen(mc, e, cam)));
            near.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
            for (Entity e : near.subList(0, Math.min(MOST, near.size()))) take(mc, e, cam, pt, e == mine.prey ? UltraWorld.GREEN : UltraWorld.ORANGE, e == mine.prey ? in * 1.35f : in);
        }
        for (var a : UltraClient.ACTS.values()) if (a.prey != null && a.phase == Ultrahand.HOLD) take(mc, a.prey, cam, pt, UltraWorld.GREEN, 0.5f);
    }

    private static boolean seen(Minecraft mc, Entity e, Vec3 cam) {
        return mc.getEntityRenderDispatcher().shouldRender(e, mc.levelRenderer.getFrustum(), cam.x, cam.y, cam.z);
    }

    private static boolean shape(RenderType t) {
        return SHAPE.computeIfAbsent(t, type -> {
            String name = type.toString();
            return type.format() == DefaultVertexFormat.NEW_ENTITY && type.mode() == VertexFormat.Mode.QUADS && !name.contains("energy_swirl") && !name.contains("eyes") && !name.contains("glint") && !name.contains("shadow");
        });
    }

    private static boolean isHeld(Entity e) {
        for (var a : UltraClient.ACTS.values()) if (a.prey == e && a.phase == Ultrahand.HOLD) return true;
        return false;
    }

    private static void take(Minecraft mc, Entity e, Vec3 cam, float pt, int rgb, float alpha) {
        if (LEAVE.contains(e.getType())) return;
        Map<RenderType, Piece> got = new LinkedHashMap<>();
        MultiBufferSource source = type -> got.computeIfAbsent(type, t -> new Piece(t, rgb, alpha));
        var draw = mc.getEntityRenderDispatcher();
        draw.setRenderShadow(false);
        try {
            Vec3 at = e.getPosition(pt).subtract(cam);
            draw.getRenderer(e).getClass(); // no renderer: nothing to wash
            draw.render(e, at.x, at.y, at.z, Mth.rotLerp(pt, e.yRotO, e.getYRot()), pt, new PoseStack(), source, LightTexture.FULL_BRIGHT);
        } catch (RuntimeException ex) {
            LEAVE.add(e.getType());
            BotwClimb.LOGGER.warn("Ultrahand leaves {} without its colour: {}", e.getType(), ex.toString());
            return;
        } finally {
            draw.setRenderShadow(true);
        }
        for (Piece p : got.values()) if (p.n > 0 && shape(p.type)) PIECES.add(p);
    }

    /** Which texture each piece has. Asks the render types, which changes the drawing state: before that is set up. */
    static void prepare() {
        for (Piece p : PIECES) {
            p.type.setupRenderState();
            p.texture = RenderSystem.getShaderTexture(0);
            p.type.clearRenderState();
        }
    }

    /**
     * Draws the washes, with UltraWorld's drawing state (blended, moved a hair to the front). First only their depth, so the nearest surface is known; then
     * their colour, a hair further to the front, each point taking the first that comes and no other: nothing inside shows, and nothing is coloured twice.
     */
    static void draw() {
        if (PIECES.isEmpty()) return;
        Map<Batch, List<Piece>> batches = new LinkedHashMap<>();
        for (Piece p : PIECES) batches.computeIfAbsent(new Batch(p.texture, p.rgb, p.alpha), k -> new ArrayList<>()).add(p);
        var view = RenderSystem.getModelViewMatrix();
        var projection = RenderSystem.getProjectionMatrix();
        RenderSystem.setShader(GameRenderer::getRendertypeOutlineShader); // the texture only says where there is something: the colour is flat
        var shader = RenderSystem.getShader();
        List<Batch> drawn = new ArrayList<>();
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(false, false, false, false);
        for (var each : batches.entrySet()) {
            var b = new BufferBuilder(BYTES, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            int r = each.getKey().rgb >> 16 & 255, g = each.getKey().rgb >> 8 & 255, l = each.getKey().rgb & 255;
            for (Piece p : each.getValue()) for (int i = 0; i + 5 <= p.n - p.n % 20; i += 5) b.addVertex(p.at[i], p.at[i + 1], p.at[i + 2]).setUv(p.at[i + 3], p.at[i + 4]).setColor(r, g, l, 255);
            var mesh = b.build();
            if (mesh == null) continue;
            if (BUFFERS.size() == drawn.size()) BUFFERS.add(new VertexBuffer(VertexBuffer.Usage.DYNAMIC));
            VertexBuffer to = BUFFERS.get(drawn.size());
            to.bind();
            to.upload(mesh);
            drawn.add(each.getKey());
            RenderSystem.setShaderTexture(0, each.getKey().texture);
            to.drawWithShader(view, projection, shader);
        }
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthFunc(513); // nearer, not as near
        RenderSystem.polygonOffset(-1f, -8f);
        for (int i = 0; i < drawn.size(); i++) {
            Batch k = drawn.get(i);
            RenderSystem.setShaderTexture(0, k.texture);
            RenderSystem.setShaderColor(1f, 1f, 1f, k.alpha);
            BUFFERS.get(i).bind();
            BUFFERS.get(i).drawWithShader(view, projection, shader);
        }
        VertexBuffer.unbind();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.depthFunc(515);
        RenderSystem.depthMask(false);
        RenderSystem.polygonOffset(-1f, -4f);
        PIECES.clear();
    }

    /** What is held is where the hand has it, not where the last packet about it said. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        for (var a : UltraClient.ACTS.values()) {
            if (a.prey == null || a.phase != Ultrahand.HOLD || a.at == null || a.prey.isRemoved()) continue;
            Entity e = a.prey;
            double down = e.getBbHeight() / 2;
            e.setPos(a.at.x, a.at.y - down, a.at.z);
            e.xo = e.xOld = a.atO.x;
            e.yo = e.yOld = a.atO.y - down;
            e.zo = e.zOld = a.atO.z;
            e.setDeltaMovement(Vec3.ZERO);
            if (e instanceof net.minecraft.world.entity.LivingEntity l && !(e instanceof net.minecraft.world.entity.monster.Shulker)) { // the body as the server has it: carried about, vanilla would take it for walking or for standing by turns
                l.yBodyRot = l.getYRot();
                if (e instanceof net.minecraft.world.entity.Mob m) m.yHeadRot = Mth.rotateIfNecessary(m.yHeadRot, m.yBodyRot, m.getMaxHeadYRot());
            }
        }
    }

    @SubscribeEvent
    public static void onDraw(RenderLivingEvent.Pre<?, ?> event) {
        if (UltraClient.ACTS.isEmpty()) return;
        for (var a : UltraClient.ACTS.values()) {
            if (a.prey != event.getEntity() || a.phase != Ultrahand.HOLD || a.at == null) continue;
            float half = event.getEntity().getBbHeight() / 2;
            var ps = event.getPoseStack(); // its own again once this entity is drawn
            ps.translate(0f, half, 0f);
            ps.mulPose(a.turn(event.getPartialTick()));
            ps.translate(0f, -half, 0f);
        }
    }
}
