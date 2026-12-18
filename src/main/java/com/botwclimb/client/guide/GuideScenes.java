package com.botwclimb.client.guide;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.GuiShapes;
import com.botwclimb.client.StaminaHud;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;

import java.util.List;

/** The guide's scenes: the stamina altar, then learning and using Ascend. */
public final class GuideScenes {
    private GuideScenes() {}

    private static final BlockState WHITE = Blocks.WHITE_CONCRETE.defaultBlockState(), SNOW = Blocks.SNOW_BLOCK.defaultBlockState();

    /**
     * The table of values pops up at TABLE_START; from THROW0 its items are thrown onto the altar one by one, most valuable first
     * (the latest leaves THROW_W ticks later), each flying FLIGHT ticks and filling the Stamina Bar over FILL; it rolls up by TABLE_END.
     */
    /** The Stamina Bar and its note come first (WHEEL_AT), then the right-click (CLICK_AT) that opens the table. */
    private static final int WHEEL_AT = 86, CLICK_AT = 154;
    private static final int TABLE_START = CLICK_AT + 22, THROW0 = TABLE_START + 24, THROW_W = 280, FLIGHT = 12, FILL = 10;
    private static final int TABLE_END = THROW0 + THROW_W + FLIGHT + FILL + 20;
    private static final int TABLE_W = 166;
    /** Points for all 8 upgrades: what the altar can hold. */
    private static final float TOTAL = total();

    public static final GuideScreen.Scene ALTAR = scene("altar", () -> new ItemStack(BotwClimb.ALTAR_ITEM.get()), TABLE_END + 136, new int[] {24, WHEEL_AT, CLICK_AT, THROW0, TABLE_END + 6, TABLE_END + 68}, (s, t) -> {
        // while the table is out the diorama glides right, clear of it (done before the list unrolls, back only once it rolled up)
        float open = Math.max(0f, Math.min(1f, Math.min((t - TABLE_START) / 8f, (TABLE_END - 2 - t) / 8f)));
        if (open > 0) s.slide(open * open * (3 - 2 * open) * s.clearOf(10 + TABLE_W + 18));
        s.plate(WHITE, SNOW, t, 0);
        float pts = pointsAt(t);
        int have = 0; // upgrades bought so far: the altar's rings light per finished quarter, as in the world
        for (float cum = 0; have < 8 && pts >= (cum += com.botwclimb.common.altar.AltarRules.PRICES[have]) - 0.001f; ) have++;
        s.altar(BotwClimb.ALTAR_BLOCK.get().defaultBlockState(), 2, 1, 2, t, 14, have);
        s.note(t, 24, 80, "altar_intro", 2.5f, 1.8f, 2.5f, true);
        s.click(t, CLICK_AT, 2.5f, 2f, 2.5f);
        float[] dst = s.project(2.5f, 1.55f, 2.5f); // where thrown items land: the altar's top, wherever the slide has put it
        if (t >= TABLE_START && t <= TABLE_END - 2) s.screen(g -> values(g, t - TABLE_START, TABLE_END - 2 - t, t, dst));
        s.note(t, WHEEL_AT + 6, CLICK_AT - 4, "altar_wheels", 3.9f, 3.0f, 2.2f, true); // what the bar is, before the table and anything filling it
        // once the table is away, on the left (clear of the bar): what gear is worth, then what changes it
        s.note(t, TABLE_END + 6, TABLE_END + 62, "values_gear", 2.5f, 1.8f, 2.5f, false);
        s.note(t, TABLE_END + 68, TABLE_END + 126, "values_gear_extra", 2.5f, 1.8f, 2.5f, false);
        if (t >= WHEEL_AT) s.flatAt(3.9f, 3.0f, 2.2f, (g, at) -> wheel(g, at[0], at[1], Math.min(1f, (t - WHEEL_AT) / 8f), pts));
    });

    // ---- Ascend: the shard at the altar, then a cave cut open: up through its ceiling, back down, and what stops it

    /** Where the Ascend lesson is in {@link #all()}. */
    public static final int ASCEND_INDEX = 1;

