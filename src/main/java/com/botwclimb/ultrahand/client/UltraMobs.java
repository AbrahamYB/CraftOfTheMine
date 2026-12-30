package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.ultrahand.Ultrahand;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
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
 * hand has it, askew. The wash is the entity's own shape, taken down as it is drawn a second time, in one flat colour.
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

    private static final ByteBufferBuilder BYTES = new ByteBufferBuilder(1 << 16);
    private static final List<Piece> PIECES = new ArrayList<>();
    /** Kinds of entity another mod draws in a way that cannot be taken down: they simply have no wash. */
    private static final Set<EntityType<?>> LEAVE = new HashSet<>();

    /** Takes down what is to be washed this frame. */
    static void collect(Minecraft mc, UltraClient.Act mine, Vec3 cam, float pt) {
        PIECES.clear();
        if (mine != null && mine.phase != Ultrahand.PULL) {
            float in = Mth.clamp((UltraClient.now() - mine.started) / 3f, 0f, 1f) * 0.42f;
            var near = new ArrayList<>(mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(AROUND), e -> Ultrahand.movable(e) && !e.isInvisible() && !isHeld(e)));
            near.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
            for (Entity e : near.subList(0, Math.min(MOST, near.size()))) take(mc, e, cam, pt, e == mine.prey ? UltraWorld.GREEN : UltraWorld.ORANGE, e == mine.prey ? in * 1.35f : in);
        }
        for (var a : UltraClient.ACTS.values()) if (a.prey != null && a.phase == Ultrahand.HOLD) take(mc, a.prey, cam, pt, UltraWorld.GREEN, 0.5f);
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
        for (Piece p : got.values()) if (p.n > 0 && p.type.format() == DefaultVertexFormat.NEW_ENTITY && p.type.mode() == VertexFormat.Mode.QUADS) PIECES.add(p);
    }

    /** Which texture each piece has. Asks the render types, which changes the drawing state: before that is set up. */
    static void prepare() {
        for (Piece p : PIECES) {
            p.type.setupRenderState();
            p.texture = RenderSystem.getShaderTexture(0);
            p.type.clearRenderState();
        }
    }

    /** Draws the washes, with UltraWorld's drawing state (blended, moved a hair to the front). */
    static void draw() {
        if (PIECES.isEmpty()) return;
        RenderSystem.setShader(GameRenderer::getRendertypeOutlineShader); // the texture only says where there is something: the colour is flat
        for (Piece p : PIECES) {
            var b = new BufferBuilder(BYTES, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int i = 0; i + 20 <= p.n; i += 20) for (int k = 0; k < 20; k += 5)
                b.addVertex(p.at[i + k], p.at[i + k + 1], p.at[i + k + 2]).setUv(p.at[i + k + 3], p.at[i + k + 4]).setColor(p.rgb >> 16 & 255, p.rgb >> 8 & 255, p.rgb & 255, 255);
            var mesh = b.build();
            if (mesh == null) continue;
            RenderSystem.setShaderTexture(0, p.texture);
            RenderSystem.setShaderColor(1f, 1f, 1f, p.alpha);
            BufferUploader.drawWithShader(mesh);
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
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
            ps.mulPose(UltraWorld.swayed(a, event.getPartialTick()));
            ps.translate(0f, -half, 0f);
        }
    }
}
