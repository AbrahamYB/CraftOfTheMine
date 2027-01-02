package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.client.PlayerJoints;
import com.botwclimb.client.ascend.TotkCloth;
import com.botwclimb.ultrahand.Ultrahand;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/** The body of a player using Ultrahand (a wide stance, the glowing arm held out, then up at what it holds), and where its limbs ended up for the effects. */
public final class UltraPose {
    private UltraPose() {}

    /** The last few ticks of a pose after it ends: {the phase it was in, when it ended, the hand's direction}. */
    private static final Map<Integer, float[]> LEFT = new HashMap<>();
    private static final java.util.Set<PlayerModel<?>> POSED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** Where the glowing arm points while something is held: {xRot, yRot}. */
    private static final Map<Integer, float[]> POINT = new HashMap<>();

    /** Not the doll in the inventory, which its screen turns. */
    private static boolean inWorld(float pt) {
        return pt <= 1.001f && !(net.minecraft.client.Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen);
    }

    /** Each user's body and cape: {how far the body was off the view when they began, how much of the cape is cloth a tick ago, and now, when they began, how high they were}. */
    private static final Map<Integer, float[]> WORN = new HashMap<>();

    static {
        TotkCloth.SOURCES.add(new TotkCloth.Source() {
            @Override
            public boolean has(int player) {
                return WORN.containsKey(player);
            }

            @Override
            public TotkCloth.Move move(AbstractClientPlayer p, float pt) {
                return cape(p, pt, WORN.get(p.getId()));
            }

            @Override
            public TotkCloth.Hang hang() {
                return HANG;
            }
        });
    }

    /** They look about all the time, and that is a turn of the body: the cape swings after it a little, as one board, and under the turned shoulders its hem hangs straight behind the legs. */
    private static final TotkCloth.Hang HANG = new TotkCloth.Hang(0.85f, 0.2f, 0.08f, 0.15f, 1f, 0.8f, 0.25f);

    /** What moves the cape of a player using Ultrahand: their turning, their rising and falling, and the air as they walk or fly. */
    private static TotkCloth.Move cape(AbstractClientPlayer p, float pt, float[] worn) {
        float yaw = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD, sin = Mth.sin(yaw), cos = Mth.cos(yaw);
        double dx = p.getX() - p.xo, dz = p.getZ() - p.zo;
        float ahead = (float) (dz * cos - dx * sin), right = (float) (-dx * cos - dz * sin);
        return new TotkCloth.Move(-1L - (long) worn[3], UltraClient.now(), -yaw, (float) (Mth.lerp(pt, p.yo, p.getY()) - worn[4]), Float.NaN, false, false, new float[3], false,
                0.4f * air(right), air(ahead), false, smooth(Mth.lerp(pt, worn[1], worn[2])));
    }

    /** The air past the cape (pixels a tick) at a speed over the ground (blocks a tick): never so much that it stands straight out. */
    private static float air(float speed) {
        return Math.abs(speed) < 0.003f ? 0f : 3.6f * (float) Math.tanh(speed * 9f / 3.6f);
    }