    private static final int SHARD_AT = 62, LEARNED_AT = 80, ALTAR_GONE = 116, CAVE_AT = 122, HERE_AT = 144;
    // going up, on the ride's own clock (AscendRide, TotkRide): the gathering (glow, then the helix) with the crouch at its end, the lift-off
    // and float to the ceiling, held there through the pull and push into the swim, then through the ground and out into the ripple on top
    private static final int UP_KEY = 214, GATHER = UP_KEY + 16, LIFT = GATHER + 44, // the ride's gathering lasts 44 ticks (AscendRide.GRAB_UP)
            CUT = LIFT + com.botwclimb.common.ascend.AscendRide.FLOAT_TICKS;
    private static final int ARRIVE = CUT + 20, UP_DONE = ARRIVE + 88;
    // coming back: the marker and the sink to the waist, the twist, pulled under; out of the ceiling falling and turning, set down, the landing
    private static final int RING_AT = UP_DONE + 50, SHIFT_AT = RING_AT + 98, DOWN_KEY = SHIFT_AT + 96, DOWN_AT = DOWN_KEY + 16, TWIST = DOWN_AT + com.botwclimb.common.ascend.AscendRide.GRAB_HOME;
    private static final int UNDER = TWIST + com.botwclimb.common.ascend.AscendRide.SINK_DELAY, EMERGE = UNDER + 8, FALL = 16, LAND = EMERGE + FALL;
    private static final int DOWN_DONE = LAND + 38, BEDROCK_AT = DOWN_DONE + 12;
    /** The cave's ceiling: its underside, its top, and the middle of the column the player goes through. */
    private static final float CEILING = 4f, GROUND = 6f, PX = 2.5f, PZ = 2.68f; // the column in the front row, the head just inside its edge, so the edge does not hide the head held against it
    /** The player stands with their back to the viewer, a little turned, as the camera holds a rider. */
    private static final float AWAY = 210f;
    /** Where the feet are as the fall of a Descend begins: the raised hands have just gone under the grass. And how fast it turns (radians a tick), and how far in all. */
    private static final float DROP = GROUND - 2.5f, SPIN_RATE = 0.4375f, SPIN = SPIN_RATE * (FALL + com.botwclimb.client.ascend.TotkRide.LESSON_SPIN_STOP / 2f);
    /** Feet held under the ceiling: the head against it, as in the world (the figure is 1.875 blocks tall). */
    private static final float HELD = CEILING - 1.875f;

