package com.botwclimb.client.ascend;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ascend.RideClient;
import com.botwclimb.common.ascend.AscendRide;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The Tears of the Kingdom look of Ascend and Descend, after two screen recordings of its Ascend
 * travel (beat list and measurements: notes/totk-ride.md).
 * <p>
 * The beats: soft green sparks and a glow gather at the rider's feet (phase 1) while two big ribbons, each a bundle of thin
 * strands, grow into a double helix round them; a hard cut into a dark teal void with a soft column of light, drifting stars,
 * flame-like spikes (going up) or hanging drips (coming home) and the green double helix (drawn on the HUD so that the real
 * world and the move are hidden behind it); then a hard cut back to the world with, going
 * up, a pale haze, and a glow on the ground that throws curved green slashes and sparks. There are no rings or bubbles.
 * <p>
 * Clock: everything on the HUD runs on wall-clock ticks (50 ms), so it stays smooth however the game ticks fall.
 * The world layer uses game time, so that other players' rides can be watched too.
 */
public final class TotkRide {
    private static final ResourceLocation GLOW = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "textures/totk/glow.png"),
            STRAND = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "textures/totk/strand.png");
    /** Ticks into phase 2 at which the footage cuts from the world (ribbons) to the void; a Descend has no ribbons, it cuts as the sinking starts. */
    private static final float CUT_UP = AscendRide.FLOAT_TICKS, CUT_HOME = AscendRide.SINK_DELAY;
    /** Where the void ends, in blocks above the ground the rider arrives on: both ways it lasts until they are all but standing on it. */
    private static float land() {
        return kind == 1 ? AscendRide.HOME_SLOW : 0.6f; // coming home the rider is seen drifting down the last blocks in the world, still in the falling pose
    }

    // state of the rider's own ride, kept by sync()
    private static boolean voidOn, drawingHud;
    private static float voidClk, cutClk = -1e9f, phaseClk;
    private static int phase;
    private static long rideSince = -1;
    private static int kind;

    /** The rider's orientation in the void going up: upright, head up, facing away from the camera. No tilt, no turn, no shake. */
    private static Quaternionf diveRotation(float t) {
        return new Quaternionf().rotateZ((float) Math.PI); // upright: no tilt
    }

    /** Where the void's rider is on the screen and how big (pixels per block, as a share of the height). */
    private static final float RIDER_Y = 0.473f, RIDER_SIZE = 0.225f; // close: with the arms up they fill half the screen's height, their middle a little above the screen's

    /**
     * The rider's turn inside the void, kept on the wall clock: the game's own ticks and partial-tick fractions jump about
     * during the move, and a turn measured with them rattles. Starts from where the world's turn
     * had got to at the cut.
     */
    private static float voidAngle, voidAngleClk, voidAngleFor = Float.NaN;

    /**
     * The two lights on the void's rider, or null outside that drawing: both come from the side of the nearer ribbon of the spiral, which
     * turns round the rider (the same turn as the void's helix), so the lit side sweeps round them and the far side falls into shadow.
     */
    public static org.joml.Vector3f[] hudLight() {
        if (!drawingHud) return null;
        // two lamps, one per ribbon, each circling at its own speed and height: every face of the body (back, sides, the tops and fronts of
        // the raised arms, the kicking legs) catches them at its own moment, so the light moves over the body in patches instead of
        // switching the whole of it on and off
        float t = clk();
        float a0 = t * 0.11f, a1 = -t * 0.083f + 2.1f;
        org.joml.Vector3f d0 = new org.joml.Vector3f((float) Math.cos(a0), -0.2f - 0.6f * (float) Math.sin(t * 0.05f), (float) Math.sin(a0)).normalize();
        org.joml.Vector3f d1 = new org.joml.Vector3f((float) Math.cos(a1), 0.3f - 0.6f * (float) Math.sin(t * 0.037f + 1f), (float) Math.sin(a1)).normalize();
        return new org.joml.Vector3f[] {d0, d1};
    }

    /** True while the rider is being drawn into the void on the HUD (that draw goes through the player renderer, whose events must leave it alone). */
    /** The render type the ride's glowing geometry is drawn with. */
    public static RenderType glowType() {
        return glow();
    }

    /**
     * The glow's render type. Up to 1.21.1 the "eyes" type adds its light to the picture; from 1.21.2 it blends with alpha and the ride's
     * light came out thin and pale, so there it is the additive lightning type (no texture: see {@link #quad}, which feathers the edges).
     */
    //? if <1.21.2 {
    private static final boolean EYES = true;
    //?} else {
    /*private static final boolean EYES = false;
    *///?}

    /** A colour of light at the strength {@code a} (0..255) asks for: the "eyes" type (up to 1.21.1) adds its light whole and ignores alpha. */
    private static int lit(int c, int a) {
        return EYES ? c * Mth.clamp(a, 0, 255) / 255 : c;
    }

    private static RenderType glow() {
        //? if >=1.21.2 {
        /*return RenderType.lightning();
        *///?} else {
        return RenderType.eyes(GLOW);
        //?}
    }

    public static boolean drawingHud() {
        return drawingHud;
    }

    // ------------------------------------------------------------------------------------------------ the dive (going up)

    /** One sample per tick of the dive cycle: tilt (degrees), right arm, left arm, right leg, left leg, body lean, right leg out, left leg out (radians). Baked in Blender, see tools/blender_dive.py. */
    private static float[][] diveSamples;
    private static int divePeriod = 20;
    private static final float[][] DIVE_FALLBACK = {{0f, -3.05f, -3.05f, 0f, 0f, 0f, 0f, 0f, 0.08f, -0.08f}, {0f, -3.05f, -3.05f, 0f, 0f, 0f, 0f, 0f, 0.08f, -0.08f}};

    private static void loadDive() {
        if (diveSamples != null) return;
        try (var in = TotkRide.class.getResourceAsStream("/assets/botwclimb/totk/dive.json")) {
            var o = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var arr = o.getAsJsonArray("samples");
            float[][] out = new float[arr.size()][];
            for (int i = 0; i < out.length; i++) {
                var e = arr.get(i).getAsJsonObject();
                out[i] = new float[] {e.get("tilt").getAsFloat(), e.get("armR").getAsFloat(), e.get("armL").getAsFloat(), e.get("legR").getAsFloat(), e.get("legL").getAsFloat(), e.get("lean").getAsFloat(), e.get("legRz").getAsFloat(), e.get("legLz").getAsFloat(), e.get("armRz").getAsFloat(), e.get("armLz").getAsFloat()};
            }
            divePeriod = o.get("period").getAsInt();
            diveSamples = out;
        } catch (Exception e) {
            BotwClimb.LOGGER.warn("The Tears of the Kingdom dive could not be read; the rider holds still", e);
            diveSamples = DIVE_FALLBACK;
            divePeriod = 1;
        }
    }

    /** The dive at a time in ticks (it loops): {tilt, armR, armL, legR, legL, lean, legRz, legLz, armRz, armLz}. */
    static float[] dive(float ticks) {
        loadDive();
        float t = ((ticks % divePeriod) + divePeriod) % divePeriod;
        int i = (int) t, j = Math.min(i + 1, diveSamples.length - 1);
        float f = t - i;
        float[] out = new float[10];
        for (int k = 0; k < 10; k++) out[k] = diveSamples[Math.min(i, diveSamples.length - 1)][k] * (1 - f) + diveSamples[j][k] * f;
        return out;
    }

    /** Coming home: how far (0..1) the prayer and the raised knee have let go, so many ticks after the cut into the void. */
    private static float letGo(float cutIn) {
        return smooth((cutIn - 8.5f) / 17f);
    }

    /**
     * Poses a rider going up (called from the player model mixin): in the world, once the ribbons start, the right arm is
     * stretched up and the legs sway; in the void (the rider drawn on the HUD) the whole dive plays. Anyone else is left alone.
     */
    public static void pose(net.minecraft.client.model.PlayerModel m, AbstractClientPlayer p, float pt, boolean hud) {
        RideClient.State s = RideClient.get(p.getId());
        if (s == null) return;
        if (s.kind() != 0 && s.kind() != 1) return;
        boolean home = s.kind() == 1;
        if (hud) { // drawn into the void the head looks straight ahead, a little up; in the world it follows the player's view (vanilla turns it), the body coming round after it (TotkSpin)
            m.head.xRot = HEAD_UP;
            m.head.yRot = 0f;
            com.botwclimb.client.ClientCompat.syncOuterLayers(m);
        }
        float cutIn, legClock; // ticks since the cut into the void (negative before it), and the clock the legs kick on
        if (hud) {
            cutIn = clk() - voidClk;
            legClock = cutIn;
        } else {
            float tp = since(p.level(), pt, s.since()), now = tp, ph = since(p.level(), pt, s.phaseSince());
            if (s.phase() == 1) cutIn = tp - (home ? AscendRide.GRAB_HOME : 44f) - (home ? CUT_HOME : CUT_UP);
            else if (s.phase() == 2) cutIn = ph - (home ? CUT_HOME : CUT_UP);
            else {
                if (s.phase() >= 4) { // phase 4 in the world is the last tick or two above the floor
                    float a = s.phase() == 4 ? 0f : ph;
                    if (home && (s.phase() == 4 || a < SPIN_STOP)) { // still descending and turning: the falling pose from the void, legs kicking
                        boolean own = p == Minecraft.getInstance().player; // the rider saw the void: their arms and legs carry on from it on its clock, or they would jump at the cut
                        float c = own ? clk() - voidClk : now, rel = own ? letGo(c) : 1f;
                        float[] l = rideLegs(m, mix(LEGS_HELD, LEGS_LET_GO, rel), kick(c, 14f, 0.3f), c, 1f);
                        apply(m, mix(ARMS_PRAY, ARMS_OPEN, rel), l, 0f, 0.45f * (1f - 0.5f * rel));
                    } else if (home) landed(m, (a - SPIN_STOP) / HOME_PACE); // the landing starts once the turn has stopped
                    else arrive(m, a, s.brief());
                }
                return;
            }
            legClock = now;
        }
        float[] a, l;
        float bodyX, kneeOut = 0f, legApart = 0f, effort = 0f;
        if (home && hud) { // falling through the helix: the prayer and the raised right knee are held at first, then both let go slowly (they finish letting go on the ground, see landed)
            float rel = letGo(cutIn);
            a = mix(ARMS_PRAY, ARMS_OPEN, rel);
            l = rideLegs(m, mix(LEGS_HELD, LEGS_LET_GO, rel), kick(legClock, 14f, 0.3f), legClock, 1f);
            kneeOut = 0.45f * (1f - 0.5f * rel);
            bodyX = 0f;
        } else if (home) { // waist deep in the marker, leaning forward on the hands and looking out; then the twist, during which they straighten and the arms go up into the prayer
            float grab = s.phase() == 1 ? smooth((since(p.level(), pt, s.since()) - 3.4f) / 17f) : 1f, lean = grab * (1f - smooth((cutIn + CUT_HOME) / (CUT_HOME * 0.5f)));
            if (grab <= 0f) return;
            a = mix(mix(ARMS_REST, ARMS_HOLD, grab), ARMS_PRAY, smooth((cutIn + CUT_HOME - 1f) / 5f)); // the arms shoot up as the twist starts (0.25 s), so it reads clearly
            l = null; // the legs are in the ground
            bodyX = 0.5f * lean;
        } else { // going up (up.mov): crouch, lift off with the arms up and the right knee raised, hold it until the rumble, then dive and swim
            float lift = cutIn + CUT_UP; // ticks since the lift-off
            if (lift < -6f) return;
            // the knee-bend is held until the rumble (the rider stalls under the void as if it caught them); there they pull the arms and
            // legs in and push out into the swim with the hands together, and swim on from there through the whole void
            float c = crouch(lift), held = smooth((lift - 2f) / 5f), sw = lift - SWIM_AT;
            float pull = smooth(sw / PULL) * (1f - smooth((sw - PULL) / PULL));
            a = mix(arms(cutIn), ARMS_PULL, pull);
            float[] set = mix(mix(LEGS_REST, LEGS_CROUCH, c), LEGS_HELD, held);
            if (com.botwclimb.client.PlayerJoints.joint(m.rightLeg) == null) { set[0] *= 0.6f; set[2] *= 0.6f; } // no knees (1.21.9 and later): a straight leg held that far out would be a kick
            boolean brief = s != null && s.brief();
            float tuck = smooth(brief ? (cutIn + 25f) / 9f : (cutIn + 18f) / 10f), pu = Mth.clamp(brief ? (cutIn + 15f) / 9f : (cutIn + 7f) / 14f, 0f, 1f), push = brief ? pu * pu : pu * pu * pu, kicks = smooth(brief ? (cutIn + 7f) / 3f : (cutIn - 7f) / 6f); // a short ride: the big push comes later and takes longer, and the swim's kick follows at once, so the legs are still working as they go into the ceiling. // the raised knee is held a while after the rumble, then the knees come up high and a little wide, a beat, then both legs drive down together, gathering speed hard to the end (a push, not an ease); the push runs through the cut into the void, half of it on each side, and runs on into the swim
            l = mix(mix(mix(set, LEGS_PULL, tuck), LEGS_PUSH, push), brief ? kick(cutIn + 7f, 9f, 1.15f) : kick(legClock, 20f, 0.95f), kicks); // then both legs kick back and forth, as in swimming
            l[1] += 0.35f * kicks; l[3] += 0.35f * kicks; // swimming the knees stay a little bent, never quite straight
            float give = 0.3f * ring(cutIn, 7f, 8f, 3f) * (1f - kicks); // the knees give a little as the push ends
            l[1] += give; l[3] += give;
            legApart = 0.25f * tuck * (1f - push) * (1f - kicks) + 0.18f * kicks; // drawn up the knees go out to the sides, the push brings the legs together; swimming they are a little apart
            kneeOut = Math.max(0.45f * held, 0.45f * tuck) * (1f - push); // the bent knee points out; drawn up both knees turn well out, until the push
            bodyX = 0.2f * c;
            effort = kicks;
        }
        apply(m, a, l, bodyX, kneeOut);
        if (effort > 0f) strain(m, legClock, effort);
        if (legApart != 0f) { // vanilla sets the legs' roll afresh every frame
            m.rightLeg.zRot = Math.max(legApart, 0f);
            m.leftLeg.zRot = -Math.abs(legApart); // negative legApart: only the left leg angles out
            com.botwclimb.client.ClientCompat.syncOuterLayers(m);
        }
    }

    /**
     * The swim up through the void is work: the torso rolls and twists a little with each kick and the head rocks against it, a beat behind. Only the
     * head and torso; the arms and legs keep the swim's pose. {@code k}: 0..1, how far the swim has begun.
     */
    private static void strain(net.minecraft.client.model.PlayerModel m, float clock, float k) {
        float ph = clock * (float) (2 * Math.PI) / 20f; // the kick's period
        m.body.zRot = k * 0.06f * (float) Math.sin(ph);
        m.body.yRot = k * 0.08f * (float) Math.sin(ph + 0.5f);
        m.head.zRot = k * -0.09f * (float) Math.sin(ph - 0.7f);
        m.head.xRot += k * 0.06f * (float) Math.sin(2f * ph);
        com.botwclimb.client.ClientCompat.syncOuterLayers(m);
    }

    /** For the rider's cape (TotkCloth): ticks on the ride's own clock. */
    static float clothClock() {
        return clk();
    }

    /** For the rider's cape: whether this is the player's own rider in the world while the void covers it (the one drawn in the void has the cape then). */
    static boolean behindVoid(Entity p) {
        return voidOn && !drawingHud && p == Minecraft.getInstance().player;
    }

    /** For the rider's cape: how far the rider drawn in the void has turned about their own axis (radians). */
    static float voidTurn() {
        return kind == 1 ? (clk() - voidClk) * HOME_TURN : 0f;
    }

    /**
     * For the rider's cape, the swim into and through the void on the way up, in step with {@link #pose}: how far they are in it (0..1), how hard they
     * surge ahead now (-1 gliding .. 1 the thick of a stroke: drawn up they drift, the push drives them on, then each kick in turn) and which
     * way the body rolls (-1..1).
     */
    static float[] clothSwim(Entity p, float partial, boolean hud) {
        RideClient.State s = RideClient.get(p.getId());
        if (s == null || s.kind() != 0 || !hud && s.phase() != 2) return new float[3];
        float cutIn = hud ? clk() - voidClk : since(p.level(), partial, s.phaseSince()) - CUT_UP, kicks = smooth((cutIn - 7f) / 6f), ph = cutIn * (float) (2 * Math.PI) / 20f;
        float push = Mth.lerp(smooth((cutIn + 5f) / 8f), -1f, 1f);
        return new float[] {smooth((cutIn + 22f) / 12f), Mth.lerp(kicks, push, (float) Math.cos(ph - 2.2f)), kicks * (float) Math.sin(ph)};
    }

    /** Puts a pose on the model: arms, legs (null leaves them alone), the body's pitch, and how far the right knee points out. */
    private static void apply(net.minecraft.client.model.PlayerModel m, float[] a, float[] l, float bodyX, float kneeOut) {
        setArms(m, a);
        if (l != null) {
            m.rightLeg.xRot = l[0];
            knee(m.rightLeg, l[1]);
            m.leftLeg.xRot = l[2];
            knee(m.leftLeg, l[3]);
            // the raised knee points a little outward, as in the footage, so it shows from behind (vanilla puts the legs' turn, depth and height back every frame)
            if (kneeOut != 0f && com.botwclimb.client.PlayerJoints.joint(m.rightLeg) != null) { m.rightLeg.yRot = kneeOut; m.leftLeg.yRot = -0.5f * kneeOut; } // the left knee a little out too, so its bend shows from behind
            // the body leans about the neck, which swings its lower end back: the legs go with it, or the hips would stick out behind them
            float back = 12f * (float) Math.sin(bodyX), up = 12f * (1f - (float) Math.cos(bodyX));
            m.rightLeg.z += back;
            m.leftLeg.z += back;
            m.rightLeg.y -= up;
            m.leftLeg.y -= up;
        }
        m.body.xRot = bodyX; // vanilla sets the body's pitch afresh every frame
        POSED.add(m);
        com.botwclimb.client.ClientCompat.syncOuterLayers(m);
        com.botwclimb.client.PlayerJoints.sync(m);
    }

    // A rider who came up (the footage sketches): crouched in a ripple on the ground, they spring straight up as a cat does, high,
    // the body upright, the legs straight with the toes pointed and the arms down at the sides; near the top the arms open out to the
    // sides and stay out while they fall, the knees softening; they land in a squat as the arms drop to the sides, then stand up as normal.
    /** Ticks into the set-down at which the rider springs up out of the crouch, and lands again. */
    private static final float SPRING = 20f, LANDS = 44f; // they land sunk in, wait while the white of the void's end fades (0.4 s) and a moment more (0.6 s), then jump
    /** The rider's head pitch all ride long: straight ahead, a little up, whatever the player's own pitch. */
    private static final float HEAD_UP = -0.12f;
    private static final float[] LEGS_SPRING = {0.05f, 0.15f, 0.1f, 0.35f}, // rising: straight down, the toes pointed, the left knee a little soft
            LEGS_TUCK = {-0.15f, 0.35f, 0.05f, 0.15f}, // falling: one knee a little bent, the other leg straight
            LEGS_ALIGHT = {-1.0f, 1.5f, -0.7f, 1.3f}; // the landing squat
    private static final float[] ARMS_SPRING = {0.25f, 0.15f, 0f, 0f, 0.25f, -0.15f, 0f, 0f, 0f}, // rising: down at the sides, a little out and back
            ARMS_TUCK = {0f, 1.45f, -0.5f, 0f, 0f, -1.45f, -0.5f, 0f, 0f}; // from the top down: out to the sides at shoulder height, the forearms a little forward
    //? if <1.21.9 {
    private static final boolean KNEES = true;
    //?} else {
    /*private static final boolean KNEES = false;
    *///?}

    /** Blocks above the ground the arriving rider's jump has them: sudden off the ground and down again in a curve. */
    private static boolean jumpRising(float a) {
        float u = (a - SPRING - 1f) / (LANDS - SPRING - 1f);
        return u >= 0f && u < 0.4f; // the first tick of the jump too: with u = 0 left out it fell through to the landing branch and drew one frame standing out of the hole
    }

    private static float jump(float a) {
        float u = (a - SPRING - 1f) / (LANDS - SPRING - 1f), top = 0.4f, high = 1.7f; // a quick spring up and a longer fall (jumpRising and sunk use the same top and height)
        if (u <= 0f || u >= 1f) return 0f;
        float d = u < top ? 1f - u / top : (u - top) / (1f - top);
        return high * (1f - d * d);
    }

    /** The arriving rider's pose a ticks into the set-down: {4 legs, 9 arms, body pitch, head pitch}. Without knees the thighs swing less. */
    private static float[] arrivePose(float a) {
        // Not keyframes: each part moves on its own clock and lags the body (the legs trail the push, the arms float and overshoot, the
        // landing sinks past the squat and springs back), so the rider moves through the sketches' poses instead of snapping between them.
        float settle = 1f; // out of the void straight into the crouch, no pull into it
        float coil = smooth((a - SPRING + 4f) / 4f) * (1f - smooth((a - SPRING) / 1.5f)); // sinks a little deeper just before the push
        float spring = smooth((a - SPRING) / 2f), stretch = smooth((a - SPRING - 1f) / 5f); // the body goes first, the legs straighten after
        float open = smooth((a - SPRING - 4f) / 10f), soft = smooth((a - SPRING - 10f) / 12f);
        float squat = smooth((a - LANDS + 1f) / 3f), stand = smooth((a - LANDS - 5f) / 12f);
        float air = spring * (1f - squat), drag = Mth.clamp((jump(a + 0.5f) - jump(a - 0.5f)) / 0.38f, -1f, 1f); // + rising, - falling
        float sink = Mth.clamp(squat + 0.3f * ring(a, LANDS - 1f, 9f, 4f), 0f, 1.3f) * (1f - stand); // past the squat and back up

        float[] crouch = LEGS_REST; // not a crouch: sucked into the ground to the waist (see sunk), as in the marker before a Descend, the legs straight and out of sight
        float[] l = mix(mix(mix(mix(crouch, LEGS_SPRING, stretch * 0.6f + spring * 0.4f), LEGS_TUCK, soft), LEGS_ALIGHT, sink), LEGS_REST, stand);
        float sway = (float) Math.sin(a * 0.3f) * air;
        l[0] += (-0.12f * soft - 0.08f * sway) * air; // the legs drift apart while they fall, one ahead and one behind
        l[2] += (0.1f * soft + 0.06f * sway) * air;
        l[1] += 0.35f * Math.max(0f, -drag) * air + 0.4f * Math.max(0f, drag) * (1f - stretch); // knees fold a little as they trail
        l[3] += 0.45f * Math.max(0f, -drag) * air + 0.4f * Math.max(0f, drag) * (1f - stretch);
        if (!KNEES) { l[0] *= 0.4f; l[2] *= 0.4f; }

        float armsDown = smooth((a - SPRING - 11f) / 15f); // from the top of the jump the arms sink with the fall, reaching the sides just after the feet land
        float press = smooth((a - SPRING + 9f) / 6f); // just before the jump the hands come in off the rim, close together in front, and hold there a moment (3 ticks) before they push down for the jump
        float[] arms = mix(mix(mix(mix(ARMS_CROUCH, ARMS_PRESS, press), ARMS_SPRING, spring), ARMS_TUCK, open), ARMS_REST, armsDown);
        float lift = 0.25f * ring(a, SPRING + 12f, 16f, 7f) * (1f - armsDown); // the arms swing up a little past level and settle
        float floatR = 0.1f * (float) Math.sin(a * 0.33f) * open * air, floatL = 0.1f * (float) Math.sin(a * 0.33f + 1.7f) * open * air;
        arms[0] += 0.3f * Math.max(0f, drag) * air - 0.15f * soft * air; // pushed back by the rise, reaching forward a little while falling
        arms[4] += 0.3f * Math.max(0f, drag) * air - 0.05f * soft * air;
        arms[1] += lift + floatR;
        arms[5] -= lift + floatL;
        arms[2] -= 0.2f * open * air * (0.5f + 0.5f * (float) Math.sin(a * 0.27f)); // the forearms keep moving
        arms[6] -= 0.2f * open * air * (0.5f + 0.5f * (float) Math.sin(a * 0.27f + 2.1f));

        float body = 0.5f * settle * (1f + 0.2f * coil) * (1f - spring) // leaning forward as in the marker before a Descend, deeper in the coil
                + (-0.1f * Math.max(0f, drag) + 0.12f * soft) * air // arched back on the way up, tipping forward on the way down
                + 0.35f * sink;
        float[] q = new float[14];
        System.arraycopy(l, 0, q, 0, 4);
        System.arraycopy(arms, 0, q, 4, 9);
        q[13] = body;
        return q;
    }

    /** A wobble that starts at the tick start and dies away: 0 before it, a sine of the period shrinking over decay ticks. */
    private static float ring(float a, float start, float period, float decay) {
        float u = a - start;
        return u <= 0f ? 0f : (float) (Math.sin(u * 2 * Math.PI / period) * Math.exp(-u / decay));
    }

    private static void arrive(net.minecraft.client.model.PlayerModel m, float a, boolean brief) {
        float[] q = arrivePose(a);
        if (a > LANDS + 18f) return;
        float out = brief ? smooth((a - 1f) / 9f) : 1f; // a short ride: out of the ground as the kick left them, the hands then coming down onto the rim
        if (out < 1f) {
            float legs = smooth(a / 6f);
            for (int i = 0; i < 4; i++) q[i] = Mth.lerp(legs, LEGS_PUSH[i], q[i]);
            for (int i = 0; i < 9; i++) q[4 + i] = Mth.lerp(out, ARMS_PRAY[i], q[4 + i]);
            q[13] *= out;
        }
        apply(m, java.util.Arrays.copyOfRange(q, 4, 13), java.util.Arrays.copyOfRange(q, 0, 4), q[13], 0f);
        float hang = out * (1f - smooth((a - SPRING + 3f) / 4f)); // sunk in, the legs hang straight from the hips as in the marker before a Descend (which leaves them to vanilla), not swung back with the lean; they go with it from just before the spring
        if (hang > 0f) {
            float back = 12f * (float) Math.sin(q[13]) * hang, up = 12f * (1f - (float) Math.cos(q[13])) * hang;
            m.rightLeg.z -= back; m.leftLeg.z -= back;
            m.rightLeg.y += up; m.leftLeg.y += up;
            com.botwclimb.client.ClientCompat.syncOuterLayers(m);
            com.botwclimb.client.PlayerJoints.sync(m);
        }
    }

    /** Blocks the feet of a pose come up from where straight legs put them (the lower foot counts): the model is lowered by this to stand on the ground. */
    private static float legDrop(float[] q) {
        float r = KNEES ? 6f * (float) Math.cos(q[0]) + 6f * (float) Math.cos(q[0] + q[1]) : 12f * (float) Math.cos(q[0]);
        float l = KNEES ? 6f * (float) Math.cos(q[2]) + 6f * (float) Math.cos(q[2] + q[3]) : 12f * (float) Math.cos(q[2]);
        return (12f - Math.max(r, l) + 12f * (1f - (float) Math.cos(q[13]))) / 16f * 0.9375f;
    }

    private static void setArms(net.minecraft.client.model.PlayerModel m, float[] a) {
        m.rightArm.xRot = a[0];
        m.rightArm.zRot = a[1];
        elbow(m.rightArm, a[2], a[3]);
        m.leftArm.xRot = a[4];
        m.leftArm.zRot = a[5];
        elbow(m.leftArm, a[6], a[7]);
        if (com.botwclimb.client.PlayerJoints.joint(m.rightArm) != null) { // the shoulders lift with the arms (vanilla puts y back every frame)
            m.rightArm.y += a[8];
            m.leftArm.y += a[8];
        }
    }

    /**
     * The legs of a rider in the void: the raised right knee stays as set and only sways with the kick, the left leg takes the share k of
     * the kick. Without knees (1.21.9 and later) a straight leg held out for the whole ride would be a kick, so there both legs swing.
     */
    private static float[] rideLegs(net.minecraft.client.model.PlayerModel m, float[] set, float[] kick, float clock, float k) {
        if (com.botwclimb.client.PlayerJoints.joint(m.rightLeg) == null) return mix(new float[] {set[0] * 0.6f, set[1], set[2] * 0.6f, set[3]}, kick, k);
        float ph = clock * (float) (2 * Math.PI) / 20f;
        return new float[] {set[0] + 0.12f * k * (float) Math.sin(ph), set[1] + 0.25f * k * (float) Math.sin(ph + 1f), Mth.lerp(k, set[2], kick[2]), Mth.lerp(k, set[3], kick[3])};
    }

    /**
     * A Descend's rider set down, over the 0.9 s the ride still holds them: the arms and the raised knee finish letting go. The right hand is
     * still over the head with the left forearm held out in front, then both forearms come down in front, then the arms hang.
     */
    private static void landed(net.minecraft.client.model.PlayerModel m, float t) {
        float c = 1f - smooth(t / 14f);
        boolean knees = com.botwclimb.client.PlayerJoints.joint(m.rightLeg) != null;
        if (c > 0f) {
            m.rightLeg.xRot = Mth.lerp(c, m.rightLeg.xRot, knees ? LEGS_LET_GO[0] : -0.3f);
            m.leftLeg.xRot = Mth.lerp(c, m.leftLeg.xRot, -0.3f);
            knee(m.rightLeg, LEGS_LET_GO[1] * c);
            knee(m.leftLeg, 0.6f * c);
            m.body.xRot = 0.15f * c;
        }
        setArms(m, mix(mix(mix(ARMS_OPEN, ARMS_LAND, smooth(t / 5f)), ARMS_LOWER, smooth((t - 5f) / 6f)), ARMS_REST, smooth((t - 11f) / 7f)));
        POSED.add(m);
        com.botwclimb.client.ClientCompat.syncOuterLayers(m);
        com.botwclimb.client.PlayerJoints.sync(m);
    }

    /** {right thigh, right knee, left thigh, left knee} in radians: a negative thigh swings forward, a positive knee folds the shin back. */
    private static final float[] LEGS_REST = {0f, 0f, 0f, 0f},
            LEGS_CROUCH = {-0.85f, 0.85f, -0.5f, 1.0f}, // the right foot set forward with the shin upright, the left knee bent with the foot behind it
            LEGS_HELD = {-1.4f, 2.1f, -0.45f, 0.9f}, // lifted off: the right thigh level in front with the shin tucked back under it, the left leg hanging with its knee bent too
            LEGS_PULL = {-1.55f, 2.2f, -1.5f, 2.2f}, // pulled in before the push into the swim: both knees drawn up high
            LEGS_PUSH = {0.35f, 0.1f, 0.35f, 0.1f}, // the end of the push: driven down and back, together, nearly straight
            LEGS_LET_GO = {-0.8f, 1.2f, 0f, 0.2f}; // coming home: how far the raised knee has come down by the time the rider is set on the ground

    /**
     * The legs of a rider in the air, as {right thigh, right knee, left thigh, left knee}: each thigh swings forward and back (never
     * sideways), the two a half cycle apart, and the knee bends as the thigh comes forward, so the shin and foot trail behind it.
     */
    private static float[] kick(float ticks, float period, float swing) {
        float ph = ticks * (float) (2 * Math.PI) / period;
        float[] out = new float[4];
        for (int side = 0; side < 2; side++) {
            float forward = 0.5f - 0.5f * (float) Math.sin(ph + side * (float) Math.PI); // 1 = thigh fully forward
            out[side * 2] = -0.05f - swing * (2f * forward - 1f);
            out[side * 2 + 1] = 0.25f + 0.75f * forward * forward;
        }
        return out;
    }

    private static void knee(net.minecraft.client.model.geom.ModelPart leg, float x) {
        var j = com.botwclimb.client.PlayerJoints.joint(leg);
        if (j != null) j.xRot = x;
    }

    private static void elbow(net.minecraft.client.model.geom.ModelPart arm, float x, float z) {
        var j = com.botwclimb.client.PlayerJoints.joint(arm);
        if (j != null) { j.xRot = x; j.zRot = z; }
    }

    // The arm poses, read from the footage (up.mov): the reach is straight up; the pull back is still straight and raised, tilted back behind
    // the head; in the prayer the upper arms are upright beside the head and the forearms lean in so the hands meet a little above it.
    private static final float UP = -3.1415927f;
    // {right upper x, z, elbow x, z, left upper x, z, elbow x, z, shoulder lift in pixels (negative is up)}: the elbow turns the forearm against
    // the upper arm (z negative bends the right forearm toward the middle). The lift of 4 puts the arm on top of the shoulder; the forearms then rest on the head's top corners (1 pixel into them).
    private static final float[] ARMS_REST = {0f, 0.05f, 0f, 0f, 0f, -0.05f, 0f, 0f, 0f},
            ARMS_REACH = {UP, 0f, 0f, 0f, UP, 0f, 0f, 0f, 0f},
            ARMS_BACK = {UP - 0.55f, 0f, 0f, 0f, UP - 0.55f, 0f, 0f, 0f, 0f},
            ARMS_PRAY = {UP, 0.34f, 0f, -0.08f, UP, -0.34f, 0f, 0.08f, -6f}, // reaching high, nearly straight, leaning in so the hands all but touch above the head (positive right z leans in on this model)
            ARMS_PULL = {UP + 0.9f, -0.7f, 0f, -1.6f, UP + 0.9f, 0.7f, 0f, 1.6f, -2f}, // pulled in: the elbows out and down, the forearms folded in, the hands at the head
            ARMS_HOLD = {-0.4f, 0.85f, -0.3f, -0.5f, -0.4f, -0.85f, -0.3f, 0.5f, 0f}, // out to both sides and a little forward, the elbows soft so the forearms curve in, the hands on the marker's rim
            // coming home, as the arms let go of the prayer: opened into a hoop over the head; then set down, the right hand still over the head
            // and the left forearm held out in front; then both forearms coming down in front
            ARMS_OPEN = {UP, -0.45f, 0f, -1.0f, UP, 0.45f, 0f, 1.0f, -2f},
            ARMS_LAND = {UP + 0.2f, 0f, 0.6f, -0.3f, 0.2f, 0f, -1.4f, 0f, 0f},
            ARMS_LOWER = {0.3f, 0.1f, -0.9f, 0f, 0.3f, -0.1f, -0.9f, 0f, 0f},
            // then in the crouch
            ARMS_PRESS = {-0.5f, 0.5f, -0.35f, -1.25f, -0.5f, -0.5f, -0.35f, 1.25f, 0f}, // the press before the jump: upper arms out and a little forward, forearms bent well in, so the hands close the space in front, ready to push
            ARMS_CROUCH = ARMS_HOLD; // as when waist deep in the marker before a Descend: out to both sides and a little forward, as if the hands were on its rim

    /** How long the pull into the swim takes, and then the push out into it. */
    private static final float PULL = 8f;
    /** Ticks after the lift-off the pull into the swim starts: at the rumble (see sounds), when the rider stalls under the void. Until then the knee-bend is held. */
    private static final float SWIM_AT = AscendRide.FLOAT_RISE - 2;

    /** Models the ride has posed and not yet put back. */
    private static final java.util.Set<Object> POSED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /**
     * Puts back what the ride's pose leaves on a model: vanilla never resets a part's roll or the elbows, so they would stay on every player
     * drawn with that model afterwards. Called before anything else poses the model.
     */
    public static void unpose(net.minecraft.client.model.PlayerModel m) {
        if (!POSED.remove(m)) return;
        com.botwclimb.client.PlayerJoints.straighten(m);
        if (m.head.zRot != 0f || m.body.zRot != 0f) { // the swim's wobble (strain): vanilla never sets these two back
            m.head.zRot = m.body.zRot = 0f;
            com.botwclimb.client.ClientCompat.syncOuterLayers(m);
        }
    }

    /**
     * The arms of a rider going up, at a time counted from the cut into the void (negative before it): as the rider lifts off they reach
     * straight up (0.25 s), pull back (0.3 s) and fold into the prayer (0.4 s), all in the first second of the float; the prayer is held
     * through the float and the void to the end.
     */
    static float[] arms(float cutIn) {
        float lift = cutIn + CUT_UP; // ticks since the lift-off
        float[] a = mix(ARMS_REST, ARMS_REACH, smooth((lift - 2f) / 5f));
        a = mix(a, ARMS_BACK, smooth((lift - 7f) / 6f));
        return mix(a, ARMS_PRAY, smooth((lift - 13f) / 8f));
    }

    private static float[] mix(float[] a, float[] b, float k) {
        float[] out = new float[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i] + (b[i] - a[i]) * k;
        return out;
    }

    private TotkRide() {}

    /** Where the rider's middle is on the screen, in pixels; on the Descend they come in from the bottom of the screen (footage: at the middle after 0.3 s). */
    private static float riderY(int h, float t) {
        if (kind != 1) return h * RIDER_Y;
        return h * RIDER_Y * 1.1f; // where the rider is going up, 10 % lower
    }

    /** Blocks the drawn model of a rider is lowered by: the dip of a Descend's twist, or the crouch before an ascent. */

    /** Blocks a Descend's rider is drawn sunk into the ground while they wait in the marker: to the waist. */
    private static final float WAIST = 0.8f;
    /** A short ride: how deep (blocks) the rider is under the top as they burst out, and as far again up into the ceiling below; and the ticks, at the end of the kick, that take them in. */
    private static final float BRIEF_DEEP = 1.9f, BRIEF_KICK = 11f;

    public static float sunk(net.minecraft.world.entity.Entity p, float partial) {
        RideClient.State s = RideClient.get(p.getId());
        if (s == null) return 0f;
        float t = since(p.level(), partial, s.since()), now = t, tp = since(p.level(), partial, s.phaseSince());
        if (s.kind() == 0 && s.phase() >= 4) { // arriving on top: crouched on the ground, then the jump (the crouch's lowering eases off in the air)
            float a = s.phase() == 4 ? 0f : tp, up = jump(a);
            if (s.brief() && a < 12f) { // up from all the way under, carried a little past the waist and settling back into it
                float left = 1f - Mth.clamp(a / 6f, 0f, 1f);
                return WAIST + (BRIEF_DEEP - WAIST) * left * left - 0.25f * (float) Math.sin(Math.PI * Mth.clamp((a - 4f) / 8f, 0f, 1f));
            }
            if (a < SPRING + 1f) return WAIST; // sunk in, exactly as deep as the marker before a Descend
            if (jumpRising(a)) return WAIST * (1f - up / 1.7f) - up; // one curve from waist deep up to the top: being pulled out of the ground and the jump are a single motion, not one stacked on the other (that stuttered)
            return legDrop(arrivePose(a)) * (1f - Math.min(1f, up / 0.3f)) - up; // the fall, and the landing's squat as the feet reach the ground
        }
        if (s.phase() > 2) return 0f;
        if (s.kind() == 1) {
            if (s.phase() == 1) return WAIST * smooth((t - 3.4f) / 17f); // drawn down to the waist in under a second, as if something below pulls
            float x = Mth.clamp(tp / CUT_HOME, 0f, 1f);
            return WAIST + 0.6f * x * x; // the twist drags them on down from the waist to the shoulders, faster as it goes
        }
        if (s.brief() && s.phase() == 2) { // the kick drives them up into the ceiling and out of sight
            float x = Mth.clamp((tp - CUT_UP + BRIEF_KICK) / BRIEF_KICK, 0f, 1f);
            if (x > 0f) return -BRIEF_DEEP * x * x;
        }
        return 0.11f * crouch(s.phase() == 1 ? t - 44f : tp); // going up: the knees bend before the lift (the crouched legs are 1.8 pixels shorter)
    }

    /** 0..1: the semi-crouch before an ascent at a time counted from the lift-off (footage, up.mov 4.12 - 4.25 s), gone as the rider lifts off. */
    private static float crouch(float lift) {
        return smooth((lift + 6f) / 5f) * (1f - smooth((lift - 1f) / 4f));
    }

    /** A Descend's rider's turn out of the void: the ride it belongs to, the angle (degrees) and phase tick it began at, degrees a tick, and the last angle drawn while falling. */
    private static final class Turn {
        long ride;
        float from, at, rate, last;
    }

    private static final java.util.Map<Integer, Turn> TURNS = new java.util.HashMap<>();

    /**
     * Begins the turn out of the void where the void's own turn had got to (a fresh start from 0 was a jump of up to half a turn), at the speed
     * nearest HOME_TURN_LAND that, slowing evenly over SPIN_STOP after the touch-down, stops facing the way they faced.
     */
    private static Turn turn(Entity e, RideClient.State s, float tp, float partial) {
        Turn t = TURNS.get(e.getId());
        if (t != null && t.ride == s.since()) return t;
        t = new Turn();
        t.ride = s.since();
        t.at = tp;
        t.from = t.last = e == Minecraft.getInstance().player ? (float) Math.toDegrees((cutClk - voidClk) * HOME_TURN) % 360f : 0f;
        double h = Mth.lerp(partial, e.yo, e.getY()) - s.startY();
        int fall = 1; // the ticks the drop will take (as AscendRide's phase 4)
        for (; h > 0.02 && fall < 120; fall++) h -= Math.min(h, h < AscendRide.HOME_SLOW ? 0.123 + 0.16 * h : Math.min(AscendRide.MAX_SPEED, (0.3 + 0.2 * h) * 1.57));
        float ticks = fall + SPIN_STOP / 2f, want = (float) Math.toDegrees(HOME_TURN_LAND);
        int turns = Math.max(1, Math.round((t.from + want * ticks) / 360f));
        t.rate = (turns * 360f - t.from) / ticks;
        TURNS.put(e.getId(), t);
        return t;
    }
    /** Ticks after a Descend's rider touches down that their turn takes to stop; the landing pose and glow follow only then. */
    public static final float SPIN_STOP = 8.5f;
    /** How much quicker than it was first made the whole Descend plays (its own clocks are divided by this): 15% less time. */
    private static final float HOME_PACE = 0.85f;
    /** Radians a tick a Descend's rider turns while falling, in the void and out of it, in step with the spiral round them. */
    private static final float HOME_TURN = 0.7f;
    /** Out of the void, drifting the last blocks down, the rider turns at 5/8 of that: the drop there is short, so the void's speed spun them far too often. */
    private static final float HOME_TURN_LAND = HOME_TURN * 5f / 8f;

    /** The angle in degrees the rider's model is turned by this frame (0 for anyone who is not spinning). */
    public static float spin(int entityId, float partial) {
        RideClient.State s = RideClient.get(entityId);
        Minecraft mc = Minecraft.getInstance();
        if (s == null || s.kind() != 1 || mc.level == null) return 0f;
        float tp = since(mc.level, partial, s.phaseSince());
        if (s.phase() == 4) { // out of the void: still turning about their own axis, slower than in it, until they land
            Entity e = mc.level.getEntity(entityId);
            if (e == null || e == mc.player && voidOn) return 0f; // still in the void, which turns them itself
            Turn t = turn(e, s, tp, partial);
            return t.last = t.from + t.rate * (tp - t.at);
        }
        if (s.phase() == 5) { // landed: the turn slows from the speed it had and stops facing the way they faced, a whole number of turns on (0.6 s)
            Turn t = TURNS.get(entityId);
            float x = tp / SPIN_STOP;
            if (t == null || t.ride != s.since() || x >= 1f) return 0f;
            float v = t.rate * SPIN_STOP, end = Math.round((t.last + v / 2f) / 360f) * 360f;
            return t.last + v * x * (1f - x) * (1f - x) + (end - t.last) * x * x * (3f - 2f * x);
        }
        if (s.phase() != 2) return 0f;
        // one whole turn as the pull drags them under: it winds up over the first half and then turns steadily right up to the cut, where the
        // void's own turning takes over (no stop in between; the footage does it in 0.17 s, which at 20 frames a second reads as a glitch)
        float x = Mth.clamp(since(mc.level, partial, s.phaseSince()) / CUT_HOME, 0f, 1f);
        return 360f * (x < 0.5f ? x * x / 0.75f : (x - 0.25f) / 0.75f);
    }

    /** While a video is recorded (-Precord) the effects run on this clock, which the harness steps once per tick, plus the part of the tick being drawn: the frames are then evenly spaced however long saving the last one took. */
    public static float recordClock, recordPartial;
    private static final boolean RECORDING = Boolean.getBoolean("botwclimb.record");

    private static final long CLOCK_ZERO = net.minecraft.Util.getMillis();

    /** The wall clock in ticks, from when the game was started: counted from when the computer was, it grows too big for a float to tell frames apart. */
    private static float clk() {
        return RECORDING ? recordClock + recordPartial : (float) ((net.minecraft.Util.getMillis() - CLOCK_ZERO) / 50.0);
    }

    /**
     * Ticks since a moment of a ride, with the part of the tick being drawn. The world's age itself must never become a float: on a world of
     * 470 million ticks a float only moves in steps of 32, and the ribbons, poses and cape all went by jumps.
     */
    static float since(net.minecraft.world.level.Level level, float partial, long start) {
        return (float) (level.getGameTime() - start) + partial;
    }

    /** Follows the rider's own ride: when its phase began and when the void starts and ends. Safe to call as often as needed. */
    private static RideClient.State sync(Minecraft mc) {
        float c = clk();
        RideClient.State s = mc.player == null ? null : RideClient.get(mc.player.getId());
        if (s == null) {
            voidOn = false;
            phase = 0;
            return null;
        }
        if (s.since() != rideSince) {
            rideSince = s.since();
            voidOn = false;
            cutClk = -1e9f;
            phase = 0;
        }
        kind = s.kind();
        if (s.phase() != phase) {
            phase = s.phase();
            phaseClk = c;
            if (s.brief() && phase == 5) cutClk = c; // the same pale haze as coming out of the void
        }
        float tp = c - phaseClk, h = (float) (mc.player.getY() - s.startY());
        // an Ascend waits on the ground in the void for DROP_TICKS; a Descend comes out of it already falling (the drop starts a moment after the move) and once the camera has settled there (RideCameraMixin)
        boolean want = !s.brief() && (phase == 3 || phase == 2 && tp >= (kind == 1 ? CUT_HOME : CUT_UP)
                || phase == 4 && (h > land() || (kind == 0 ? tp < AscendRide.DROP_TICKS - 2
                : mc.level.getGameTime() == s.phaseSince() || mc.player.getY() >= mc.player.yo && voidOn && mc.level.getGameTime() - s.phaseSince() < 8)));
        if (want && !voidOn) {
            voidOn = true;
            voidClk = c;
        } else if (!want && voidOn) {
            voidOn = false;
            cutClk = c;
        }
        return s;
    }

    // ------------------------------------------------------------------------------------------------ world layer

    /** Drawn for every rider (for themselves and anyone watching), in the space of their model's layers: origin at the feet, y up. */
    public static void layer(PoseStack ps, com.botwclimb.client.Buffers buffer, int light, AbstractClientPlayer p, RideClient.State s, float partial, boolean hud) {
        if (hud) return; // the rider drawn into the void on the HUD must not carry the world effects with them
        float t = since(p.level(), partial, s.since()), now = t, tp = since(p.level(), partial, s.phaseSince());
        float h = (float) (Mth.lerp(partial, p.yo, p.getY()) - s.startY());
        boolean home = s.kind() == 1;
        ps.pushPose();
        ps.translate(0, 1.501, 0);
        ps.scale(-1, -1, 1);
        VertexConsumer vc = buffer.getBuffer(glow());
        PoseStack.Pose pose = ps.last();
        switch (s.phase()) {
            case 1 -> { // a soft glow gathers at the feet; the ribbons grow in round the rider over the last ticks
                if (!home) { // the glow lies on the ground, not at the rider's feet (they crouch, then float up)
                    disc(vc, ground(ps, p, partial, h), 0f, 1.0f + 0.2f * (float) Math.sin(now * 0.25f), 90, 255, 200, (int) (150 * smooth((t - 4f) / 24f)));
                    ps.popPose();
                }
            }
            case 2 -> {
                float cut = home ? CUT_HOME : CUT_UP, k = smooth(tp / cut);
                if (!home) {
                    disc(vc, ground(ps, p, partial, h), 0f, 1.2f, 70, 235, 235, (int) (170 * (1f - k * 0.5f)));
                    ps.popPose();
                }
            }
            case 4 -> {
                // coming home nothing lands yet: the glow waits for the turn to stop (phase 5)
            }
            case 5 -> {
                if (home && tp >= SPIN_STOP) { // the landing glow once the turn has stopped
                    float age = 3.5f + (tp - SPIN_STOP) / HOME_PACE;
                    swirl(buffer.getBuffer(markerType()), pose, age - 2f, 1.0f, swirlAlpha(age), true); // the strands' colour, blended, so they stay green on a bright floor
                    landing(buffer.getBuffer(glow()), pose, age); // then their light (a buffer is fetched again after another type was used)
                }
                else if (tp >= LANDS) { // arriving on top: the swirls play once the jump has set them down
                    PoseStack.Pose g = ground(ps, p, partial, h);
                    arrival(buffer.getBuffer(markerType()), g, tp - LANDS, true); // the strands' colour, blended, so they stay green on a bright floor
                    arrival(buffer.getBuffer(glow()), g, tp - LANDS, false); // then their light
                    ps.popPose();
                }
            }
            default -> { }
        }
        ps.popPose();
    }

    /**
     * Opens a copy of the layer's space moved to the ground the ride began on; the caller pops it. Things on the ground used to sit at the
     * rider's feet, and the feet are not still: a held rider's height wavers by a few hundredths of a block, and the model is lowered on
     * purpose, which put them under the grass on some frames (they flickered). 0.9375 is the scale the player model is drawn at.
     */
    private static PoseStack.Pose ground(PoseStack ps, AbstractClientPlayer p, float partial, float h) {
        ps.pushPose();
        ps.translate(0f, (sunk(p, partial) - h) / 0.9375f + 0.03f, 0f);
        return ps.last();
    }

    /** The render type of the Descend's exit marker: blended over the ground, not added to it, so its cyan stays deep on a bright floor. */
    public static RenderType markerType() {
        return RenderType.entityTranslucentEmissive(STRAND); // white: the grey glow texture darkened the ground under the marker like a shadow
    }

    /**
     * The render type of the strands' coloured sheaths: blended, so the colour holds on a bright sky. It writes no depth, and the ribbons are
     * drawn after the clouds (see {@link TotkRibbons}), so where strands cross they blend into each other instead of cutting each other off,
     * and the clouds can no longer paint over them. The texture is a strand with a crisp edge; the softness comes from each strand's glow.
     */
    public static RenderType bodyType() {
        return RenderType.entityTranslucentEmissive(STRAND);
    }

    /**
     * The ribbons round every rider going up who is in the world (phases 1 and 2), fixed to the ground the ride began on, so the rider floats
     * up through them and passes their crossings. {@code ps} is the level's pose (camera at the origin); {@code body} picks the sheaths
     * (drawn with {@link #bodyType}) or the glow, cores and grain (drawn with {@link #glowType}).
     */
    public static void ribbons(PoseStack ps, VertexConsumer vc, boolean body) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float partial = com.botwclimb.client.ClientCompat.partialTick(false);
        net.minecraft.world.phys.Vec3 cam = com.botwclimb.client.ClientCompat.cameraPos();
        for (var e : RideClient.all().entrySet()) {
            RideClient.State s = e.getValue();
            boolean up = s.kind() == 0 && s.phase() <= 2, home = s.kind() == 1 && s.phase() >= 4; // going up before the void; coming home after it
            if (!up && !home) continue;
            float now = since(mc.level, partial, s.since());
            Entity p = mc.level.getEntity(e.getKey());
            if (p == null) continue;
            if (home && s.phase() == 4 && p == mc.player && voidOn) continue; // still in the void: it has its own spiral there
            // going up they grow in over the last ticks of the gathering; coming home the spiral is still turning round the rider as they
            // come out of the void, and once they land it winds away from the top down to the ground over 0.55 s
            float k = up ? (s.phase() == 1 ? smooth((now - 28f) / 14f) : 1f) : (s.phase() == 4 ? 1f : 1f - smooth(since(mc.level, partial, s.phaseSince()) / 11f));
            if (k <= 0.01f) continue;
            double rise = up ? Mth.lerp(partial, p.yo, p.getY()) - s.startY() - 4.5 : 0, along = rise > 0 ? rise - 2.5 * (1 - Math.exp(-rise / 2.5)) : 0; // under a high ceiling an Ascend floats further than the ribbons reach: from 4.5 blocks up they ease into rising along
            ps.pushPose();
            ps.translate(Mth.lerp(partial, p.xo, p.getX()) - cam.x, s.startY() + 0.03 + along - cam.y, Mth.lerp(partial, p.zo, p.getZ()) - cam.z);
            ps.scale(0.9375f, 0.9375f, 0.9375f); // the size they had when drawn with the player model
            helix(vc, ps.last(), now * (home ? 0.3f : 0.2f), k, body ? 2 : 1, (float) (roof(p, s.startY()) - along - 0.03) / 0.9375f, 0); // coming home it turns faster, with the rider
            ps.popPose();
        }
    }

    /** Blocks from the ground a ride began on (or a Descend ends on) up to the ceiling over the rider; more than the ribbons' height if there is none that near. */
    private static double roof(Entity p, float ground) {
        var size = p.getDimensions(net.minecraft.world.entity.Pose.STANDING);
        return size.height() + com.botwclimb.common.ascend.Ascend.headroom(p, size.makeBoundingBox(p.getX(), ground, p.getZ()), com.botwclimb.common.ascend.Ascend.REACH + 1);
    }

    /** The Descend's exit marker, drawn for the rider and anyone watching in the same space as {@link #layer}; it lies still while the rider twists. */
    public static void marker(PoseStack ps, VertexConsumer vc, AbstractClientPlayer p, RideClient.State s, float partial) {
        float t = since(p.level(), partial, s.since()), now = t, tp = since(p.level(), partial, s.phaseSince());
        float h = (float) (Mth.lerp(partial, p.yo, p.getY()) - s.startY());
        ps.pushPose();
        ps.translate(0, 1.501, 0);
        ps.scale(-1, -1, 1);
        ps.mulPose(Axis.YP.rotationDegrees(-spin(p.getId(), partial)));
        if (s.kind() == 0) { // arriving on top: the rider comes down into a ripple and crouches in it; it fades as they spring out
            float a = s.phase() == 4 ? 0f : tp;
            whirl(vc, ground(ps, p, partial, h), now, s.phase() == 4 ? smooth((3f - h) / 2.4f) : 1f, 1f - smooth((a - SPRING - 12f) / 10f)); // lasts well past the spring
        } else if (s.phase() == 1) whirl(vc, ground(ps, p, partial, h), now, smooth(t / 6f), 1f);
        else whirl(vc, ground(ps, p, partial, h), now, 1f - 0.15f * smooth(tp / CUT_HOME), 1f); // it draws in a little as the rider is pulled under
        ps.popPose();
        ps.popPose();
    }

    /** A Descend's arrival (footage, down.mov 3.9 - 5.6 s): a white-cyan glow on the floor first, then the slashes swirl up out of it, then both fade. */
    private static void landing(VertexConsumer vc, PoseStack.Pose pose, float age) {
        disc(vc, pose, 0.03f, 0.8f + 1.0f * smooth(age / 7f), 40, 230, 150, (int) (130 * smooth(age / 3f) * (1f - smooth((age - 14f) / 10f)))); // a soft green glow on the floor, no white
        swirl(vc, pose, age - 2f, 1.0f, swirlAlpha(age), false);
    }

    private static int swirlAlpha(float age) {
        return (int) (255 * (1f - smooth((age - 16f) / 9f)));
    }

    /**
     * A rider who came up has landed from their jump (the user's reference image, measured against the drawn skeleton): big green
     * ribbons, each a bundle of strands like the spiral's, sweep round the rider 1 - 1.4 blocks out from the body, from the feet up to
     * about 2.4 blocks (well over the head), two arcing over it. They are thick, with ragged flame-like tongues off their edges, a light
     * core down each strand, cyan at the feet and green above, and green dust round them. They unwind from one end, turn slowly round the
     * rider, then each comes apart along a front that runs along it into flakes that drift up and out. {@code body}: the blended colour
     * pass; otherwise the light (glow, cores, dust and flakes).
     */
    private static void arrival(VertexConsumer vc, PoseStack.Pose pose, float age, boolean body) {
        if (age > ARRIVAL_END) return;
        if (!body) disc(vc, pose, 0.03f, 1.4f, 40, 200, 170, (int) (130 * smooth(age / 2f) * (1f - smooth((age - 6f) / 10f))));
        float form = smooth(age / 4f), turn = age * 0.05f;
        int n = 32;
        for (int k = 0; k < 8; k++) {
            float[] rb = ribbon(k, turn);
            float a0 = rb[0], sweep = rb[1], y0 = rb[2], y1 = rb[3], rad = rb[4], gone = 10f + 6f * hash(k, 97);
            for (int st = 0; st < 4; st++) {
                int seed = k * 7 + st;
                float side = hash(seed, 71) * 2f - 1f, thick = hash(seed, 72);
                float wd0 = 0.045f + 0.09f * thick * thick; // a few thick strands among thinner ones
                float[] q = new float[12];
                for (int i = 0; i < n; i++) {
                    float mid = (i + 0.5f) / n;
                    if (mid > form) break; // still forming: it unwinds from its start
                    float broke = gone + 8f * mid + 2f * (float) Math.sin(mid * 4f + k); // the front of the break-up runs along the ribbon
                    float xMid = 0f, yMid = 0f, zMid = 0f, an0 = 0f;
                    for (int e = 0; e < 2; e++) {
                        float u = (float) (i + e) / n;
                        float off = side * (0.6f + 0.4f * (float) Math.sin(u * 5f + st * 1.9f + age * 0.15f)); // strands pinch together and fan apart along it
                        float an = a0 + sweep * u + 0.05f * off + 0.08f * (float) Math.sin(u * 6f + k * 3f + age * 0.25f) + 0.035f * (float) Math.sin(u * 19f + seed + age * 0.5f); // kinks, like a flame's
                        float r = rad + 0.15f * (float) Math.sin(u * Math.PI) + 0.06f * off + 0.04f * (float) Math.sin(u * 9f + st + age * 0.3f);
                        float y = Mth.lerp(u, y0, y1) + 0.13f * off + 0.08f * (float) Math.sin(u * 4f + k + age * 0.2f) + 0.05f * (float) Math.sin(u * 23f + seed * 1.3f + age * 0.6f) + 0.025f * (float) Math.sin(u * 41f + seed);
                        float wd = wd0 * (float) Math.pow(Math.sin(u * Math.PI), 0.6) * (0.75f + 0.25f * (float) Math.sin(u * 11f + seed));
                        float cx = (float) Math.cos(an), cz = (float) Math.sin(an);
                        float x = r * cx, z = r * cz, ox = 0.45f * cx * wd, oy = 0.9f * wd, oz = 0.45f * cz * wd; // the width stands up, leaning out a little
                        if (e == 0) { q[0] = x - ox; q[1] = y - oy; q[2] = z - oz; q[3] = x + ox; q[4] = y + oy; q[5] = z + oz; an0 = an; }
                        else { q[9] = x - ox; q[10] = y - oy; q[11] = z - oz; q[6] = x + ox; q[7] = y + oy; q[8] = z + oz; }
                        xMid += x * 0.5f; yMid += y * 0.5f; zMid += z * 0.5f;
                    }
                    float gk = smooth((yMid - 0.15f) / 0.5f); // cyan at the feet, green from the shins up
                    float al = (1f - smooth((age - broke) / 7f)) * smooth(age / 1.5f);
                    if (al > 0.01f) {
                        if (body) quadOnce(vc, pose, widen(q, 0.4f), (int) Mth.lerp(gk, 20f, 55f), (int) Mth.lerp(gk, 200f, 215f), (int) Mth.lerp(gk, 210f, 35f), (int) (235 * al), 0f, 1f); // vivid yellow-green (the image), cyan at the feet
                        else {
                            int ga = (int) (40 * al), ca = (int) (190 * al);
                            quad(vc, pose, widen(q, 2.4f), lit((int) Mth.lerp(gk, 30f, 70f), ga), lit(225, ga), lit((int) Mth.lerp(gk, 230f, 40f), ga), ga, 0f, 1f); // its glow
                            quad(vc, pose, widen(q, -0.6f), lit((int) Mth.lerp(gk, 120f, 150f), ca), lit(255, ca), lit((int) Mth.lerp(gk, 250f, 110f), ca), ca, 0f, 1f); // the hot core, narrow, pale only at its middle
                        }
                        int h = seed * 41 + i;
                        if (i % 3 == 1 && hash(h, 74) > 0.35f) { // a ragged tongue off the edge, leaning up (or down) and back along the ribbon
                            float len = (0.12f + 0.22f * hash(h, 75)) * (0.5f + 0.5f * thick), up = hash(h, 76) < 0.6f ? 1f : -1f, sg = Math.signum(sweep);
                            float tx = -(float) Math.sin(an0) * sg, tz = (float) Math.cos(an0) * sg; // along the ribbon
                            float bx = (q[3] + q[0]) * 0.5f, by = up > 0 ? q[4] : q[1], bz = (q[5] + q[2]) * 0.5f, w = 0.025f + 0.02f * thick;
                            float[] tg = {bx - tx * w, by, bz - tz * w, bx + tx * w, by, bz + tz * w,
                                    bx - tx * len * 0.6f, by + up * len, bz - tz * len * 0.6f, bx - tx * len * 0.6f, by + up * len, bz - tz * len * 0.6f};
                            int ta = (int) (120 * al);
                            if (body) quadOnce(vc, pose, tg, 55, 215, 35, (int) (200 * al), 0f, 1f);
                            else quad(vc, pose, tg, lit(120, ta), lit(255, ta), lit(150, ta), ta, 0f, 1f);
                        }
                    }
                    if (!body && st == 0 && i % 3 == 1) flake(vc, pose, xMid, yMid, zMid, an0, age - broke, k * 97 + i, 60, 240, (int) Mth.lerp(gk, 160f, 100f));
                }
            }
        }
        if (body) return;
        for (int d = 0; d < 260; d++) { // green dust round the ribbons
            float[] rb = ribbon(d % 8, turn);
            float u = hash(d, 61) * form, an = rb[0] + rb[1] * u;
            float r = rb[4] + 0.15f * (float) Math.sin(u * Math.PI) + (hash(d, 62) - 0.5f) * 0.5f;
            float y = Mth.lerp(u, rb[2], rb[3]) + (hash(d, 63) - 0.5f) * 0.4f + age * 0.012f, size = 0.012f + 0.016f * hash(d, 64);
            float x = r * (float) Math.cos(an), z = r * (float) Math.sin(an);
            int a = (int) (200 * smooth(age / 2f) * (0.5f + 0.5f * (float) Math.sin(age * 0.6f + d * 1.7f)) * (1f - smooth((age - 14f - 10f * hash(d, 65)) / 8f)));
            if (a > 2) quad(vc, pose, new float[]{x - size, y - size, z, x + size, y - size, z, x + size, y + size, z, x - size, y + size, z}, lit(40, a), lit(255, a), lit(110, a), a, 0.3f, 0.7f);
        }
        for (int d = 0; d < 6; d++) flake(vc, pose, 0f, 0f, 0f, 0f, age - 4f - 10f * hash(d, 95), 5000 + d, 70, 240, 110); // a few loose flakes from the start
    }

    /** Arrival ribbon k: {start angle, sweep, start height, end height, radius}. Ribbons 1 and 5 arc over the head. */
    private static float[] ribbon(int k, float turn) {
        boolean over = k == 1 || k == 5;
        float y0 = over ? 1.55f + 0.3f * hash(k, 93) : 0.05f + 0.9f * hash(k, 93);
        float y1 = over ? 1.9f + 0.5f * hash(k, 94) : Mth.clamp(y0 + 0.5f + 1.3f * hash(k, 94), 0.4f, 2.3f);
        return new float[] {k * 0.785f + 0.6f * hash(k, 91) + turn * (0.7f + 0.6f * hash(k, 96)), (1.7f + 1.3f * hash(k, 92)) * (k % 3 == 0 ? -1f : 1f), y0, y1, 1.0f + 0.4f * hash(k, 95)};
    }

    /** Ticks after a risen rider's landing when the last flake of the arrival's flames is gone (its set-down lasts this long past the landing). */
    private static final float ARRIVAL_END = 44f;

    /**
     * One flake the arrival's flames come apart into: a small elongated green fleck that drifts up and away from the body, turning, and fades
     * over half a second. {@code t} is ticks since it came off (nothing before 0). A fleck with no position (x, y, z all 0) starts at a
     * random place round the body.
     */
    private static void flake(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float an, float t, int seed, int r, int g, int b) {
        if (t < 0f || t > 20f) return;
        if (x == 0f && y == 0f && z == 0f) {
            an = hash(seed, 81) * Mth.TWO_PI;
            float rr = 0.4f + 0.5f * hash(seed, 82);
            x = rr * (float) Math.cos(an);
            z = rr * (float) Math.sin(an);
            y = 0.2f + 1.5f * hash(seed, 83);
        }
        float out = 0.015f * t * (0.5f + hash(seed, 84)), lift = 0.02f * t * (0.5f + hash(seed, 85));
        x += (float) Math.cos(an) * out;
        z += (float) Math.sin(an) * out;
        y += lift;
        int a = (int) (170 * smooth(t / 2f) * (1f - smooth((t - 8f) / 12f)));
        float size = 0.03f + 0.02f * hash(seed, 87);
        dot(vc, pose, x, y, z, size, r, g, b, a);
    }

    /** A soft round mote: bright at its middle and clear at its rim, on three crossed planes so it is round from any side (every version). */
    private static void dot(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float size, int r, int g, int b, int a) {
        if (a <= 2) return;
        int n = 8;
        for (int plane = 0; plane < 3; plane++) {
            for (int i = 0; i < n; i++) {
                double t0 = i * 2 * Math.PI / n, t1 = (i + 1) * 2 * Math.PI / n;
                float c0 = size * (float) Math.cos(t0), s0 = size * (float) Math.sin(t0), c1 = size * (float) Math.cos(t1), s1 = size * (float) Math.sin(t1);
                float ax = plane == 0 ? c0 : plane == 1 ? 0 : c0, ay = plane == 2 ? 0 : s0, az = plane == 0 ? 0 : plane == 1 ? c0 : s0;
                float bx = plane == 0 ? c1 : plane == 1 ? 0 : c1, by = plane == 2 ? 0 : s1, bz = plane == 0 ? 0 : plane == 1 ? c1 : s1;
                v(vc, pose, x, y, z, 0.5f, 0.5f, r, g, b, a);
                v(vc, pose, x + ax, y + ay, z + az, 0.5f, 0.5f, r, g, b, 0);
                v(vc, pose, x + bx, y + by, z + bz, 0.5f, 0.5f, r, g, b, 0);
                v(vc, pose, x, y, z, 0.5f, 0.5f, r, g, b, a);
                v(vc, pose, x, y, z, 0.5f, 0.5f, r, g, b, a); // the other way round too (the glow type culls back faces)
                v(vc, pose, x + bx, y + by, z + bz, 0.5f, 0.5f, r, g, b, 0);
                v(vc, pose, x + ax, y + ay, z + az, 0.5f, 0.5f, r, g, b, 0);
                v(vc, pose, x, y, z, 0.5f, 0.5f, r, g, b, a);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ geometry

    private static void v(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float w, int r, int g, int b, int a) {
        vc.addVertex(pose, x, y, z).setColor(r, g, b, Mth.clamp(a, 0, 255)).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    /**
     * A glowing quad. From 1.21.2 the glow type has no texture to soften the sides, so the quad is written three times, each narrower
     * and stronger than the last: the light is faint at the edges and brightest down the middle.
     */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose, float[] p, int r, int g, int b, int a, float u0, float u1) {
        //? if >=1.21.2 {
        /*float[] narrow = {1f, 0.62f, 0.3f}, weight = {0.3f, 0.35f, 0.45f};
        for (int i = 0; i < 3; i++) {
            float[] q = new float[12];
            for (int c = 0; c < 4; c++) { // a corner moves toward the middle of its own edge (corners 0-1 and 2-3 are the two ends)
                int mate = c ^ 1, base = (c < 2 ? 0 : 6);
                for (int k = 0; k < 3; k++) {
                    float mid = (p[c * 3 + k] + p[mate * 3 + k]) * 0.5f;
                    q[c * 3 + k] = mid + (p[c * 3 + k] - mid) * narrow[i];
                }
            }
            quadOnce(vc, pose, q, r, g, b, (int) (a * weight[i]), u0, u1);
        }
        if (true) return;
        *///?}
        quadOnce(vc, pose, p, r, g, b, a, u0, u1);
    }

    /** A quad (corners 0-1 across it at one end, 2-3 at the other) made wider: each corner moves away from its mate by the share f of the width. */
    private static float[] widen(float[] q, float f) {
        float[] out = new float[12];
        for (int c = 0; c < 4; c++) {
            int mate = (c ^ 1) * 3;
            for (int x = 0; x < 3; x++) out[c * 3 + x] = q[c * 3 + x] + (q[c * 3 + x] - q[mate + x]) * f;
        }
        return out;
    }

    /** One quad, written both ways round (the glow type culls back faces). */
    private static void quadOnce(VertexConsumer vc, PoseStack.Pose pose, float[] p, int r, int g, int b, int a, float u0, float u1) {
        v(vc, pose, p[0], p[1], p[2], u0, 0.5f, r, g, b, a);
        v(vc, pose, p[3], p[4], p[5], u1, 0.5f, r, g, b, a);
        v(vc, pose, p[6], p[7], p[8], u1, 0.5f, r, g, b, a);
        v(vc, pose, p[9], p[10], p[11], u0, 0.5f, r, g, b, a);
        v(vc, pose, p[9], p[10], p[11], u0, 0.5f, r, g, b, a);
        v(vc, pose, p[6], p[7], p[8], u1, 0.5f, r, g, b, a);
        v(vc, pose, p[3], p[4], p[5], u1, 0.5f, r, g, b, a);
        v(vc, pose, p[0], p[1], p[2], u0, 0.5f, r, g, b, a);
    }

    /**
     * The exit marker of a Descend, as in the footage (down.mov): a dim teal pool close round the rider and two cyan rings that waver like the
     * edge of water, thick in places and thin in others, with strands that branch off them and trail away. Ripples leave the outer ring one
     * after another: each spreads to a fixed distance and fades away as it gets there. Nothing in it starts over visibly.
     */
    private static void whirl(VertexConsumer vc, PoseStack.Pose pose, float now, float grow, float fade) {
        // measured from the footage (the exit marker on grass): broad see-through teal sheets swirling round the rider (they lift the grass
        // from (175, 205, 120) to about (130, 230, 145)), each edged on its outer side by a thin bright cyan line (120, 255, 250). Each sheet
        // is born near the rider, winds outward and fades while the next follows; none stands still.
        fan(vc, pose, 0.023f, 1.45f * grow, 30, 220, 210, (int) (150 * fade * grow)); // the cyan underglow over the whole area, fading out at its edge
        // four at a time: a new one every 9.5 ticks, each living 38. Every ripple is its own: where it starts, how far round it
        // winds, how wide it is, how fast it spreads and how its edge wobbles are all picked afresh for it.
        float period = 38f, turn = now * 0.02f;
        for (int ring = 0; ring < 3; ring++) {
            float life = now + ring * period / 3f, u = (life % period) / period;
            int gen = (int) Math.floor(life / period) * 3 + ring;
            float seed = gen * 1.7f + hash(gen, 70) * 9f, speed = 0.85f + 0.3f * hash(gen, 71);
            float uu = Math.min(1f, u * speed), base = (0.3f + 1.15f * uu) * grow, strength = smooth(u / 0.1f) * (1f - smooth((uu - 0.5f) / 0.5f)) * fade * grow;
            if (strength <= 0.01f) continue;
            float start = hash(gen, 77) * Mth.TWO_PI - turn, span = Mth.TWO_PI, widthK = 0.75f + 0.5f * hash(gen, 73), inset = 1f; // a closed ring
            int n = 80;
            for (int i = 0; i < n; i++) {
                float f0 = (float) i / n, f1 = (float) (i + 1) / n, a0 = start - span * f0, a1 = start - span * f1; // counter-clockwise, widening outward
                float r0 = base * (inset + (1f - inset) * f0) * ringShape(a0, now, seed), r1 = base * (inset + (1f - inset) * f1) * ringShape(a1, now, seed);
                float taper = (float) Math.sqrt(Math.sin(Math.PI * (f0 + f1) * 0.5));
                float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
                int a = (int) (255 * strength * taper);
                taper = 1f; // closed: no ends to taper
                float lw = (0.018f + 0.014f * ringBlob(a0, seed)) * widthK; // each ripple is its own thin wavy line, never joined to the others
                band(vc, pose, c0, s0, c1, s1, r0, r1, lw * 2.5f, lw * 2.5f, 0.029f, 40, 230, 215, a * 2 / 5, 0f, 1f); // its soft glow
                band(vc, pose, c0, s0, c1, s1, r0, r1, lw, lw, 0.031f, 110, 255, 245, Math.min(255, a), 0.1f, 0.9f); // the bright line
            }
        }
    }

    /** The radius of a marker ring at an angle, as a share of its mean: a slow, shallow wave that drifts. */
    private static float ringShape(float a, float now, float seed) {
        return 1f + 0.07f * (float) Math.sin(a * 3 + now * 0.04f + seed) + 0.045f * (float) Math.sin(a * 7 - now * 0.06f + seed) + 0.02f * (float) Math.sin(a * 13 + seed * 2f);
    }

    /** 0..1: where a marker ring is thick (the water piles up) and where it is thin. Fixed to the ring, so it only moves as the ring creeps round. */
    private static float ringBlob(float a, float seed) {
        return (float) Math.pow(0.5 + 0.5 * Math.sin(a * 5 + seed), 2);
    }

    /** One piece of a marker ring between two angles: deep cyan, a little lighter where it is thick. */
    private static void ringQuad(VertexConsumer vc, PoseStack.Pose pose, float a0, float a1, float r0, float r1, float w0, float w1, int al, float blob) {
        // measured from the footage (a frame of the exit marker): the line is saturated cyan (30, 240, 235), about a twentieth of the ring's
        // width, with a paler core (110, 255, 250) a third as wide and a teal glow (20, 190, 170) round it about two and a half times as wide
        if (al <= 2) return;
        float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
        band(vc, pose, c0, s0, c1, s1, r0, r1, w0 * 2.5f, w1 * 2.5f, 0.029f, 20, 190, 170, al * 2 / 5, 0f, 1f); // the glow
        band(vc, pose, c0, s0, c1, s1, r0, r1, w0, w1, 0.03f, 30, 240, 235, al, 0.1f, 0.9f); // the line
        band(vc, pose, c0, s0, c1, s1, r0, r1, w0 / 3f, w1 / 3f, 0.031f, 70, 255, 245, al, 0f, 1f); // its core
    }

    /** A straight piece of ripple line on the ground between two points, with the same glow, line and core as {@link #ringQuad}. */
    private static void stroke(VertexConsumer vc, PoseStack.Pose pose, float x0, float z0, float x1, float z1, float w, int al) {
        if (al <= 2) return;
        float dx = x1 - x0, dz = z1 - z0, len = (float) Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-5f) return;
        float px = -dz / len, pz = dx / len; // across the piece
        float[][] layers = {{2.5f, 0.029f, 20, 190, 170, 0.4f}, {1f, 0.03f, 30, 240, 235, 1f}, {1f / 3f, 0.031f, 70, 255, 245, 1f}};
        for (float[] L : layers) {
            float ww = w * L[0], y = L[1];
            quadOnce(vc, pose, new float[]{x0 - px * ww, y, z0 - pz * ww, x0 + px * ww, y, z0 + pz * ww, x1 + px * ww, y, z1 + pz * ww, x1 - px * ww, y, z1 - pz * ww},
                    (int) L[2], (int) L[3], (int) L[4], (int) (al * L[5]), 0.1f, 0.9f);
        }
    }

    private static void band(VertexConsumer vc, PoseStack.Pose pose, float c0, float s0, float c1, float s1, float r0, float r1, float w0, float w1, float y,
                             int r, int g, int b, int a, float u0, float u1) {
        quadOnce(vc, pose, new float[]{(r0 - w0) * c0, y, (r0 - w0) * s0, (r0 + w0) * c0, y, (r0 + w0) * s0, (r1 + w1) * c1, y, (r1 + w1) * s1, (r1 - w1) * c1, y, (r1 - w1) * s1}, r, g, b, a, u0, u1);
    }

    /** A flat round glow, solid at the middle and clear at the rim, whatever the texture (a fan of triangles written both ways round). */
    private static void fan(VertexConsumer vc, PoseStack.Pose pose, float y, float rad, int r, int g, int b, int a) {
        if (a <= 2) return;
        int n = 32;
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            float x0 = rad * (float) Math.cos(a0), z0 = rad * (float) Math.sin(a0), x1 = rad * (float) Math.cos(a1), z1 = rad * (float) Math.sin(a1);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, x0, y, z0, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, x1, y, z1, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, x1, y, z1, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, x0, y, z0, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
        }
    }

    /** A flat glowing blob on the ground (the soft texture does the fading). */
    private static void disc(VertexConsumer vc, PoseStack.Pose pose, float y, float rad, int r, int g, int b, int a) {
        if (a <= 2) return;
        //? if >=1.21.2 {
        /*// no texture to give the disc its round, soft edge: a fan of triangles, solid at the middle and clear at the rim, written both ways round
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            float x0 = rad * (float) Math.cos(a0), z0 = rad * (float) Math.sin(a0), x1 = rad * (float) Math.cos(a1), z1 = rad * (float) Math.sin(a1);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, x0, y, z0, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, x1, y, z1, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
            v(vc, pose, x1, y, z1, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, x0, y, z0, 0.5f, 0.5f, r, g, b, 0);
            v(vc, pose, 0, y, 0, 0.5f, 0.5f, r, g, b, a);
        }
        if (true) return;
        *///?}
        float[] p = {-rad, y, -rad, rad, y, -rad, rad, y, rad, -rad, y, rad};
        for (int i = 0; i < 4; i++) { // full texture, whole square
            v(vc, pose, p[i * 3], p[i * 3 + 1], p[i * 3 + 2], i == 0 || i == 3 ? 0f : 1f, i < 2 ? 0f : 1f, r, g, b, a);
        }
        for (int i = 3; i >= 0; i--) {
            v(vc, pose, p[i * 3], p[i * 3 + 1], p[i * 3 + 2], i == 0 || i == 3 ? 0f : 1f, i < 2 ? 0f : 1f, r, g, b, a);
        }
    }

    /** Blocks of ribbon there are at least round a rider in the world, however low the ceiling: nearly two crossings. */
    private static final float LOOPS = 5.5f;

    /** The side of one pixel of the ribbons, in blocks: a sixteenth, as on the game's own textures. */
    private static final float PIXEL = 0.0625f;

    /**
     * The double helix: two ribbons crossing round the rider. Each is ten strands side by side, spread evenly over its width, and what a
     * strand looks like depends on how far out it lies: in the ribbon's heart they are smooth glowing lines, toward both edges they break
     * into square pixels, everywhere along the ribbon alike. It is one line that changes, not pixels laid over a line: a strand is cut in
     * columns a pixel wide, and {@code q} moves each column's corners, width, light and edge from a piece of the smooth line (0) to a whole
     * square on the pixel grid (1). Only the two ends break up entirely, and lose squares one by one instead of fading.
     * {@code grow} (0..1) is how much has unwound upward; {@code now} runs at a fifth of game ticks, so it turns and wanders slowly.
     * 16 blocks tall, a crossing every 3 blocks.
     * {@code top}: the ceiling, in blocks: they stop at it, and under a low one they wind closer, so there are still whole loops round the rider.
     * {@code half}: 0 all of it, -1 only what is behind the rider, 1 only what is in front of them (the void, where the rider is drawn in between).
     * {@code pass}: 0 the void (all added as light, on its dark background); in the world 2 draws the strands' bodies (blended, so they keep
     * their colour on a bright sky) and 1 their glow and cores.
     */
    private static void helix(VertexConsumer vc, PoseStack.Pose pose, float now, float grow, int pass, float top, int half) {
        boolean capped = top < 15.4f;
        top = Math.max(top, 1f);
        float squeeze = capped ? Math.max(1f, LOOPS / top) : 1f, full = capped ? top * squeeze + 0.6f : 16f; // y below runs along the unsqueezed ribbons; what is drawn is y / squeeze
        float rad = 1.15f, twist = -1.05f, dy = PIXEL / (rad * 1.05f), height = full * grow; // counter-clockwise seen from above, winding and turning (the footage)
        int n = (int) (height / dy);
        float[] cos = new float[n + 1], sin = new float[n + 1], ys = new float[n + 1], rs = new float[n + 1], qs = new float[n + 1];
        for (int rib = 0; rib < 2; rib++) {
            for (int i = 0; i <= n; i++) {
                float an = rib * (float) Math.PI + (-0.6f + i * dy) * twist - now * 0.3f;
                cos[i] = (float) Math.cos(an);
                sin[i] = (float) Math.sin(an);
            }
            for (int st = 0; st < 10; st++) {
                int seed = st + rib * 31, group = st % 3;
                float side = (st + 0.8f * (hash(seed, 71) - 0.5f)) / 4.5f - 1f, thick = hash(seed, 72), hue = hash(seed, 73);
                float line = (0.014f + 0.03f * thick * thick) * (pass != 0 ? 1.3f : EYES ? 2.2f : 1f); // a few thick strands among many thin ones; the void up to 1.21.1 wider, as its light is not added whole
                int sr, sg, sb;
                if (hue < 0.5f) { sr = 40; sg = 226; sb = 112; } else if (hue < 0.78f) { sr = 24; sg = 236; sb = 226; } else { sr = 150; sg = 255; sb = 226; } // emerald, cyan, pale
                for (int i = 0; i <= n; i++) {
                    float y = -0.6f + i * dy;
                    // the strands breathe together and apart, and the whole ribbon sways a little
                    float off = side * (0.8f + 0.2f * (float) Math.sin(y * 0.7f + st * 1.9f + now * 0.1f)) + 0.12f * (float) Math.sin(y * 0.4f + group * 2.1f + rib * 1.3f + now * 0.05f);
                    ys[i] = y / squeeze + 0.33f * off + 0.07f * (float) Math.sin(y * 1.3f + rib * 2f - now * 0.1f);
                    rs[i] = rad + 0.1f * off * (float) Math.cos(st * 1.7f);
                    qs[i] = Math.max(smooth((Math.abs(off) - 0.25f) / 0.35f), 1f - smooth((ends(y, height, capped, squeeze) - 0.3f) / 0.6f));
                }
                for (int i = 0, to; i < n; i = to) {
                    to = i + 1;
                    float q = qs[to];
                    if (q == 0f && to < n && qs[to + 1] == 0f) to++; // a plain piece of line needs only half the columns
                    float front = (sin[i] + sin[to]) * 0.5f, whole = Math.min(1f, grow * 3f) * ends(-0.6f + to * dy, height, capped, squeeze);
                    if (half != 0 && front > 0f != half > 0) continue;
                    if (q > 0.5f && hash(to * 13 + st, 97 + rib) > whole * 1.15f) continue;
                    float cell = (Math.round((ys[i] + ys[to]) * 0.5f / PIXEL - 0.5f) + 0.5f) * PIXEL, wd = Mth.lerp(q, line, PIXEL * 0.5f);
                    float y0 = Mth.lerp(q, ys[i], cell), y1 = Mth.lerp(q, ys[to], cell), r0 = Mth.lerp(q, rs[i], rad), r1 = Mth.lerp(q, rs[to], rad);
                    if (capped && Math.max(y0, y1) + wd > top) continue;
                    float[] p = {r0 * cos[i], y0 - wd, r0 * sin[i], r0 * cos[i], y0 + wd, r0 * sin[i], r1 * cos[to], y1 + wd, r1 * sin[to], r1 * cos[to], y1 - wd, r1 * sin[to]};
                    float tone = 1f - 0.3f * q * hash(to * 7 + st, 95), fade = whole * (half == 0 ? 1f : 0.75f + 0.25f * front), u = 0.5f * smooth(q * 1.6f); // squares have a hard edge and each its own shade; the far side of a loop is dimmer
                    int cr = (int) (sr * tone), cg = (int) (sg * tone), cb = (int) (sb * tone);
                    if (pass == 2) {
                        quadOnce(vc, pose, p, lighter(cr), lighter(cg), lighter(cb), (int) (Mth.lerp(q, 220f, 240f) * fade), u, 1f - u);
                        continue;
                    }
                    int glow = (int) ((pass == 0 ? 45 : 28) * fade), body = (int) (Mth.lerp(q, 150f, 215f) * fade), core = (int) ((pass == 0 ? 200 : 150) * (1f - q) * fade);
                    quad(vc, pose, widen(p, Mth.lerp(q, 2f, 1.2f)), lit(40, glow), lit(225, glow), lit(120, glow), glow, 0f, 1f);
                    if (pass == 0 && q > 0.9f) quadOnce(vc, pose, p, lit(cr, body), lit(cg, body), lit(cb, body), body, u, 1f - u);
                    else if (pass == 0) quad(vc, pose, p, lit(cr, body), lit(cg, body), lit(cb, body), body, u, 1f - u); // the void has no blended pass: the body is added as light too
                    // the core: narrower than the strand, so its coloured sides show; in the world the strand's own green made stronger, as anything paler reads white on a bright floor
                    if (core > 4) quad(vc, pose, widen(p, -0.25f), lit(pass == 0 ? cr + (255 - cr) / 3 : cr / 2, core), lit(cg, core), lit(pass == 0 ? cb + (255 - cb) / 3 : cb / 2, core), core, 0f, 1f);
                }
            }
        }
        if (pass == 2) adrift(vc, pose, now, grow, Math.min(top, height / squeeze - 0.6f));
    }

    /** How whole the ribbons are at y: 1 along them, down to 0 at the foot and at the upper end. */
    private static float ends(float y, float height, boolean capped, float squeeze) {
        return smooth((y + 0.6f) / 0.9f) * smooth((height - 0.6f - y) / (capped ? 0.5f * squeeze : 1.8f));
    }

    /** Small pale squares adrift round the world's ribbons, up to {@code reach} blocks, each tilted its own way and tumbling; they rise slowly and circle with the ribbons. */
    private static void adrift(VertexConsumer vc, PoseStack.Pose pose, float now, float grow, float reach) {
        float dir = -1f;
        float[] tilt = new float[6];
        for (int d = 0; d < 26 * reach; d++) {
            float up = hash(d, 61) + now * 0.012f * (0.5f + hash(d, 62)), y = (up - (float) Math.floor(up)) * reach;
            float an = hash(d, 63) * Mth.TWO_PI + dir * now * (0.1f + 0.15f * hash(d, 64)), rad = 0.7f + 1.5f * hash(d, 65), big = hash(d, 66), size = 0.014f + 0.026f * big * big;
            float x = rad * (float) Math.cos(an), z = rad * (float) Math.sin(an);
            int a = (int) (235 * Math.min(1f, grow * 3f) * smooth(y / 0.4f) * smooth((reach - y) / 0.4f));
            tilt(tilt, d, now * 5f, size);
            float ux = tilt[0], uy = tilt[1], uz = tilt[2], wx = tilt[3], wy = tilt[4], wz = tilt[5];
            quadOnce(vc, pose, new float[]{x - ux - wx, y - uy - wy, z - uz - wz, x + ux - wx, y + uy - wy, z + uz - wz, x + ux + wx, y + uy + wy, z + uz + wz, x - ux + wx, y - uy + wy, z - uz + wz}, 215, 255, 240, a, 0.5f, 0.5f);
        }
    }

    /** The two half-sides of flake {@code i}, {@code size} long, into {@code out} (x, y, z twice): a square tilted its own way, tumbling slowly ({@code time} in ticks). */
    private static void tilt(float[] out, int i, float time, float size) {
        float a = hash(i, 91) * Mth.TWO_PI + time * 0.05f * (hash(i, 92) - 0.5f), b = hash(i, 93) * Mth.TWO_PI + time * 0.12f * (hash(i, 94) - 0.5f), c = hash(i, 95) * Mth.TWO_PI + time * 0.1f * (hash(i, 96) - 0.5f);
        float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b), cc = (float) Math.cos(c), sc = (float) Math.sin(c);
        out[0] = size * ca * cb;
        out[1] = size * sa * cb;
        out[2] = -size * sb;
        out[3] = size * (ca * sb * sc - sa * cc);
        out[4] = size * (sa * sb * sc + ca * cc);
        out[5] = size * cb * sc;
    }

    /** A colour channel a quarter of the way to full. */
    private static int lighter(int c) {
        return c + (255 - c) / 4;
    }

    /**
     * Where a strand of a ribbon is at height y: {x, z, radial direction x, radial direction z}. The ribbons are not even: the angle
     * and radius wander a little along their length and drift in time, but the loops stay round and close, so they read as turning round the rider.
     */
    private static float[] strand(int rib, float y, float now, float offA, float offR, int st, float twist, float dir) {
        float an = rib * (float) Math.PI + y * twist + dir * now * 0.3f + offA + 0.07f * (float) Math.sin(y * 1.7f + st)
                + 0.05f * (float) Math.sin(y * 2.9f + st * 1.9f + rib) + 0.03f * (float) Math.sin(y * 5.3f + now * 0.25f + st * 3.7f);
        float rad = 1.15f + 0.09f * (float) Math.sin(y * 0.5f + now * 0.15f) + offR + 0.07f * (float) Math.sin(y * 1.3f + rib * 2f - now * 0.1f) + 0.03f * (float) Math.sin(y * 4.1f + st);
        float cx = (float) Math.cos(an), cz = (float) Math.sin(an);
        return new float[] {rad * cx, rad * cz, cx, cz};
    }

    /**
     * The Descend's landing (footage): long green strands, like the spiral's, sweep round the rider well out from the body, low on one side
     * and rising to about head height on the other, turning counter-clockwise; they unwind from the floor up, then fade from their tails,
     * with fine teal specks round them. Cyan near the floor, green higher up, a light core down each strand; nothing white.
     */
    private static void swirl(VertexConsumer vc, PoseStack.Pose pose, float age, float rad, int a, boolean body) {
        if (a <= 2 || age <= 0f) return;
        float grow = smooth(age / 6f), turn = -age * 0.09f;
        int n = 28;
        for (int st = 0; st < 9; st++) {
            float hi = hash(st, 81), r0 = rad * (1.25f + 0.45f * hash(st, 82)), rise = 1.1f + 0.8f * hi; // from the floor up to about head height
            float a0 = st * 0.7f + 2.4f * hash(st, 83) + turn * (0.8f + 0.4f * hash(st, 84)), span = 2.6f + 1.2f * hash(st, 85); // long sweeps, not closed rings
            float wd0 = 0.03f + 0.05f * hash(st, 86), tail = smooth((age - 10f - 4f * hash(st, 87)) / 7f); // the tail end goes first
            boolean cyan = hash(st, 88) < 0.15f;
            float[] q = new float[12];
            for (int i = 0; i < n; i++) {
                float f0 = (float) i / n * grow, f1 = (float) (i + 1) / n * grow, fm = (f0 + f1) * 0.5f;
                if (fm < tail) continue;
                for (int e = 0; e < 2; e++) {
                    float f = e == 0 ? f0 : f1, an = a0 + span * f, rr = r0 * (1f - 0.18f * f) + 0.06f * (float) Math.sin(f * 9f + st);
                    float y = 0.04f + rise * (float) Math.pow(f, 1.3) + 0.05f * (float) Math.sin(f * 7f + age * 0.3f + st), wd = wd0 * (float) Math.pow(Math.sin(f * Math.PI), 0.6);
                    float cx = (float) Math.cos(an), cz = (float) Math.sin(an);
                    // the width stands up, leaning out a little, so the strand shows from above and from the side
                    float x = rr * cx, z = rr * cz, ox = 0.45f * cx * wd, oy = 0.9f * wd, oz = 0.45f * cz * wd;
                    if (e == 0) { q[0] = x - ox; q[1] = y - oy; q[2] = z - oz; q[3] = x + ox; q[4] = y + oy; q[5] = z + oz; }
                    else { q[9] = x - ox; q[10] = y - oy; q[11] = z - oz; q[6] = x + ox; q[7] = y + oy; q[8] = z + oz; }
                }
                float k = cyan ? 0.2f : smooth((fm - 0.02f) / 0.2f), fade = a / 255f * smooth((fm - tail) / 0.12f) * Math.min(1f, (1f - fm) * 8f + 0.2f);
                int cr = (int) Mth.lerp(k, 20f, 40f), cg = (int) Mth.lerp(k, 235f, 230f), cb = (int) Mth.lerp(k, 230f, 110f);
                if (body) { // the strand's colour: deeper green, cyan at the floor
                    quadOnce(vc, pose, widen(q, 0.4f), (int) Mth.lerp(k, 20f, 25f), (int) Mth.lerp(k, 200f, 185f), (int) Mth.lerp(k, 190f, 70f), (int) (235 * fade), 0f, 1f);
                    continue;
                }
                quad(vc, pose, widen(q, 2.2f), cr / 2, cg, cb / 2, (int) (22 * fade), 0f, 1f); // its glow, faint (added light turns pale on a bright floor)
                quad(vc, pose, widen(q, -0.5f), cr + (255 - cr) / 5, cg, cb + (255 - cb) / 5, (int) (120 * fade), 0f, 1f); // a narrow light core; the colour comes from the blended body
            }
        }
        if (body) return;
        for (int d = 0; d < 160; d++) { // fine teal specks drifting round the strands
            int st = d % 9;
            float f = hash(d, 91) * grow, hi = hash(st, 81), r0 = rad * (1.25f + 0.45f * hash(st, 82)) * (1f - 0.18f * f) + (hash(d, 92) - 0.5f) * 0.5f;
            float an = st * 0.7f + 2.4f * hash(st, 83) + age * -0.09f * (0.8f + 0.4f * hash(st, 84)) + (2.6f + 1.2f * hash(st, 85)) * f;
            float y = 0.04f + (1.1f + 0.8f * hi) * (float) Math.pow(f, 1.3) + (hash(d, 93) - 0.3f) * 0.4f + age * 0.01f, size = 0.012f + 0.014f * hash(d, 94);
            float x = r0 * (float) Math.cos(an), z = r0 * (float) Math.sin(an);
            int sa = (int) (a * 0.8f * (0.5f + 0.5f * (float) Math.sin(age * 0.6f + d * 1.7f)) * (1f - smooth((age - 12f - 6f * hash(d, 95)) / 6f)));
            if (sa > 2) quad(vc, pose, new float[]{x - size, y - size, z, x + size, y - size, z, x + size, y + size, z, x - size, y + size, z}, 30, 255, 200, sa, 0.3f, 0.7f);
        }
    }

    // ------------------------------------------------------------------------------------------------ HUD

    /** Screen-space effects of the rider's own ride (the void, and the fades after it); called once under the HUD and once over it. */
    public static void hud(GuiGraphics g, float partial, boolean belowHud) {
        Minecraft mc = Minecraft.getInstance();
        RideClient.State s = sync(mc);
        float c = clk();
        int w = g.guiWidth(), h = g.guiHeight();
        if (s == null && !voidOn) return;
        Matrix4f m = com.botwclimb.client.GuiShapes.pose(g);
        if (voidOn) {
            if (!belowHud) return; // the void is drawn under the HUD
            float age = c - voidClk;
            if (voidAngleFor != voidClk) { // a new void: carry on from the world's turn
                voidAngleFor = voidClk;
                voidAngle = mc.player == null ? 0f : spin(mc.player.getId(), 0f);
                voidAngleClk = c;
            }
            voidAngleClk = c;
            drawVoid(g, m, w, h, age, c);
            voidHelix(g, mc, w, h, c, age, -1); // the Descend has the helix too (footage)
            if (mc.player != null) rider(g, mc, w, h, partial);
            voidHelix(g, mc, w, h, c, age, 1); // the near half of each loop passes in front of the rider, so it winds round them
            flakes(shapes(g), m, w, h, c, FLAKES, FLAKES + FLAKES_NEAR);
            //? if >=1.21.6
            /*com.botwclimb.client.GuiShapes.end();*/
            //? if <1.21.6
            g.flush();
            return;
        }
        if (s == null || belowHud) return;
        float tp = c - phaseClk, after = c - cutClk;
        float dim = 0f, haze = 0f, tint = 0f, flash = 0f;
        switch (s.phase()) {
            case 1 -> dim = s.kind() == 1 ? 0.15f * smooth((tp - 17f) / 17f) : 0f; // a Descend's scene darkens a little while the marker opens; going up nothing darkens
            case 2 -> dim = s.kind() == 1 ? 0.15f : 0f;
            default -> { }
        }
        if (cutClk > 0 && after < 60f) { // back in the world: a pale haze that thins out, over a lasting green tint
            if (s.kind() == 0) {
                haze = 0.4f * (1f - smooth(after / 8f)); // a short pale haze; the lasting green tint it once left behind read as a stray overlay
            } else {
                flash = 0.35f * (1f - smooth(after / 5f));
            }
        }
        if (dim > 0.002f) g.fill(0, 0, w, h, argb((int) (dim * 255), 0, 12, 10));
        if (haze > 0.002f) g.fillGradient(0, 0, w, h, argb((int) (haze * 255), 200, 235, 205), argb((int) (haze * 200), 170, 220, 190));
        if (tint > 0.002f) g.fill(0, 0, w, h, argb((int) (tint * 255), 50, 120, 80));
        if (flash > 0.002f) g.fill(0, 0, w, h, argb((int) (flash * 255), 150, 255, 235));
    }

    private static int argb(int a, int r, int g, int b) {
        return Mth.clamp(a, 0, 255) << 24 | r << 16 | g << 8 | b;
    }

    private static float hash(int i, int salt) {
        int n = i * 73856093 ^ salt * 19349663;
        n = (n << 13) ^ n;
        return ((n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff) / (float) 0x7fffffff;
    }

    /** One screen quad with a colour at each corner. The gui type culls back faces, so the corners are written counter-clockwise whichever way they were given. */
    private static void tri(VertexConsumer vc, Matrix4f m, float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2, float x3, float y3, int c3) {
        //? if >=1.21.6 {
        /*com.botwclimb.client.GuiShapes.quad(x0, y0, c0, x1, y1, c1, x2, y2, c2, x3, y3, c3);
        if (true) return;
        *///?}
        float area = x0 * y1 - x1 * y0 + x1 * y2 - x2 * y1 + x2 * y3 - x3 * y2 + x3 * y0 - x0 * y3;
        if (area <= 0) { // the order vanilla's own fills use: top-left, bottom-left, bottom-right, top-right
            vc.addVertex(m, x0, y0, 0).setColor(c0);
            vc.addVertex(m, x1, y1, 0).setColor(c1);
            vc.addVertex(m, x2, y2, 0).setColor(c2);
            vc.addVertex(m, x3, y3, 0).setColor(c3);
        } else {
            vc.addVertex(m, x3, y3, 0).setColor(c3);
            vc.addVertex(m, x2, y2, 0).setColor(c2);
            vc.addVertex(m, x1, y1, 0).setColor(c1);
            vc.addVertex(m, x0, y0, 0).setColor(c0);
        }
    }

    /** A soft elliptical blob, brightest at its middle and gone at its edge. */
    private static void radial(VertexConsumer vc, Matrix4f m, float cx, float cy, float rx, float ry, int colour) {
        int edge = colour & 0x00FFFFFF, n = 20;
        for (int i = 0; i < n; i++) {
            double a0 = i * 2 * Math.PI / n, a1 = (i + 1) * 2 * Math.PI / n;
            tri(vc, m, cx, cy, colour, cx + rx * (float) Math.cos(a0), cy + ry * (float) Math.sin(a0), edge, cx + rx * (float) Math.cos(a1), cy + ry * (float) Math.sin(a1), edge, cx, cy, colour);
        }
    }

    /** A band of light that is brightest down its middle and fades to nothing at both sides (no hard edges). */
    private static void softColumn(VertexConsumer vc, Matrix4f m, float cx, float half, int h, int colour) {
        int edge = colour & 0x00FFFFFF;
        tri(vc, m, cx - half, 0, edge, cx, 0, colour, cx, h, colour, cx - half, h, edge);
        tri(vc, m, cx, 0, colour, cx + half, 0, edge, cx + half, h, edge, cx, h, colour);
    }

    /** The buffer the void's flat shapes go in. */
    private static VertexConsumer shapes(GuiGraphics g) {
        //? if >=1.21.6 {
        /*VertexConsumer vc = null; // the shapes are collected and handed to the GUI as one element (GuiShapes)
        com.botwclimb.client.GuiShapes.begin(g);
        *///?} else {
        //? if <1.21.2 {
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui()); // the buffer this GuiGraphics draws with: ImmediatelyFast's HUD batching swaps it, and quads put in the vanilla one were left unflushed (no void behind the rider)
        //?} else {
        /*VertexConsumer vc = Minecraft.getInstance().renderBuffers().bufferSource().getBuffer(RenderType.gui()); // the buffer the GUI itself draws with
        *///?}
        //?}
        return vc;
    }

    /** White squares adrift in the void: so many behind the rider, and a few near ones that pass in front of them. */
    private static final int FLAKES = 420, FLAKES_NEAR = 36;

    /** The void's flakes from..to: solid white squares, each tilted its own way and tumbling, streaming past (down going up, up coming home), the bigger ones faster. */
    private static void flakes(VertexConsumer vc, Matrix4f m, int w, int h, float time, int from, int to) {
        float dir = kind == 1 ? -1f : 1f;
        float[] t = new float[6];
        for (int i = from; i < to; i++) {
            float big = hash(i, 4), near = big * big * big;
            float drift = hash(i, 2) + dir * time * 0.026f * (kind == 1 ? 2.4f : 1f) * (0.6f + 0.3f * hash(i, 3) + 0.7f * near); // measured: they cross about 0.6 screens a second
            float x = hash(i, 1) * w + (float) Math.sin(time * 0.03f + i) * h * 0.012f, y = (drift - (float) Math.floor(drift)) * h * 1.04f - h * 0.02f;
            tilt(t, i, time, h * (0.0026f + 0.0078f * near));
            int c = argb((int) (170 + 85 * hash(i, 8)), (int) (190 + 45 * hash(i, 7)), 255, 246);
            tri(vc, m, x - t[0] - t[3], y - t[1] - t[4], c, x + t[0] - t[3], y + t[1] - t[4], c, x + t[0] + t[3], y + t[1] + t[4], c, x - t[0] + t[3], y - t[1] + t[4], c);
        }
    }

    /** The void: dark teal, a burst at the cut (spikes rising from below going up, drips hanging from above coming home), soft light, stars, the double helix. */
    private static void drawVoid(GuiGraphics g, Matrix4f m, int w, int h, float age, float time) {
        // base: black at the cut, teal within 7 ticks (footage: (0,70,60) at rest)
        float bk = smooth(age / 7f), dir = kind == 1 ? -1f : 1f;
        // everything is raw quads in one buffer, drawn in this order (no fills: they may or may not flush the buffer, and the order must be certain)
        VertexConsumer vc = shapes(g);
        int base = argb(255, 0, (int) (bk * 44), (int) (bk * 40));
        tri(vc, m, 0, 0, base, w, 0, base, w, h, base, 0, h, base);
        float cx = w / 2f;
        // darker toward the edges
        int shade = argb(150, 0, 10, 9), none0 = argb(0, 0, 10, 9);
        tri(vc, m, 0, 0, shade, w * 0.3f, 0, none0, w * 0.3f, h, none0, 0, h, shade);
        tri(vc, m, w, 0, shade, w * 0.7f, 0, none0, w * 0.7f, h, none0, w, h, shade);
        softColumn(vc, m, cx, w * 0.2f, h, argb(70, 40, 230, 170));
        for (int i = 0; i < 9; i++) { // faint streaks of light drifting in the column
            float x = cx + (hash(i, 41) - 0.5f) * w * 0.34f + (float) Math.sin(time * 0.02f + i) * w * 0.01f, hw = w * (0.012f + 0.03f * hash(i, 42));
            softColumn(vc, m, x, hw, h, argb((int) (18 + 30 * hash(i, 43)), 70, 255, 200));
        }
        float burst = 1f - smooth(age / 9f);
        if (burst > 0.01f) softColumn(vc, m, cx, w * 0.3f, h, argb((int) (160 * burst), 90, 255, 220));
        flakes(vc, m, w, h, time, 0, FLAKES);
        // the burst at the cut, as in the footage: a bright blob of light at the middle, black smoke between the flames, and a dense
        // crowd of thin jagged flames along the edge the rider is leaving from (the bottom going up, the top coming home), which
        // shrink back and slide away over about a second
        float blob = 1f - smooth(age / 7f);
        if (blob > 0.01f) radial(vc, m, cx, h * (kind == 1 ? 0.7f : 0.25f), w * 0.2f, h * 0.35f, argb((int) (230 * blob), 190, 255, 240));
        float smoke = 1f - smooth((age - 1f) / 6f);
        if (smoke > 0.01f) {
            for (int i = 0; i < 10; i++) {
                float x = (i < 5 ? 0.04f + 0.2f * hash(i, 51) : 0.76f + 0.2f * hash(i, 51)) * w, y = h * (0.35f + 0.4f * hash(i, 52));
                radial(vc, m, x, y, w * (0.05f + 0.06f * hash(i, 53)), h * (0.08f + 0.1f * hash(i, 54)), argb((int) (215 * smoke), 0, 10, 8));
            }
        }
        float shrink = 1f - smooth((age - 3f) / 16f);
        if (shrink > 0.01f) {
            boolean top = kind == 1;
            float slide = age * h * 0.03f; // the flames slide away from the edge they stand on
            for (int i = 0; i < 64; i++) {
                float side = hash(i, 11), x = (side < 0.5f ? side * 0.62f : 1f - (1f - side) * 0.62f) * w; // crowded toward both sides, clear in the middle
                float bw = w * (0.004f + 0.009f * hash(i, 12)), len = h * (0.12f + 0.5f * hash(i, 13)) * shrink;
                float yb = top ? -slide : h + slide, sgn = top ? 1f : -1f; // sgn: which way the flame points
                int a = (int) (235 * Math.min(1f, shrink * 1.4f));
                int bright = argb(a, 120, 255, 200), tip = argb(0, 150, 255, 225);
                tri(vc, m, x - bw, yb, bright, x + bw, yb, bright, x + bw * 0.12f + bw * 0.5f * (hash(i, 14) - 0.5f), yb + sgn * len, tip, x - bw * 0.12f, yb + sgn * len, tip);
                float x2 = x + bw * (hash(i, 15) - 0.5f) * 3f, len2 = len * 0.55f; // a shorter second flame leaning off the first, so the edge is jagged
                tri(vc, m, x2 - bw * 0.7f, yb, bright, x2 + bw * 0.7f, yb, bright, x2 + bw * 0.1f, yb + sgn * len2, tip, x2 - bw * 0.1f, yb + sgn * len2, tip);
            }
        }
        //? if >=1.21.6
        /*com.botwclimb.client.GuiShapes.end();*/
    }

    /** The void's spiral, to the rider's own scale: the half behind them ({@code half} -1) or the half in front (1). */
    private static void voidHelix(GuiGraphics g, Minecraft mc, int w, int h, float time, float age, int half) {
        float dir = kind == 1 ? -1f : 1f;
        PoseStack ps = new PoseStack();
        ps.translate(0, 0, -7f);
        ps.scale(VOID_SCALE * 1.12f, VOID_SCALE, VOID_SCALE * 1.12f); // a little wider than in the world, so close up it still leaves room round the rider
        ps.translate(0, -8.5f + dir * Math.min(age * 0.012f, 3f), 0); // 17 blocks long, about 8 of them on the screen; it creeps the way the rider travels, never far enough to show an end
        //? if >=1.21.6
        /*drawHelixFlat(g, w, h, time, ps, half);*/
        //? if <1.21.6
        g.flush();
        //? if <1.21.6
        drawHelix3d(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), time, ps, half);
    }

    /** Units per block of the void's spiral: at 7 units from its camera, a block of it is as big on the screen as a block of the rider (the world's 0.9375 included). */
    private static final float VOID_SCALE = 2.07f;

    //? if >=1.21.6 {
    /*// From 1.21.6 the GUI is drawn in one go after the screens, with no way to swap in a 3D projection, so the helix is projected by hand:
    // the quads it writes are caught here, turned into screen positions with the same 70 degree camera, and handed to the GUI as flat shapes.
    private static final class Flat implements VertexConsumer {
        private final float w, h, focal;
        private final float[] sx = new float[4], sy = new float[4];
        private final int[] col = new int[4];
        private final boolean[] ok = new boolean[4];
        private float px, py;
        private boolean pok;
        private int n, quads;

        Flat(float w, float h) {
            this.w = w;
            this.h = h;
            this.focal = (float) (1.0 / Math.tan(Math.toRadians(35)));
        }

        public VertexConsumer addVertex(float x, float y, float z) {
            pok = z < -0.05f; // the camera looks down -z; nothing behind or on it is drawn
            if (pok) {
                px = w * 0.5f * (1f + x * focal / -z / (w / h));
                py = h * 0.5f * (1f - y * focal / -z);
            }
            return this;
        }

        public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor(Mth.clamp(a, 0, 255) << 24 | r << 16 | g << 8 | b);
        }

        public VertexConsumer setColor(int argb) {
            sx[n] = px;
            sy[n] = py;
            ok[n] = pok;
            col[n] = argb;
            if (++n == 4) {
                n = 0;
                if ((quads++ & 1) == 0 && ok[0] && ok[1] && ok[2] && ok[3]) { // every quad is written twice, once each way round: keep one
                    com.botwclimb.client.GuiShapes.quad(sx[0], sy[0], col[0], sx[1], sy[1], col[1], sx[2], sy[2], col[2], sx[3], sy[3], col[3]);
                }
            }
            return this;
        }

        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setUv3(float u, float v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
        public VertexConsumer setLineWidth(float width) { return this; }
    }

    private static void drawHelixFlat(GuiGraphics g, int w, int h, float time, PoseStack ps, int half) {
        com.botwclimb.client.GuiShapes.begin(g);
        helix(new Flat(w, h), ps.last(), time * 0.3f, 1.1f, 0, 99f, half); // the same spiral as in the world before the cut
        com.botwclimb.client.GuiShapes.end();
    }
    *///?}

    /**
     * The same 3D double helix as in the world, put into the void: drawn with its own perspective camera 7 blocks away (the
     * flat gui projection is swapped for it and put back). {@code half}: the part behind the rider (-1) or in front of them (1).
     */
    private static void drawHelix3d(Minecraft mc, int w, int h, float time, PoseStack ps, int half) {
        com.mojang.blaze3d.systems.RenderSystem.backupProjectionMatrix();
        //? if >=1.21.6 {
        /*// this version has no way to swap the projection from here: the helix is not drawn on it (see hud)
        *///?} else if >=1.21.2 {
        /*com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new Matrix4f().perspective((float) Math.toRadians(70), (float) w / h, 0.05f, 100f), com.mojang.blaze3d.ProjectionType.PERSPECTIVE);
        *///?} else {
        com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new Matrix4f().perspective((float) Math.toRadians(70), (float) w / h, 0.05f, 100f), com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        //?}
        var mv = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.identity();
        //? if >=1.21.6 {
        /*// nothing to clear here
        *///?} else if >=1.21.5 {
        /*com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(mc.getMainRenderTarget().getDepthTexture(), 1.0); // the world's depth must not hide it
        *///?} else if >=1.21.2 {
        /*com.mojang.blaze3d.systems.RenderSystem.clear(256); // the world's depth must not hide it
        *///?} else {
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        com.mojang.blaze3d.systems.RenderSystem.clear(256, Minecraft.ON_OSX); // the world's depth must not hide it
        //?}
        com.botwclimb.client.Buffers buffers = com.botwclimb.client.ClientCompat.immediateBuffers(mc);
        VertexConsumer vc = buffers.getBuffer(glow());
        helix(vc, ps.last(), time * 0.3f, 1.1f, 0, 99f, half); // the same spiral as in the world before the cut
        buffers.endBatch(glow());
        mv.popMatrix();
        //? if <1.21.2
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        com.mojang.blaze3d.systems.RenderSystem.restoreProjectionMatrix();
    }

    /** The rider, tumbling in the middle of the helix (the real model, drawn small on the HUD). */
    private static void rider(GuiGraphics g, Minecraft mc, int w, int h, float partial) {
        var p = mc.player;
        float yBody = p.yBodyRot, yBodyO = p.yBodyRotO, yHead = p.yHeadRot, yHeadO = p.yHeadRotO, yRot = p.getYRot(), yRotO = p.yRotO, xRot = p.getXRot(), xRotO = p.xRotO;
        int hurt = p.hurtTime;
        try {
            drawingHud = true;
            // as the world showed them: seen from behind (the camera rides behind the rider), but closer, and the same turning, carried on from where the world left it; nothing but the turn changes
            p.yBodyRot = p.yBodyRotO = p.yHeadRot = p.yHeadRotO = 0f;
            p.setYRot(0f);
            p.yRotO = 0f;
            p.setXRot(0f);
            p.xRotO = 0f;
            p.hurtTime = 0; // no red flash
            float fall = clk() - voidClk; // a Descend's rider turns about their own axis as they fall, about a turn in 0.9 s, upright: no tilt or sway to the sides
            float size = h * RIDER_SIZE * (kind == 1 ? 1.1f : 1f); // the Descend's raised knee makes the figure shorter: drawn a tenth bigger it matches the rider going up
            Quaternionf rot = kind == 1 ? new Quaternionf().rotateZ((float) Math.PI).rotateY(fall * HOME_TURN)
                    : diveRotation(clk() - voidClk); // going up: no turn, they dive
            //? if >=1.21.9 {
            /*var dispatcher = mc.getEntityRenderDispatcher();
            var state = dispatcher.getRenderer(p).createRenderState(p, 1.0f);
            state.lightCoords = 15728880;
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.setRenderData(com.botwclimb.client.RenderData.HUD, Boolean.TRUE);
            if (state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState living) {
                living.bodyRot = 0f;
                living.yRot = 0f;
                living.xRot = 0f;
                living.boundingBoxWidth /= living.scale;
                living.boundingBoxHeight /= living.scale;
                living.scale = 1f;
            }
            g.submitEntityRenderState(state, size, new Vector3f(0, p.getBbHeight() / 2f + 0.0625f, 0), rot, null, 0, 0, w, h);
            *///?} else if >=1.21.6 {
            /*InventoryScreen.renderEntityInInventory(g, 0, 0, w, h, size, new Vector3f(0, p.getBbHeight() / 2f + 0.0625f, 0), rot, null, p);
            *///?} else {
            // the footage: in the void the rider is washed in the spiral's green light (no warp)
            float cyY = riderY(h, fall);
            g.pose().pushPose();
            // the spiral's light: one green light that circles the rider with the ribbons (see hudLight). Each face of the body shines as
            // it turns toward it and falls into shadow as it turns away, like the glint on a shield; the colour is pushed past white so the
            // lit faces flash and the others stay dark.
            Vector3f mid = new Vector3f(0, p.getBbHeight() / 2f + 0.0625f, 0);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.55f, 1.15f, 0.8f, 1f); // past white only where both lamps meet a face
            InventoryScreen.renderEntityInInventory(g, w * 0.5f, cyY, size, mid, rot, null, p);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            g.pose().popPose();
            //?}
        } catch (RuntimeException e) {
            // the model is a nicety; the void works without it
        } finally {
            p.yBodyRot = yBody; p.yBodyRotO = yBodyO; p.yHeadRot = yHead; p.yHeadRotO = yHeadO;
            p.setYRot(yRot); p.yRotO = yRotO; p.setXRot(xRot); p.xRotO = xRotO;
            p.hurtTime = hurt;
            drawingHud = false;
        }
    }

    // ------------------------------------------------------------------------------------------------ ticks and camera

    /** Sounds already played, by rider, ride and moment, so each plays once however the ticks fall. */
    private static final java.util.Set<String> PLAYED = new java.util.HashSet<>();
    private static boolean voidWas;
    /** When the ascent's rumble started (wall clock, ticks). */
    private static float shakeClk = -1e9f;
    /** Ascend: the rider's head was against the ceiling at the last tick. */
    private static boolean touched;
    /** The camera's jolt with the rumble, measured frame by frame on the footage (ascent.mp4 2.33 - 2.64 s): where the picture sits, as a share of the screen height (positive is down), 60 a second. */
    private static final float[] SHAKE = {0f, 0.054f, 0.059f, 0.051f, 0.036f, 0.020f, 0.005f, 0.016f, 0.031f, 0.043f, 0.053f, 0.053f, 0.032f, 0.009f, -0.021f, -0.023f, -0.014f, -0.009f, -0.001f, 0f};

    /** A short ride: degrees the view tilts up after the rider as their kick takes them into the ceiling, and back down as they come out on top. */
    private static float follow() {
        Minecraft mc = Minecraft.getInstance();
        RideClient.State s = mc.player == null ? null : RideClient.get(mc.player.getId());
        if (s == null || !s.brief() || mc.level == null) return 0f;
        float tp = since(mc.level, com.botwclimb.client.ClientCompat.partialTick(), s.phaseSince());
        if (s.phase() == 2) return -14f * smooth((tp - CUT_UP + 16f) / 15f);
        return s.phase() == 5 ? -14f * (1f - smooth(tp / 12f)) : 0f;
    }

    /** Degrees to add to the camera's pitch now: the picture moves down by SHAKE's share of the screen when the camera looks up by that share of the field of view. */
    public static float shake() {
        float i = (clk() - shakeClk) * 3f; // ticks to 60ths of a second
        if (i < 0f || i >= SHAKE.length - 1) return follow();
        int k = (int) i;
        return follow() - Mth.lerp(i - k, SHAKE[k], SHAKE[k + 1]) * Minecraft.getInstance().options.fov().get();
    }

    /**
     * The ride's sounds, the user's recordings timed to the footage. Going up: the void (heard by the rider, who alone sees it), then
     * the touch-down and jump. Coming home: the rider hears one recording from just before the void to the landing; others hear its landing.
     */
    public static void sounds(Minecraft mc) {
        sync(mc);
        if (mc.level == null) return;
        // going up the recording starts as the rider stops dead, 24 ticks before the cut: its rumble is the hit before passing through, with the camera's jolt, and its second swell (1.3 s in) the entry into the void
        RideClient.State own = mc.player == null ? null : RideClient.get(mc.player.getId());
        boolean rumble = false;
        if (own != null && own.rising()) { // an Ascend: when the head meets the ceiling, a tick later so that the picture (drawn between ticks) has got there too, never before
            boolean touching = com.botwclimb.common.ascend.Ascend.headroom(mc.player, 1) < 0.01;
            rumble = touching && touched && clk() - phaseClk >= SWIM_AT - 4 || clk() - phaseClk >= SWIM_AT + 10;
            touched = touching;
        } else touched = false;
        if (kind == 0 && (rumble || voidOn) && PLAYED.add("up:" + rideSince)) {
            hear(mc, own != null && own.brief() ? VOID_UP_BRIEF : com.botwclimb.BotwClimb.SOUND_RIDE_VOID_UP.get());
            shakeClk = clk();
        }
        if ((phase == 2 || voidOn) && kind == 1 && PLAYED.add("down:" + rideSince)) hear(mc, com.botwclimb.BotwClimb.SOUND_RIDE_VOID.get()); // coming home the recording starts as the rider starts turning in the marker, before the cut into the void
        voidWas = voidOn;
        if (PLAYED.size() > 256) PLAYED.clear();
        long now = mc.level.getGameTime();
        for (var e : RideClient.all().entrySet()) {
            Entity who = mc.level.getEntity(e.getKey());
            RideClient.State s = e.getValue();
            if (who == null) continue;
            long t = now - s.since(), tp = now - s.phaseSince();
            if (s.kind() == 0) {
                if (s.phase() == 5) { // the recording of the touch-down and jump (cut before its chime), then the swirls get the landing slashes of the way home, as their burst rises
                    if (who != mc.player) at(mc, who, s, "arrive", tp, 19, com.botwclimb.BotwClimb.SOUND_RIDE_ARRIVE.get(), 1f); // others: a mono copy placed at the rider
                    else if (tp >= 19 && tp < 23 && PLAYED.add(who.getId() + ":" + s.since() + ":arrive")) hear(mc, com.botwclimb.BotwClimb.SOUND_RIDE_ARRIVE_RIDER.get()); // the rider: in stereo, as recorded
                    if (who != mc.player) at(mc, who, s, "land", tp, (long) LANDS, com.botwclimb.BotwClimb.SOUND_RIDE_LAND.get(), 1f);
                    else if (tp >= LANDS && tp < LANDS + 4 && PLAYED.add(who.getId() + ":" + s.since() + ":land")) hear(mc, com.botwclimb.BotwClimb.SOUND_RIDE_LAND_RIDER.get());
                }
            } else if (s.phase() == 5) { // the recording's landing slashes, as the slashes rise on the ground (once the turn has stopped)
                if (who != mc.player) at(mc, who, s, "land", tp, (long) SPIN_STOP, com.botwclimb.BotwClimb.SOUND_RIDE_LAND.get(), 1f); // others: a mono copy placed at the rider
                else if (tp >= SPIN_STOP && tp < SPIN_STOP + 4 && PLAYED.add(who.getId() + ":" + s.since() + ":land")) hear(mc, com.botwclimb.BotwClimb.SOUND_RIDE_LAND_RIDER.get());
            }
        }
    }

    private static net.minecraft.client.resources.sounds.SoundInstance riderSound;
    /** A short ride's cut of the void's recording: the rumble and the swell of passing through, gone before the void's hum. Not registered: only this client plays it. */
    private static final net.minecraft.sounds.SoundEvent VOID_UP_BRIEF = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.botwclimb.BotwClimb.MOD_ID, "ride_void_up_brief"));

    /** The rider's own ride sound: not placed in the world and not tied to the player. */
    private static void hear(Minecraft mc, net.minecraft.sounds.SoundEvent sound) {
        if (RECORDING) com.mojang.logging.LogUtils.getLogger().info("ride sound {} at frame {} volume {}", net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(sound), com.botwclimb.dev.AutoShots.frame(), 1f);
        riderSound = new net.minecraft.client.resources.sounds.AbstractSoundInstance(sound, net.minecraft.sounds.SoundSource.PLAYERS, mc.level.getRandom()) {{
            relative = true;
            attenuation = net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE;
        }};
        mc.getSoundManager().play(riderSound);
        // straight to the speakers as recorded: OpenAL would otherwise spread the two channels as virtual speakers, or through HRTF if it is forced on in alsoft.ini
        var handle = ((com.botwclimb.mixin.SoundEngineAccess) ((com.botwclimb.mixin.SoundManagerAccess) mc.getSoundManager()).botwclimb$engine()).botwclimb$channels().get(riderSound);
        if (handle != null) handle.execute(ch -> org.lwjgl.openal.AL10.alSourcei(((com.botwclimb.mixin.AlSourceAccess) ch).botwclimb$source(), org.lwjgl.openal.SOFTDirectChannels.AL_DIRECT_CHANNELS_SOFT, org.lwjgl.openal.AL10.AL_TRUE));
    }

    private static void at(Minecraft mc, Entity who, RideClient.State s, String name, long ticks, long when, net.minecraft.sounds.SoundEvent sound, float volume) {
        if (ticks >= when && ticks < when + 4 && PLAYED.add(who.getId() + ":" + s.since() + ":" + name)) play(mc, who, sound, volume);
    }

    /** A sound that follows the rider (they move fast and far in a ride). */
    private static void play(Minecraft mc, Entity who, net.minecraft.sounds.SoundEvent sound, float volume) {
        if (RECORDING) com.mojang.logging.LogUtils.getLogger().info("ride sound {} at frame {} volume {}", net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(sound), com.botwclimb.dev.AutoShots.frame(), volume); // to lay the sounds under the recorded video
        mc.getSoundManager().play(new net.minecraft.client.resources.sounds.EntityBoundSoundInstance(sound, net.minecraft.sounds.SoundSource.PLAYERS, volume, 1f, who, mc.level.getRandom().nextLong()));
    }

    /** Once per client tick, for anything that has to be stepped (particles, changes to what the rider sees of the world). */
    public static void tick(Minecraft mc) {
        sync(mc);
        if (mc.level == null) return;
        var rand = mc.level.getRandom();
        long now = mc.level.getGameTime();
        for (var e : RideClient.all().entrySet()) {
            Entity who = mc.level.getEntity(e.getKey());
            RideClient.State s = e.getValue();
            if (who == null) continue;
            float t = now - s.since(), tp = now - s.phaseSince();
            double x = who.getX(), y = who.getY(), z = who.getZ();
            boolean home = s.kind() == 1;
            if (!home && s.phase() >= 4 && who instanceof net.minecraft.world.entity.LivingEntity le) { // arriving: crouch and jump the way they look, not where the body last pointed
                le.yBodyRot = le.yBodyRotO = le.yHeadRot = le.yHeadRotO = le.getYRot(); // the view's direction: after the move the head's turn can be stale
            }
            switch (s.phase()) {
                case 1 -> {
                    if (t > 4f) { // green sparks winding up the rider, and cyan motes rising from the feet
                        for (int i = 0; i < 1 + (int) (t / 14f); i++) {
                            double an = t * 0.5 + i * 2.1, r = 0.6 + 0.2 * rand.nextDouble();
                            mc.level.addParticle(dust(0.3f, 1f, 0.5f), x + Math.cos(an) * r, y + (t * 0.05 + i * 0.3) % 2.0, z + Math.sin(an) * r, 0, 0.03, 0);
                        }
                        if (t % 2 == 0) {
                            double an = rand.nextDouble() * 6.283, r = 0.3 + rand.nextDouble() * 1.0;
                            mc.level.addParticle(dust(0.3f, 0.95f, 1f), x + Math.cos(an) * r, y + 0.1, z + Math.sin(an) * r, 0, 0.05, 0);
                        }
                    }
                }
                case 2 -> {
                    if (!home && tp < CUT_UP) {
                        for (int i = 0; i < 3; i++) {
                            double an = rand.nextDouble() * 6.283;
                            mc.level.addParticle(dust(0.35f, 1f, 0.9f), x + Math.cos(an) * 1.2, y + rand.nextDouble() * 2.0, z + Math.sin(an) * 1.2, 0, 0.1, 0);
                        }
                    }
                }
                case 5 -> {
                    for (int i = 0; i < 3 && tp < 12f && !home; i++) { // a Descend's landing has its own specks
                        double an = rand.nextDouble() * 6.283, r = 0.3 + rand.nextDouble() * 0.8;
                        mc.level.addParticle(dust(0.3f, 1f, 0.5f), x + Math.cos(an) * r, y + 0.1, z + Math.sin(an) * r, Math.cos(an + 1.57) * 0.12, 0.05 + rand.nextDouble() * 0.05, Math.sin(an + 1.57) * 0.12);
                    }
                }
                default -> { }
            }
        }
    }

    private static DustParticleOptions dust(float r, float g, float b) {
        //? if >=1.21.2 {
        /*return new DustParticleOptions(((int) (r * 255) & 255) << 16 | ((int) (g * 255) & 255) << 8 | ((int) (b * 255) & 255), 1f);
        *///?} else {
        return new DustParticleOptions(new Vector3f(r, g, b), 1f);
        //?}
    }

    /** The field of view the camera should use this frame; return {@code fov} unchanged for no effect. */
    public static float fov(float fov, float partial) {
        Minecraft mc = Minecraft.getInstance();
        sync(mc);
        float c = clk();
        if (voidOn) return fov * (1f + 0.15f * (1f - smooth((c - voidClk) / 8f)));
        if (phase == 2 && kind == 0) return fov * (1f + 0.12f * smooth((c - phaseClk) / CUT_UP));
        return fov;
    }

    // ---- the guide's lesson (GuideScenes): the ride's own poses and effects, on the lesson's clock

    /** Ticks into an arrival on top at which the rider springs out of the ripple, and lands from the jump. */
    public static final float LESSON_SPRING = SPRING, LESSON_LANDS = LANDS, LESSON_SPIN_STOP = SPIN_STOP, LESSON_HOME_PACE = HOME_PACE;

    /**
     * A rider's pose in the lesson, as the ride poses them in the world: {9 arms (see ARMS_REST), 4 legs (see LEGS_REST), body pitch, how far the
     * right knee points out, how far the legs angle apart, blocks the figure is lowered by}. Stage 0: going up, {@code t} ticks since the lift-off
     * (negative while they crouch for it); 1: arrived on top, ticks into the set-down; 2: a Descend in its marker, ticks since it began;
     * 3: a Descend falling out of the void, ticks since the cut; 4: a Descend set down, ticks since the turn stopped (at the Descend's pace).
     * Then the swim's strain (see strain): {body roll, body turn, head roll, head nod}, and 0..1 how far the legs hang straight down from where
     * the hips stand instead of going back with the lean (waist deep, see arrive).
     */
    public static float[] lessonPose(int stage, float t) {
        float[] a, l;
        float bodyX = 0f, kneeOut = 0f, apart = 0f, sink = 0f, effort = 0f, hang = 0f;
        switch (stage) {
            case 0 -> {
                float cutIn = t - CUT_UP, c = crouch(t), held = smooth((t - 2f) / 5f), sw = t - SWIM_AT;
                float pull = smooth(sw / PULL) * (1f - smooth((sw - PULL) / PULL));
                a = mix(arms(cutIn), ARMS_PULL, pull);
                float[] set = mix(mix(LEGS_REST, LEGS_CROUCH, c), LEGS_HELD, held);
                float tuck = smooth((cutIn + 18f) / 10f), pu = Mth.clamp((cutIn + 7f) / 14f, 0f, 1f), push = pu * pu * pu, kicks = smooth((cutIn - 7f) / 6f);
                l = mix(mix(mix(set, LEGS_PULL, tuck), LEGS_PUSH, push), kick(t, 20f, 0.95f), kicks);
                l[1] += 0.35f * kicks; l[3] += 0.35f * kicks;
                float give = 0.3f * ring(cutIn, 7f, 8f, 3f) * (1f - kicks);
                l[1] += give; l[3] += give;
                apart = 0.25f * tuck * (1f - push) * (1f - kicks) + 0.18f * kicks;
                kneeOut = Math.max(0.45f * held, 0.45f * tuck) * (1f - push);
                bodyX = 0.2f * c;
                sink = 0.11f * c;
                effort = kicks;
            }
            case 1 -> {
                float[] q = arrivePose(t);
                l = java.util.Arrays.copyOfRange(q, 0, 4);
                a = java.util.Arrays.copyOfRange(q, 4, 13);
                bodyX = q[13];
                hang = 1f - smooth((t - SPRING + 3f) / 4f);
                float up = jump(t);
                sink = t < SPRING + 1f ? WAIST : jumpRising(t) ? WAIST * (1f - up / 1.7f) - up : legDrop(q) * (1f - Math.min(1f, up / 0.3f)) - up;
                if (t > LANDS + 18f) { a = ARMS_REST.clone(); l = LEGS_REST.clone(); bodyX = 0f; sink = 0f; }
            }
            case 2 -> {
                float grab = smooth((t - 3.4f) / 17f), cutIn = t - AscendRide.GRAB_HOME - CUT_HOME;
                float lean = grab * (1f - smooth((cutIn + CUT_HOME) / (CUT_HOME * 0.5f)));
                a = mix(mix(ARMS_REST, ARMS_HOLD, grab), ARMS_PRAY, smooth((cutIn + CUT_HOME - 1f) / 5f));
                l = LEGS_REST.clone();
                hang = grab;
                bodyX = 0.5f * lean;
                float x = Mth.clamp((t - AscendRide.GRAB_HOME) / CUT_HOME, 0f, 1f);
                sink = t < AscendRide.GRAB_HOME ? WAIST * grab : WAIST + 0.6f * x * x;
            }
            case 3 -> {
                float rel = letGo(t), ph = t * (float) (2 * Math.PI) / 20f;
                a = mix(ARMS_PRAY, ARMS_OPEN, rel);
                float[] set = mix(LEGS_HELD, LEGS_LET_GO, rel), k = kick(t, 14f, 0.3f);
                l = new float[] {set[0] + 0.12f * (float) Math.sin(ph), set[1] + 0.25f * (float) Math.sin(ph + 1f), k[2], k[3]};
                kneeOut = 0.45f * (1f - 0.5f * rel);
            }
            default -> {
                float c = 1f - smooth(t / 14f);
                a = mix(mix(mix(ARMS_OPEN, ARMS_LAND, smooth(t / 5f)), ARMS_LOWER, smooth((t - 5f) / 6f)), ARMS_REST, smooth((t - 11f) / 7f));
                l = new float[] {LEGS_LET_GO[0] * c, LEGS_LET_GO[1] * c, -0.3f * c, 0.6f * c};
                bodyX = 0.15f * c;
            }
        }
        float[] out = new float[22];
        float ph = t * (float) (2 * Math.PI) / 20f; // as strain, on the kicks' clock
        out[17] = effort * 0.06f * (float) Math.sin(ph);
        out[18] = effort * 0.08f * (float) Math.sin(ph + 0.5f);
        out[19] = effort * -0.09f * (float) Math.sin(ph - 0.7f);
        out[20] = effort * 0.06f * (float) Math.sin(2f * ph);
        out[21] = hang;
        System.arraycopy(a, 0, out, 0, 9);
        System.arraycopy(l, 0, out, 9, 4);
        out[13] = bodyX;
        out[14] = kneeOut;
        out[15] = apart;
        out[16] = sink;
        return out;
    }

    /** Ticks after the lift-off the head meets the ceiling, and the rumble's jolt starts (a tick later, as in sounds). */
    public static final float LESSON_TOUCH = AscendRide.FLOAT_RISE - 3, LESSON_JOLT = LESSON_TOUCH + 1f;

    /** The camera's jolt with the rumble, {@code ticks} after it began: how far the picture is down, as a share of its height. */
    public static float lessonShake(float ticks) {
        float i = ticks * 3f;
        if (i < 0f || i >= SHAKE.length - 1) return 0f;
        int k = (int) i;
        return Mth.lerp(i - k, SHAKE[k], SHAKE[k + 1]);
    }

    /** How hard a rider going up drives themself on, {@code cutIn} ticks after the cut: the push out of the tuck, then each leg's kick in turn. */
    public static float lessonThrust(float cutIn) {
        float pu = Mth.clamp((cutIn + 7f) / 14f, 0f, 1f), kicks = smooth((cutIn - 7f) / 6f);
        float push = cutIn < 7f ? 3f * pu * pu : 0f; // the push's speed: it gathers hard to the end
        float ph = (cutIn + CUT_UP) * (float) (2 * Math.PI) / 20f, kick = (float) Math.abs(Math.cos(ph)); // a leg drives back twice each period
        return push * (1f - kicks) + kicks * (0.35f + 0.9f * kick * kick);
    }

    /** Where a strand of the helix is at height y (see strand): {x, z, radial x, radial z}. */
    public static float[] lessonStrand(int rib, float y, float now, float offA, float offR) {
        return strand(rib, y, now, offA, offR, 0, -1.05f, -1f);
    }

    /** The soft glow on the ground (y up, origin at the feet, as in {@link #layer}). */
    public static void lessonGlow(VertexConsumer vc, PoseStack.Pose pose, float rad, int r, int g, int b, int a) {
        disc(vc, pose, 0f, rad, r, g, b, a);
    }

    /** The double helix going up; {@code pass} 2 the sheaths ({@link #bodyType}), 1 the cores ({@link #glowType}). */
    public static void lessonHelix(VertexConsumer vc, PoseStack.Pose pose, float now, float grow, int pass) {
        helix(vc, pose, now, grow, pass, 99f, 0);
    }

    /** The ripple a Descend's rider sinks into, and a rider who came up crouches in ({@link #markerType}). */
    public static void lessonWhirl(VertexConsumer vc, PoseStack.Pose pose, float now, float grow, float fade) {
        whirl(vc, pose, now, grow, fade);
    }

    /** The flames round a rider who came up, {@code age} ticks after landing from the jump; {@code body} the blended colour ({@link #markerType}), else the light. */
    public static void lessonArrival(VertexConsumer vc, PoseStack.Pose pose, float age, boolean body) {
        arrival(vc, pose, age, body);
    }

    /** A Descend's landing, {@code age} ticks on its own clock; {@code body} the blended strands ({@link #markerType}), else the light. */
    public static void lessonLanding(VertexConsumer vc, PoseStack.Pose pose, float age, boolean body) {
        if (body) swirl(vc, pose, age - 2f, 1.0f, swirlAlpha(age), true);
        else landing(vc, pose, age);
    }

    private static float smooth(float u) {
        u = Mth.clamp(u, 0f, 1f);
        return u * u * (3 - 2 * u);
    }
}