    @EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
    static final class Events {
        @SubscribeEvent
        static void tick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) WORN.clear();
            if (mc.level == null || mc.isPaused()) return;
            for (int id : UltraClient.ACTS.keySet()) if (!WORN.containsKey(id) && mc.level.getEntity(id) instanceof AbstractClientPlayer p) begin(p);
            WORN.entrySet().removeIf(e -> {
                float[] w = e.getValue();
                w[1] = w[2];
                w[2] = Mth.clamp(w[2] + (UltraClient.ACTS.containsKey(e.getKey()) ? 0.125f : -0.1f), 0f, 1f);
                return w[1] <= 0f && w[2] <= 0f || mc.level.getEntity(e.getKey()) == null;
            });
        }

        /** The body is turned to the view here, before anything of the player is placed: vanilla turns it its own way every tick, toward where they walk. */
        @SubscribeEvent
        static void turn(RenderPlayerEvent.Pre event) {
            UltraClient.Act a = UltraClient.ACTS.get(event.getEntity().getId());
            if (a == null || !inWorld(event.getPartialTick()) || !(event.getEntity() instanceof AbstractClientPlayer p)) return;
            float[] w = WORN.containsKey(p.getId()) ? WORN.get(p.getId()) : begin(p);
            UltraClient.face(p, w[0] * (1f - smooth((UltraClient.now() - a.started) / 4f)));
        }

        private static float[] begin(AbstractClientPlayer p) {
            float[] w = {Mth.wrapDegrees(p.yBodyRot - p.yHeadRot), 0f, 0f, UltraClient.now(), (float) p.getY()};
            WORN.put(p.getId(), w);
            return w;
        }
    }

    static void leave(int player, UltraClient.Act a) {
        LEFT.put(player, new float[] {a.phase, UltraClient.now()});
    }

    // right arm x, z, elbow; left arm x, z, elbow; right leg x, z, knee; left leg x, z, knee; body turn, body lean
    private static final float[] AIM = {-0.12f, 0.88f, -0.12f, 0.30f, -0.85f, -1.75f, -0.14f, 0.50f, 0.14f, -0.42f, -0.40f, 0.75f, -0.34f, 0.10f};
    private static final float[] HOLD = {0f, 0f, 0f, 0.42f, -0.72f, -0.60f, -0.12f, 0.17f, 0.16f, 0.10f, -0.16f, 0.12f, 0.10f, 0.04f};

    private static float smooth(float x) {
        x = Mth.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    /** Called when the model has been posed by vanilla (and by our climbing and gliding). */
    public static void pose(PlayerModel<?> m, AbstractClientPlayer p, float pt) {
        if (POSED.remove(m)) PlayerJoints.straighten(m);
        UltraClient.Act a = UltraClient.ACTS.get(p.getId());
        float in, up;
        if (a != null) {
            in = smooth((UltraClient.now() - a.started) / 4f);
            up = a.phase == Ultrahand.AIM ? 0f : a.phase == Ultrahand.HOLD ? smooth(a.age() / 3f) : 1f - smooth(a.age() / 5f);
            if (a.phase == Ultrahand.PULL) in *= 1f - smooth(a.age() / 6f);
        } else {
            float[] l = LEFT.get(p.getId());
            if (l == null) return;
            in = l[0] == Ultrahand.PULL ? 0f : 1f - smooth((UltraClient.now() - l[1]) / 5f);
            up = l[0] >= Ultrahand.HOLD ? 1f : 0f;
            if (in <= 0f) {
                LEFT.remove(p.getId());
                return;
            }
        }
        if (in <= 0f) return;
        POSED.add(m);
        float legs = in * (1f - Math.min(1f, p.walkAnimation.speed(pt) * 2.5f)) * (p.onGround() ? 1f : 0.4f); // walking keeps its steps
        float[] v = new float[AIM.length];
        for (int i = 0; i < v.length; i++) v[i] = Mth.lerp(up, AIM[i], HOLD[i]);
        float sway = (float) Math.sin(UltraClient.now() * 0.12f) * 0.03f;
        float[] point = a == null || a.at == null ? POINT.getOrDefault(p.getId(), new float[] {-1.9f, 0f}) : point(p, a, pt);
        POINT.put(p.getId(), point);
        m.body.yRot = Mth.lerp(in, m.body.yRot, v[12]);
        m.body.xRot = Mth.lerp(in, m.body.xRot, v[13]);
        float sin = Mth.sin(m.body.yRot), cos = Mth.cos(m.body.yRot);
        m.rightArm.z += sin * 5f * in; // the shoulders turn with the chest
        m.leftArm.z -= sin * 5f * in;
        m.rightArm.x = Mth.lerp(in, m.rightArm.x, -cos * 5f);
        m.leftArm.x = Mth.lerp(in, m.leftArm.x, cos * 5f);
        m.rightArm.xRot = Mth.lerp(in, m.rightArm.xRot, Mth.lerp(up, v[0] + sway, point[0]));
        m.rightArm.yRot = Mth.lerp(in, m.rightArm.yRot, point[1] * up);
        m.rightArm.zRot = Mth.lerp(in, m.rightArm.zRot, v[1] + sway);
        m.leftArm.xRot = Mth.lerp(in, m.leftArm.xRot, v[3] - sway);
        m.leftArm.yRot = Mth.lerp(in, m.leftArm.yRot, 0f);
        m.leftArm.zRot = Mth.lerp(in, m.leftArm.zRot, v[4]);
        m.rightLeg.xRot = Mth.lerp(legs, m.rightLeg.xRot, v[6]);
        m.rightLeg.zRot = Mth.lerp(legs, m.rightLeg.zRot, v[7]);
        m.rightLeg.yRot = Mth.lerp(legs, m.rightLeg.yRot, 0.15f);
        m.leftLeg.xRot = Mth.lerp(legs, m.leftLeg.xRot, v[9]);
        m.leftLeg.zRot = Mth.lerp(legs, m.leftLeg.zRot, v[10]);
        m.leftLeg.yRot = Mth.lerp(legs, m.leftLeg.yRot, -0.25f);
        bend(m.rightArm, v[2] * in);
        bend(m.leftArm, v[5] * in);
        bend(m.rightLeg, v[8] * legs);
        bend(m.leftLeg, v[11] * legs);
        PlayerJoints.sync(m);
        ClientCompat.syncOuterLayers(m);
    }

    private static void bend(ModelPart limb, float by) {
        ModelPart j = PlayerJoints.joint(limb);
        if (j != null) j.xRot = by;
    }

    /** The arm's turn that points it from the shoulder at the held block. */
    private static float[] point(AbstractClientPlayer p, UltraClient.Act a, float pt) {
        Vec3 to = a.at(pt).subtract(p.getPosition(pt).add(0, 1.4, 0));
        double flat = Math.sqrt(to.x * to.x + to.z * to.z);
        float yaw = (float) Mth.wrapDegrees(Math.toDegrees(Math.atan2(-to.x, to.z)) - Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot)) * Mth.DEG_TO_RAD;
        return new float[] {-Mth.clamp(Mth.HALF_PI + 0.62f + (float) Math.atan2(to.y, Math.max(0.2, flat)), 1f, 2.95f), // higher than straight at it: the hand is over the head
                Mth.clamp(yaw, -0.9f, 0.9f)};
    }

    /** Where the limbs of a player were when they were last drawn, relative to the camera: right arm, its lower half, chest, right leg, its lower half, left leg, its lower half. */
    record Limbs(Matrix4f arm, Matrix4f hand, Matrix4f body, Matrix4f legR, Matrix4f shinR, Matrix4f legL, Matrix4f shinL, boolean slim, Vec3 camera) {}

    static final Map<Integer, Limbs> LIMBS = new HashMap<>();

    static final class Catch extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Catch(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack ps, MultiBufferSource buffer, int light, AbstractClientPlayer p, float swing, float swingAmount, float pt, float age, float yaw, float pitch) {
            if (!UltraClient.ACTS.containsKey(p.getId()) || !inWorld(pt)) return;
            var m = getParentModel();
            LIMBS.put(p.getId(), new Limbs(at(ps, m.rightArm, false), at(ps, m.rightArm, true), at(ps, m.body, false), at(ps, m.rightLeg, false), at(ps, m.rightLeg, true),
                    at(ps, m.leftLeg, false), at(ps, m.leftLeg, true), p.getSkin().model().name().equals("SLIM"), ClientCompat.cameraPos()));
        }

        private static Matrix4f at(PoseStack ps, ModelPart limb, boolean lower) {
            ps.pushPose();
            limb.translateAndRotate(ps);
            if (lower && PlayerJoints.joint(limb) != null) PlayerJoints.joint(limb).translateAndRotate(ps);
            Matrix4f out = new Matrix4f(ps.last().pose());
            ps.popPose();
            return out;
        }
    }
}