    public static final GuideScreen.Scene ASCEND = scene("ascend", () -> new ItemStack(com.botwclimb.common.altar.AltarServer.ASCEND_OFFERING), BEDROCK_AT + 100,
            new int[] {24, CAVE_AT, UP_KEY, ARRIVE, RING_AT, DOWN_KEY, BEDROCK_AT}, (s, t) -> {
        // the view closes in on the altar, steps back for the cave, and follows them up and down
        float cave = ease((t - ALTAR_GONE + 4) / 14f), up = ease((t - CUT + 4) / 30f) - ease((t - UNDER) / 30f);
        float jolt = com.botwclimb.client.ascend.TotkRide.lessonShake(t - LIFT - com.botwclimb.client.ascend.TotkRide.LESSON_JOLT); // the head hits the ceiling: the camera's jolt, as the rider's
        s.view(1f - 0.2f * cave, 1.7f * cave + 1.8f * up + 5f * jolt);
        s.plate(WHITE, SNOW, t, 0);
        if (t < ALTAR_GONE) {
            s.sized(1f - ease((t - ALTAR_GONE + 8) / 8f), 2.5f, 1f, 2.5f, () -> s.altar(BotwClimb.ALTAR_BLOCK.get().defaultBlockState(), 2, 1, 2, t, 14, 0));
            float fly = (t - SHARD_AT) / (LEARNED_AT - SHARD_AT);
            if (t > SHARD_AT - 14 && fly < 1f) { // the shard hovers a moment, then drops in
                float grow = ease((t - SHARD_AT + 14) / 8f), p = Math.max(0f, fly);
                s.item(new ItemStack(com.botwclimb.common.altar.AltarServer.ASCEND_OFFERING), 2.5f, 3.2f - 1.6f * p * p, 2.5f, 2f * grow * (p > 0.8f ? (1f - p) / 0.2f : 1f));
            }
            waves(s, t, LEARNED_AT, 2.5f, 1.53f, 2.5f, 2f);
            s.note(t, 24, ALTAR_GONE - 10, "ascend_learn", 2.5f, 1.8f, 2.5f, true);
            return;
        }
        // the cave: a wall behind and one on the left, two layers of ground over the back three rows, the middle one later bedrock
        var stone = Blocks.STONE.defaultBlockState();
        for (int y = 1; y < 4; y++) for (int i = 0; i < 5; i++) {
            s.block(stone, i, y, 0, t, CAVE_AT + y * 2 + i * 0.5f);
            if (i == 1 || i == 2) s.block(stone, 0, y, i, t, CAVE_AT + y * 2 + i * 0.5f);
        }
        for (int x = 0; x < 5; x++) for (int z = 0; z < 3; z++) {
            float at = CAVE_AT + 9 + (x + z) * 0.6f;
            if (t < BEDROCK_AT) s.block(stone, x, 4, z, t, at);
            else s.block(Blocks.BEDROCK.defaultBlockState(), x, 4, z, t, 0);
            s.block(Blocks.GRASS_BLOCK.defaultBlockState(), x, 5, z, t, at + 3);
        }
        s.note(t, HERE_AT + 8, UP_KEY - 6, "ascend_stand", PX, CEILING, 3f, true);
        var key = com.botwclimb.client.ClimbKeys.ASCEND.getTranslatedKeyMessage();
        s.key(t, UP_KEY, PX, 3.3f, PZ, key);
        float pz = column(t);
        s.key(t, DOWN_KEY, PX, GROUND + 2.3f, pz, key);

        // the player, posed as the ride poses them: where the feet are, how far they have turned, and what the ride draws round them
        float here = ease((t - HERE_AT) / 8f), y = 1f, turn = AWAY;
        float[] q = com.botwclimb.client.ascend.TotkRide.lessonPose(0, -100f);
        if (t >= GATHER && t < ARRIVE) {
            float lift = t - LIFT;
            q = com.botwclimb.client.ascend.TotkRide.lessonPose(0, lift);
            if (t < CUT) y = 1f + (HELD - 1f) * floated(lift); // floats up, faster and faster, until the head hits the ceiling, and is held against it
            else y = HELD + (GROUND - 0.8f - HELD) * swum(t - CUT) / swum(ARRIVE - CUT); // through the ground, carried by the push and each kick
        } else if (t >= ARRIVE && t < DOWN_AT) {
            y = GROUND;
            q = com.botwclimb.client.ascend.TotkRide.lessonPose(1, t - ARRIVE);
        } else if (t >= DOWN_AT && t < EMERGE) {
            y = GROUND;
            q = com.botwclimb.client.ascend.TotkRide.lessonPose(2, t - DOWN_AT);
            if (t >= UNDER) q[16] += (GROUND - 1.4f - DROP) * (t - UNDER) / (EMERGE - UNDER); // pulled under, down to where the fall takes over
            float tw = Math.max(0f, t - TWIST);
            turn = AWAY + (float) Math.toDegrees((6 * Math.PI - SPIN) * tw * tw / ((EMERGE - TWIST) * (EMERGE - TWIST))); // the twist, turning faster and faster, to where the fall's turn takes over
        } else if (t >= EMERGE && t < DOWN_DONE) {
            float p = Math.min(1f, (t - EMERGE) / FALL), stop = com.botwclimb.client.ascend.TotkRide.LESSON_SPIN_STOP;
            y = DROP - (DROP - 1f) * (1f - (1f - p) * (1f - p)); // drifting down the last blocks, slowing
            float after = Math.max(0f, t - LAND), u = Math.min(after, stop);
            float spun = SPIN_RATE * Math.min(t - EMERGE, FALL) + SPIN_RATE * (u - u * u / (2f * stop));
            turn = AWAY + (float) Math.toDegrees(spun - SPIN); // turning with the spiral, slowing to a stop facing away again
            q = after < stop ? com.botwclimb.client.ascend.TotkRide.lessonPose(3, t - UNDER)
                    : com.botwclimb.client.ascend.TotkRide.lessonPose(4, (after - stop) / com.botwclimb.client.ascend.TotkRide.LESSON_HOME_PACE);
        }
        if (t >= EMERGE && t < EMERGE + 5) { // out of the twist's pose into the fall's
            float[] twist = com.botwclimb.client.ascend.TotkRide.lessonPose(2, EMERGE - DOWN_AT);
            float k = smooth((t - EMERGE) / 5f);
            for (int i = 0; i < q.length; i++) if (i != 16) q[i] = twist[i] + (q[i] - twist[i]) * k;
        }
        float py = y, pt = turn;
        float[] pq = q;
        if (here > 0.01f) s.sized(here, PX, y, pz, () -> s.player(PX, py, pz, pt, pq));
        // inside the ground the rider shows only as the void's teal light on its cut face
        float feet = y - q[16], lo = Math.max(feet, CEILING), hi = Math.min(feet + 1.9f, GROUND);
        boolean inGround = t >= CUT && t < ARRIVE || t >= UNDER && t < LAND; // only on the way through, not waist deep on top
        if (inGround && hi > lo + 0.02f) s.solidsFirst(); // the light lies over the stone, not in a hole through it
        if (inGround && hi > lo + 0.02f) for (int i = 0; i < 4; i++) s.side(PX - 0.35f + i * 0.1f, 3.01f + i * 0.004f, PX + 0.6f - i * 0.1f, 3.01f + i * 0.004f, lo, hi, 0x1414F0E6);
        rideEffects(s, t);
        s.note(t, ARRIVE + 66, RING_AT - 8, "ascend_through", PX + 0.5f, GROUND, 3f, true);
        // how far they may walk and still go back down
        float ring = ease((t - RING_AT) / 12f) * (1f - ease((t - DOWN_AT) / 8f));
        if (ring > 0.01f) {
            s.arc(PX, GROUND + 0.03f, pz, 1.36f * ring, 1.45f * ring, 0f, 1f, 0xFF00F25A);
            s.arc(PX, GROUND + 0.02f, pz, 0f, 1.36f * ring, 0f, 1f, 0x2400F25A);
        }
        s.note(t, RING_AT + 6, SHIFT_AT - 4, "ascend_back", PX + 1.3f, GROUND, pz + 0.5f, true);
        s.note(t, SHIFT_AT + 2, DOWN_KEY - 4, "ascend_shift", PX + 1.3f, GROUND, pz + 0.5f, true, key);
        s.cross(t, BEDROCK_AT + 6, BEDROCK_AT + 96, PX, 4.5f, 3f);
        s.note(t, BEDROCK_AT + 8, BEDROCK_AT + 94, "ascend_stops", PX + 1.2f, 4.5f, 3f, true);
    });

    /** How far to the front the player is: under the ceiling just inside its edge, then a little further in, so that no leg pokes out of the ground's face. */
    private static float column(float t) {
        return PZ - 0.38f * smooth((t - CUT) / 5f);
    }

    /** How far up the float has got, {@code lift} ticks after the lift-off, as a share of the way to the ceiling: as the ride's float (AscendRide), gaining speed each tick until the head meets it. */
    private static float floated(float lift) {
        float hit = com.botwclimb.client.ascend.TotkRide.LESSON_TOUCH, u = Math.max(0f, Math.min(lift, hit));
        return (0.02f * u + 0.004f * u * u) / (0.02f * hit + 0.004f * hit * hit);
    }

    /** How far the swim through the ground has carried the rider, {@code u} ticks after the cut: the thrust of the push and the kicks, added up. */
    private static float swum(float u) {
        float d = 0f;
        for (float a = 0.125f; a < u; a += 0.25f) d += 0.25f * com.botwclimb.client.ascend.TotkRide.lessonThrust(a);
        return d;
    }

    /** What the ride draws round the rider, from its own code: the gathering glow and helix, the ripples on top, the arrival's flames, the Descend's spiral and landing. */
    private static void rideEffects(GuideScreen s, float t) {
        s.solidsFirst();
        float pz = column(t);
        var glow = com.botwclimb.client.ascend.TotkRide.glowType();
        var marker = com.botwclimb.client.ascend.TotkRide.markerType();
        float floor = 1.03f, top = GROUND + 0.03f;
        if (t >= GATHER && t < CUT) { // going up: a glow gathers on the ground, the helix grows in round them, and they float up through it
            float tg = t - GATHER, k = t < LIFT ? smooth((tg - 28f) / 14f) : 1f, kc = smooth((t - LIFT) / (float) (CUT - LIFT));
            int a = t < LIFT ? (int) (150 * smooth((tg - 4f) / 24f)) : (int) (170 * (1f - kc * 0.5f));
            float rad = t < LIFT ? 1.0f + 0.2f * (float) Math.sin(t * 0.25f) : 1.2f;
            boolean first = t < LIFT;
            pool(s, PX, floor, pz, rad * 0.9375f, first ? 0x5AFFC8 : 0x46EBEB, a);
            if (k > 0.01f) helix(s, PX, floor, pz, t * 0.2f, k);
        }
        if (t >= ARRIVE - 8 && t < ARRIVE + 60) { // on top: the ripple they come up into, gone after the spring
            float a = t - ARRIVE, grow = smooth((t - ARRIVE + 8f) / 8f), fade = 1f - smooth((a - com.botwclimb.client.ascend.TotkRide.LESSON_SPRING - 12f) / 10f);
            ripple(s, PX, top, pz, t, grow, fade);
        }
        float landed = t - ARRIVE - com.botwclimb.client.ascend.TotkRide.LESSON_LANDS;
        if (landed >= 0f && landed < 46f) { // the flames round them once the jump has set them down
            s.effect(marker, PX, top, pz, (vc, p) -> com.botwclimb.client.ascend.TotkRide.lessonArrival(vc, p, landed, true));
            s.effect(glow, PX, top, pz, (vc, p) -> com.botwclimb.client.ascend.TotkRide.lessonArrival(vc, p, landed, false));
        }
        if (t >= DOWN_AT && t < UNDER) { // coming back: the marker they sink into, drawing in a little as they are pulled under
            float grow = t < TWIST ? smooth((t - DOWN_AT) / 6f) : 1f - 0.15f * smooth((t - TWIST) / (float) (UNDER - TWIST));
            ripple(s, PX, top, pz, t, grow, 1f);
        }
        if (t >= EMERGE && t < LAND + 12) { // the spiral turning round them as they come down, winding away once they land
            float k = t < LAND ? 1f : 1f - smooth((t - LAND) / 11f);
            if (k > 0.01f) helix(s, PX, floor, pz, t * 0.3f, k);
        }
        float stop = LAND + com.botwclimb.client.ascend.TotkRide.LESSON_SPIN_STOP;
        if (t >= stop && t < DOWN_DONE + 4) { // the landing, once the turn has stopped
            float age = 3.5f + (t - stop) / com.botwclimb.client.ascend.TotkRide.LESSON_HOME_PACE;
            s.effect(marker, PX, floor, pz, (vc, p) -> com.botwclimb.client.ascend.TotkRide.lessonLanding(vc, p, age, true));
            s.effect(glow, PX, floor, pz, (vc, p) -> com.botwclimb.client.ascend.TotkRide.lessonLanding(vc, p, age, false));
        }
    }

    // The ride's helix, ground glow and ripple, drawn as the scene's own flat colour (the ride's glowing render types do not show in a menu):
    // the same strand paths and colours as TotkRide, each strand a band with a soft wider band round it.

    /** The double helix from the floor to the ceiling: two ribbons of strands winding round the rider, cyan near the ground, green above. */
    private static void helix(GuideScreen s, float x, float y, float z, float now, float k) {
        float height = (CEILING - y) * k, sc = 0.9375f;
        int n = Math.max(2, (int) Math.ceil(height / 0.08f)), strands = 6, count = 0;
        float[] q = new float[2 * strands * n * 2 * 12];
        int[] c = new int[2 * strands * n * 2];
        int[][] cols = {{40, 215, 95}, {110, 250, 140}, {40, 215, 95}, {20, 240, 230}, {40, 215, 95}, {110, 250, 140}};
        for (int rib = 0; rib < 2; rib++) for (int st = 0; st < strands; st++) {
            float side = (st - (strands - 1) / 2f) / ((strands - 1) / 2f), wd = st % 3 == 0 ? 0.035f : 0.018f;
            float[] prev = null;
            for (int i = 0; i <= n; i++) {
                float yy = i * height / n, breathe = 0.5f + 0.5f * (float) Math.sin(yy * 0.7f + st * 1.9f + now * 0.1f), off = 0.7f * side * breathe;
                float[] p = com.botwclimb.client.ascend.TotkRide.lessonStrand(rib, yy / sc, now, 0.3f * off * (rib == 0 ? 1 : -1), 0.12f * off);
                float[] cur = {x + p[0] * sc, y + yy, z + p[1] * sc};
                if (prev != null) {
                    float ym = yy - height / n / 2, gk = smooth((ym - 0.2f) / 0.8f);
                    float fade = smooth(ym / 0.4f) * smooth((height - ym) / 0.8f) * Math.min(1f, k * 3f);
                    int r = (int) (30 + (cols[st][0] - 30) * gk), g = (int) (215 + (cols[st][1] - 215) * gk), b = (int) (255 + (cols[st][2] - 255) * gk), rgb = r << 16 | g << 8 | b;
                    for (int layer = 0; layer < 2; layer++) {
                        float w = layer == 0 ? wd * 3f : wd;
                        int a = (int) ((layer == 0 ? 50 : 225) * fade);
                        if (a < 3) continue;
                        float[] quad = {prev[0], prev[1] - w, prev[2], prev[0], prev[1] + w, prev[2], cur[0], cur[1] + w, cur[2], cur[0], cur[1] - w, cur[2]};
                        System.arraycopy(quad, 0, q, count * 12, 12);
                        c[count++] = a << 24 | rgb;
                    }
                }
                prev = cur;
            }
        }
        s.quads(q, c, count);
    }

    /** A soft round glow lying on a surface: solid in the middle, clear at its edge. */
    private static void pool(GuideScreen s, float x, float y, float z, float rad, int rgb, int a) {
        if (a < 3) return;
        for (int i = 0; i < 8; i++) {
            float u = (i + 0.5f) / 8f;
            int al = (int) (a * (1f - u) * (1f - u));
            if (al >= 2) s.arc(x, y + i * 0.0005f, z, rad * i / 8f, rad * (i + 1) / 8f, 0f, 1f, al << 24 | rgb);
        }
    }

    /** The ripple of a Descend's marker (and of a rider who came up): a teal pool, two wavering bright cyan rings, and ripples running out one after another. */
    private static void ripple(GuideScreen s, float x, float y, float z, float now, float grow, float fade) {
        if (grow * fade < 0.02f) return;
        pool(s, x, y, z, 1.45f * grow, 0x1EDCD2, (int) (150 * fade * grow));
        for (int ring = 0; ring < 2; ring++) {
            float r = (0.55f + 0.4f * ring) * grow;
            for (int seg = 0; seg < 16; seg++) { // thick in places and thin in others, like the edge of water
                float w = 0.03f + 0.03f * (float) (0.5 + 0.5 * Math.sin(seg * 1.7f + now * 0.3f + ring * 2f));
                s.arc(x, y + 0.004f, z, r - w, r + w, seg / 16f, (seg + 1) / 16f, (int) (230 * fade) << 24 | 0x78FFFA);
            }
        }
        for (int i = 0; i < 4; i++) { // a new ripple every 9.5 ticks, each spreading out and fading over 38
            float age = ((now + i * 9.5f) % 38f) / 38f, r = (0.95f + 0.6f * age) * grow;
            int a = (int) (200 * fade * (1f - age) * Math.min(1f, age * 6f));
            if (a > 3) s.arc(x, y + 0.006f, z, r - 0.025f, r + 0.025f, 0f, 1f, a << 24 | 0x78FFFA);
        }
    }

    private static float smooth(float u) {
        u = Math.max(0f, Math.min(1f, u));
        return u * u * (3 - 2 * u);
    }

    /** Three green rings running out over a surface from {@code from}, as where a rider enters or leaves the ground. */
    private static void waves(GuideScreen s, float t, float from, float x, float y, float z, float reach) {
        for (int i = 0; i < 3; i++) {
            float p = (t - from - i * 5) / 16f;
            if (p <= 0f || p >= 1f) continue;
            float r = reach * (1f - (1f - p) * (1f - p));
            s.arc(x, y + i * 0.004f, z, Math.max(0f, r - 0.09f), r, 0f, 1f, fade(0xFF00F25A, 1f - p));
        }
    }

    private static final int TABLE_ROWS = 6;
    private static List<ItemStack> table;

    /** Gear the table shows as two sets, priced by the altar's own rule (its diamonds, plus netherite's bonus). */
    private static final List<List<net.minecraft.world.item.Item>> GEAR_SETS = List.of(
            List.of(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_PICKAXE, Items.NETHERITE_SWORD),
            List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_PICKAXE, Items.DIAMOND_SWORD));

    private static final java.util.Comparator<ItemStack> BY_VALUE = java.util.Comparator.comparingDouble(st -> -com.botwclimb.common.altar.AltarValues.unitValue(st));

    /**
     * What the table lists, in the order it is thrown: every item most valuable first, except that each gear set (armor and tools)
     * stays together, sorted inside, and sits right below the last item worth at least its best piece. Storage blocks and raw ores
     * are left out: they are worth what they hold, and the ingot is already listed. Every value is the altar's own (unitValue).
     */
    private static List<ItemStack> table() {
        if (table == null || table.isEmpty()) { // empty until a world has sent the values
            var units = new java.util.ArrayList<List<ItemStack>>(); // single items, then the sets: on a tie the single item stays above
            for (var item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
                String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getPath();
                if (com.botwclimb.common.altar.AltarValues.looseValue(item) > 0f && !path.endsWith("_block") && !path.startsWith("raw_")
                        && item != Items.ANCIENT_DEBRIS) units.add(List.of(new ItemStack(item)));
            }
            if (units.isEmpty()) return new java.util.ArrayList<>();
            for (var set : GEAR_SETS) {
                var stacks = new java.util.ArrayList<ItemStack>();
                for (var item : set) stacks.add(new ItemStack(item));
                stacks.sort(BY_VALUE);
                units.add(stacks);
            }
            units.sort((u, v) -> BY_VALUE.compare(u.get(0), v.get(0))); // a stable sort, by each unit's best item
            var all = new java.util.ArrayList<ItemStack>();
            for (var u : units) all.addAll(u);
            table = all;
        }
        return table;
    }

    private static float total() {
        float sum = 0;
        for (float p : com.botwclimb.common.altar.AltarRules.PRICES) sum += p;
        return sum;
    }

    private static float value(int i) {
        return com.botwclimb.common.altar.AltarValues.unitValue(table().get(i));
    }

    /**
     * When each thrown item leaves the list, in ticks after THROW0: slowly for the big ones at the top, quicker further down. Only
     * as many are thrown as the Stamina Bar can still take; the rest stay in the list.
     */
    private static float[] throwsAt() {
        int n = 0;
        for (float sum = 0; n < table().size() && sum < TOTAL; n++) sum += value(n);
        float[] at = new float[n];
        float t = 0;
        for (int i = 0; i < n; i++) {
            at[i] = t;
            t += Math.max(5, 16 - i);
        }
        if (t > THROW_W) for (int i = 0; i < n; i++) at[i] *= THROW_W / t; // a longer list (extra values from a datapack) goes quicker
        return at;
    }

    private static float ease(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3 - 2 * x);
    }

    /** Points offered by tick {@code t}: each thrown item's value flows in smoothly after it lands. */
    private static float pointsAt(float t) {
        float[] at = throwsAt();
        float p = 0;
        for (int i = 0; i < at.length; i++) p += value(i) * ease((t - THROW0 - at[i] - FLIGHT) / FILL);
        return p;
    }

    /**
     * The table of what offerings are worth, in glass: it pops up as just its title bar and unrolls; its items are then thrown onto
     * the altar one at a time (the list sliding up smoothly behind each), and it rolls back up and pops away. {@code since} and
     * {@code left} are ticks since it came and until it goes, {@code t} the scene's tick, {@code dst} where thrown items land.
     */
    private static void values(net.minecraft.client.gui.GuiGraphics g, float since, float left, float t, float[] dst) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        var items = table();
        int rowH = 16, w = TABLE_W, head = 24, viewH = TABLE_ROWS * rowH, costsH = 43, full = head + viewH + 6 + costsH;
        int x = 10, y = Math.max(14, Math.min((g.guiHeight() - full) / 2 - 10, g.guiHeight() - 50 - full)); // always clear of the buttons and timeline
        float edge = Math.min(since, left); // the opening and closing mirror each other
        float pop = Math.max(0f, Math.min(1f, edge / 6f)), roll = Math.max(0f, Math.min(1f, (edge - 8f) / 10f));
        roll = roll * roll * (3 - 2 * roll);
        int h = head + Math.round((full - head) * roll);
        com.botwclimb.client.ClientCompat.pushPose(g);
        if (pop < 1f) { // a springy pop from the title bar's middle, slightly overshooting
            float q = pop - 1f, k = Math.max(0f, 1f + 2.7f * q * q * q + 1.7f * q * q);
            com.botwclimb.client.ClientCompat.translate(g, x + w / 2f, y + head / 2f, 0);
            com.botwclimb.client.ClientCompat.scale(g, k, k);
            com.botwclimb.client.ClientCompat.translate(g, -(x + w / 2f), -(y + head / 2f), 0);
        }
        com.botwclimb.client.GlassUi.panel(g, x, y, w, h);
        g.drawString(font, Component.translatable("gui.botwclimb.guide.values"), x + 8, y + 8, 0xFFEDF1F6, true);
        com.botwclimb.client.ClientCompat.popPose(g);
        if (roll <= 0f) return;
        g.fill(x + 8, y + 19, x + w - 8, y + 20, 0x44E8EEF2);
        float[] at = throwsAt();
        float shift = 0; // rows gone so far: each thrown row slides out over a few ticks, never a jump
        for (int i = 0; i < at.length; i++) {
            float gap = i + 1 < at.length ? at[i + 1] - at[i] : 8f;
            shift += ease((t - THROW0 - at[i] - 1f) / Math.min(8f, gap));
        }
        int top = y + head, shown = h - head - (roll < 1f ? 0 : 6);
        g.enableScissor(x + 1, top - 1, x + w - 1, top + Math.min(viewH, shown));
        int first = (int) shift;
        // the list moves by a fraction of a pixel, not in whole steps (rounding each row made it stutter)
        com.botwclimb.client.ClientCompat.pushPose(g);
        com.botwclimb.client.ClientCompat.translate(g, 0, -(shift - first) * rowH, 0);
        for (int i = first; i <= first + TABLE_ROWS && i < items.size(); i++) {
            int ry = top + (i - first) * rowH;
            float lift = i < at.length ? t - THROW0 - at[i] : -1f;
            float a = lift < 0 ? 1f : 1f - lift / 4f; // a thrown row's text fades as its item flies off
            var stack = items.get(i);
            if (lift < 0) g.renderItem(stack, x + 8, ry - 1);
            if (a < 0.05f) continue; // the font draws text that faint as opaque
            String v = points(value(i));
            String name = stack.getHoverName().getString(), fit = font.plainSubstrByWidth(name, w - 36 - 10 - font.width(v) - 6);
            if (fit.length() < name.length()) fit = font.plainSubstrByWidth(name, w - 36 - 10 - font.width(v) - 6 - font.width("..")).trim() + ".."; // never runs into its number
            g.drawString(font, fit, x + 28, ry + 4, fade(0xFFD2D8E0, a), true);
            g.drawString(font, v, x + w - 8 - font.width(v), ry + 4, fade(0xFF00F25A, a), true);
        }
        com.botwclimb.client.ClientCompat.popPose(g);
        g.disableScissor();
        // under the list: the points each of the 8 upgrades needs, two rows of four, uncovered as the table unrolls
        int cy = top + viewH + 6;
        if (y + h > cy) {
            g.enableScissor(x + 1, cy, x + w - 1, y + h);
            g.fill(x + 8, cy, x + w - 8, cy + 1, 0x44E8EEF2);
            g.drawString(font, Component.translatable("gui.botwclimb.guide.values_costs"), x + 8, cy + 5, 0xFFEDF1F6, true);
            int cw = (w - 16) / 4;
            for (int i = 0; i < com.botwclimb.common.altar.AltarRules.PRICES.length; i++) {
                int bx = x + 8 + (i % 4) * cw, by = cy + 17 + (i / 4) * 11;
                String n = (i + 1) + ".", p = points(com.botwclimb.common.altar.AltarRules.PRICES[i]);
                g.drawString(font, n, bx, by, 0xFF7D8694, true);
                g.drawString(font, p, bx + font.width(n) + 3, by, 0xFF00F25A, true); // each number right by its upgrade, a gap before the next
            }
            g.disableScissor();
        }
        // the items in the air: from their row's icon onto the altar, growing a little, then sinking in
        for (int i = 0; i < at.length; i++) {
            float p = (t - THROW0 - at[i]) / FLIGHT;
            if (p < 0f || p >= 1f) continue;
            // out of the panel sideways first (fast, then slowing), so it never crosses the title; a low hop on the way
            float ex = 1f - (1f - p) * (1f - p) * (1f - p), sx = x + 16, sy = top + 7;
            float fx = sx + (dst[0] - sx) * ex, fy = sy + (dst[1] - sy) * ease(p) - 14f * (float) Math.sin(Math.PI * p);
            float k = (1f + 0.5f * (float) Math.sin(Math.PI * p)) * (p > 0.75f ? (1f - p) / 0.25f : 1f);
            com.botwclimb.client.ClientCompat.pushPose(g);
            com.botwclimb.client.ClientCompat.translate(g, fx, fy, 0);
            com.botwclimb.client.ClientCompat.scale(g, k, k);
            g.renderItem(items.get(i), -8, -8);
            com.botwclimb.client.ClientCompat.popPose(g);
        }
    }

    private static String points(float v) {
        return v == Math.round(v) ? String.valueOf(Math.round(v)) : String.valueOf(Math.round(v * 100) / 100f);
    }

    private static int fade(int argb, float a) {
        return ((int) ((argb >>> 24) * Math.max(0f, Math.min(1f, a))) << 24) | (argb & 0xFFFFFF);
    }

    public static List<GuideScreen.Scene> all() {
        return List.of(ALTAR, ASCEND);
    }

    /** The Stamina Bar with {@code points} offered: each upgrade quarter fills smoothly towards its price, in order. */
    private static void wheel(net.minecraft.client.gui.GuiGraphics g, float cx, float cy, float pop, float points) {
        float s = 0.85f * pop;
        if (s <= 0.01f) return;
        Matrix4f m = GuiShapes.pose(g);
        StaminaHud.beginDraw(net.minecraft.client.Minecraft.getInstance(), g);
        float[][] r = StaminaHud.RINGS;
        StaminaHud.ring(m, cx, cy, r[0][0] * s, r[0][1] * s, 0f, 1f, 0x00F25A, 1f);
        float cum = 0;
        for (int k = 0; k < 8; k++) {
            float price = com.botwclimb.common.altar.AltarRules.PRICES[k], f = Math.max(0f, Math.min(1f, (points - cum) / price));
            cum += price;
            float r0 = r[k / 4 + 1][0] * s, r1 = r[k / 4 + 1][1] * s, a0 = (k % 4) * 0.25f + 0.006f, a1 = (k % 4 + 1) * 0.25f - 0.006f;
            StaminaHud.ring(m, cx, cy, r0, r1, a0, a1, 0x262B33, 1f);
            if (f > 0.001f) StaminaHud.ring(m, cx, cy, r0, r1, a0, a0 + (a1 - a0) * f, 0x00F25A, 1f);
        }
        StaminaHud.endDraw();
    }

    private interface Draw {
        void draw(GuideScreen s, float t);
    }

    private static GuideScreen.Scene scene(String key, java.util.function.Supplier<ItemStack> icon, int length, int[] marks, Draw draw) {
        return new GuideScreen.Scene() {
            public Component title() {
                return Component.translatable("gui.botwclimb.guide." + key + ".title");
            }

            public ItemStack icon() {
                return icon.get();
            }

            public int length() {
                return length;
            }

            public int[] marks() {
                return marks;
            }

            public void draw(GuideScreen s, float t) {
                draw.draw(s, t);
            }
        };
    }
}
