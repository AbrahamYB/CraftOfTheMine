package com.botwclimb.client.ascend;

/**
 * The cape of anyone using one of our abilities, as cloth that follows the body. There is one cape for all of them: an ability only says how its player moves (a {@link Source}
 * giving a {@link Move}), and Ascend, Descend (see {@link #ride}) and Ultrahand (UltraPose) are such sources.
 * <p>
 * Vanilla's cape is one stiff board swung by how far the player has moved, and in the void they do not move at all.
 * Here its middle line is a rope (Verlet integration with distance constraints) hung from the neck of the model as it is posed: the body moves the
 * neck, and the rest follows down its length, a little later the further down. Only the rider's own motion moves it: their rising and falling (with the
 * air that comes of it), their turning, the sway and lean of the torso, the legs behind it. The sheet is then laid out along the line, its rows
 * level with the shoulders, so it bends and swings as one piece and never crumples. In the model's own space, in pixels (y down, z out of the back), in
 * small equal steps of time whatever the frame rate. It starts from where vanilla's cape hangs when the ride begins and goes back to it as the ride ends.
 */
public final class TotkCloth {
    private TotkCloth() {}

    //? if <1.21.2 {
    /** Points across and down the cape (10 x 16 pixels), and simulation steps per tick. */
    private static final int NX = 9, NY = 17, N = NX * NY, STEPS = 6, ROUNDS = 12;
    private static final float H = 1f / STEPS, DX = 10f / (NX - 1), DY = 16f / (NY - 1);
    /** The fastest rise or fall the cloth feels (pixels a tick): the ride stops a fast float dead, which would throw it over their head. */
    private static final float FASTEST = 4.2f;

    /**
     * How a cape hangs: every ability has its own, so one can be changed without touching the others.
     *
     * @param weight the cloth's weight (pixels a tick a tick), and
     * @param air    how quickly it takes on the air's speed (share a tick): together, how it swings and how soon it settles
     * @param turn   how much of the player's turning leaves the cape behind: all of it would hold it straight out like a disc
     * @param side   how far it goes to a side (share of its length)
     * @param square how far its rows turn with the line as it swings to a side (1: it swings as one board; less: the hem stays more level, the sheet slants)
     * @param hips   how far the hem (and the top, less) faces the way the hips do instead of the shoulders, which a pose may have turned
     * @param legs   how much of the way out of a leg the cloth is pushed in a step: not all at once, or each kick knocks it
     */
    public record Hang(float weight, float air, float turn, float side, float square, float hips, float legs) {
        /** Ascend and Descend. */
        public static final Hang RIDE = new Hang(0.85f, 0.2f, 0.45f, 0.7f, 0.6f, 0f, 0.25f);
    }

    /**
     * What an ability tells the cape about its player at the moment they are drawn.
     *
     * @param key    one use of the ability: with a new one the cape starts from where vanilla's hangs
     * @param clock  ticks, running on evenly while they are drawn
     * @param turn   how far they have turned (radians), from anywhere
     * @param height how high they have come (blocks), from anywhere
     * @param fall   they fall (negative) or rise this fast whatever the height says (pixels a tick); NaN: by the height
     * @param apart  drawn in a scene of its own, by another clock: going in and out of it is a cut
     * @param laid   out of that scene they come straight into a crouch
     * @param swim   see TotkRide.clothSwim
     * @param crouched the cape lies on their back
     * @param airX   the air that comes past as they go over the ground, across (pixels a tick)
     * @param airZ   the same toward the back
     * @param paused not seen now: the cape waits
     * @param cloth  how much of it is cloth (1) and how much vanilla's cape (0), at the ends
     */
    public record Move(long key, float clock, float turn, float height, float fall, boolean apart, boolean laid, float[] swim, boolean crouched, float airX, float airZ, boolean paused, float cloth) {}

    /** An ability that moves the cape. */
    public interface Source {
        /** Whether this player is using it (or has only just stopped). */
        boolean has(int player);

        /** How they move now; null: not yet, vanilla's cape is drawn. */
        Move move(net.minecraft.client.player.AbstractClientPlayer p, float partial);

        /** How their cape hangs. */
        default Hang hang() {
            return Hang.RIDE;
        }
    }

    /** All of them; the first that has a player moves their cape. */
    public static final java.util.List<Source> SOURCES = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        SOURCES.add(new Source() {
            @Override
            public boolean has(int player) {
                return com.botwclimb.client.ascend.RideClient.get(player) != null;
            }

            @Override
            public Move move(net.minecraft.client.player.AbstractClientPlayer p, float partial) {
                return ride(p, partial);
            }
        });
    }

    private static Source source(int player) {
        for (Source s : SOURCES) if (s.has(player)) return s;
        return null;
    }

    /** The rider of an Ascend or Descend. */
    private static Move ride(net.minecraft.client.player.AbstractClientPlayer p, float partial) {
        var s = com.botwclimb.client.ascend.RideClient.get(p.getId());
        if (s == null || s.phase() < 1) return null;
        boolean hud = TotkRide.drawingHud();
        float since = TotkRide.since(p.level(), partial, s.since()), tp = TotkRide.since(p.level(), partial, s.phaseSince());
        float turn = hud ? TotkRide.voidTurn() : (TotkRide.spin(p.getId(), partial) - net.minecraft.util.Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot)) * net.minecraft.util.Mth.DEG_TO_RAD;
        float height = hud ? 0f : (float) (net.minecraft.util.Mth.lerp(partial, p.yo, p.getY()) - s.startY()) - TotkRide.sunk(p, partial);
        float end = s.phase() == 5 && !hud ? tp - ((s.kind() == 1 ? com.botwclimb.common.ascend.AscendRide.LANDED_HOME : com.botwclimb.common.ascend.AscendRide.ARRIVE) - 14f) : 0f;
        return new Move(s.since(), hud ? TotkRide.clothClock() : since, turn, height,
                hud ? (s.kind() == 0 ? 0f : -0.8f * FASTEST) : Float.NaN, // in the void they fall all the while, though drawn in one place; going up they swim (see step)
                hud, s.kind() == 0, TotkRide.clothSwim(p, partial, hud), s.kind() == 1 && s.phase() == 1, 0f, 0f, TotkRide.behindVoid(p), smooth(since / 8f) * (1f - smooth(end / 12f)));
    }

    private static final class Cloth {
        final float[] now = new float[NY * 3], before = new float[NY * 3], shown = new float[N * 3], normals = new float[N * 3]; // now, before: the middle line
        long key;
        float airX, airZ; // see Move
        float clock, left, turn, height, speed, last, still; // speed: how fast the rider rises (pixels a tick); last: how far they turned in the last step; still: ticks since the rider last moved; crouched: in the marker before a Return, the cape lying on their back
        boolean hud, crouched;
        float[] swim = new float[3]; // TotkRide.clothSwim
    }

    private static final java.util.Map<Integer, Cloth> CLOTHS = new java.util.HashMap<>();

    /** Once per client tick: forgets the capes of players whose ability is over. */
    static void tick() {
        if (!CLOTHS.isEmpty()) CLOTHS.keySet().removeIf(id -> source(id) == null);
    }

    /** Something the cape rests on: a box of the body, turned as the model is posed. Points inside are pushed out of its back. */
    private record Solid(org.joml.Matrix4f to, org.joml.Matrix4f from, float halfX, float y0, float y1, float back, float front, float firm) {
        static Solid of(org.joml.Matrix4f at, float halfX, float y0, float y1, float back, float front, float firm) {
            return new Solid(at, new org.joml.Matrix4f(at).invert(), halfX, y0, y1, back + 0.7f, front, firm);
        }
    }

    private static org.joml.Matrix4f at(org.joml.Matrix4f parent, net.minecraft.client.model.geom.ModelPart p) {
        return new org.joml.Matrix4f(parent).translate(p.x, p.y, p.z).rotateZYX(p.zRot, p.yRot, p.xRot);
    }

    private static Solid[] solids(net.minecraft.client.model.PlayerModel<?> m, org.joml.Matrix4f torso, float legs) {
        org.joml.Matrix4f none = new org.joml.Matrix4f();
        java.util.List<Solid> out = new java.util.ArrayList<>();
        out.add(Solid.of(at(none, m.head), 5f, -8f, -2f, 4f, -4f, 1f));
        for (var leg : new net.minecraft.client.model.geom.ModelPart[] {m.rightLeg, m.leftLeg}) {
            org.joml.Matrix4f hip = at(none, leg);
            var knee = com.botwclimb.client.PlayerJoints.joint(leg);
            out.add(Solid.of(hip, 6f, 0f, knee == null ? 12f : 6f, 2f, -2.5f, legs));
            if (knee != null) out.add(Solid.of(at(hip, knee), 6f, 0f, 6f, 2f - knee.z, -2.5f - knee.z, legs));
        }
        out.add(Solid.of(torso, 99f, -0.5f, 12f, 2f, -99f, 1f)); // last, so that nothing is ever left in the back
        return out.toArray(new Solid[0]);
    }

    /**
     * Draws a player's cape in place of vanilla's and says so; false if no ability of ours moves it.
     *
     * @param body the model's pose where the cape hangs from, before vanilla swings it; {@code swung} after
     */
    public static boolean draw(net.minecraft.client.model.PlayerModel<?> m, net.minecraft.client.player.AbstractClientPlayer p, float partial, org.joml.Matrix4f body, org.joml.Matrix3f normal,
                               org.joml.Matrix4f swung, com.mojang.blaze3d.vertex.VertexConsumer vc, int light, int overlay) {
        Source source = source(p.getId());
        Move s = source == null ? null : source.move(p, partial);
        if (s == null) return false;
        Hang hang = source.hang();
        boolean armor = !p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty();
        // where vanilla has its cape, in the model's space
        org.joml.Matrix4f rigid = new org.joml.Matrix4f(body).invert().mul(swung);
        float[] stiff = new float[N * 3];
        org.joml.Vector3f v = new org.joml.Vector3f();
        for (int j = 0; j < NY; j++) for (int i = 0; i < NX; i++) {
            v.set(5f - i * DX, j * DY + (armor ? -0.85f : 0f), armor ? -1.6f : -0.5f).div(16f);
            rigid.transformPosition(v);
            int q = (j * NX + i) * 3;
            stiff[q] = v.x * 16f;
            stiff[q + 1] = v.y * 16f;
            stiff[q + 2] = v.z * 16f;
        }
        org.joml.Matrix4f torso = at(new org.joml.Matrix4f(), m.body);
        float[] held = new float[NX * 3]; // the top edge, on the shoulders
        for (int i = 0; i < NX; i++) {
            v.set(-5f + i * DX, armor ? -0.85f : 0f, armor ? 3.6f : 2.7f);
            torso.transformPosition(v);
            held[i * 3] = v.x;
            held[i * 3 + 1] = v.y;
            held[i * 3 + 2] = v.z;
        }

        boolean hud = s.apart();
        float clock = s.clock(), turn = s.turn(), height = s.height();
        Cloth c = CLOTHS.get(p.getId());
        if (c == null || c.key != s.key()) {
            CLOTHS.put(p.getId(), c = new Cloth());
            c.key = s.key();
            for (int j = 0; j < NY; j++) for (int k = 0; k < 3; k++) c.now[j * 3 + k] = c.before[j * 3 + k] = stiff[(j * NX + NX / 2) * 3 + k];
            c.clock = clock;
            c.turn = turn;
            c.height = height;
            c.hud = hud;
        }
        if (!s.paused() && (clock > c.clock || c.hud != hud)) {
            float time = c.hud == hud ? Math.min(clock - c.clock, 3f) : H; // the void and the world are drawn by different clocks
            float turned = c.hud == hud ? net.minecraft.util.Mth.clamp((float) Math.IEEEremainder(turn - c.turn, 2 * Math.PI), -1.2f * time - 0.05f, 1.2f * time + 0.05f) : 0f;
            float rise = c.hud == hud ? (height - c.height) * 17f / time : 0f;
            if (Math.abs(rise) > 60f) rise = 0f; // moved there, not risen
            rise = Float.isNaN(s.fall()) ? FASTEST * (float) Math.tanh(rise / FASTEST) : s.fall();
            if (c.hud != hud) c.speed = rise; // a cut, not a jolt
            boolean laid = c.hud && !hud && s.laid();
            if (laid) { // out of the void straight into the crouch: laid on the back as it now leans, or the sudden lean would fling it up
                for (int j = 0; j < NY; j++) {
                    v.set(0f, j * DY, 3f + 0.06f * j * DY);
                    torso.transformPosition(v);
                    c.now[j * 3] = c.before[j * 3] = v.x;
                    c.now[j * 3 + 1] = c.before[j * 3 + 1] = v.y;
                    c.now[j * 3 + 2] = c.before[j * 3 + 2] = v.z;
                }
            }
            c.clock = clock;
            c.turn = turn;
            c.height = height;
            c.hud = hud;
            c.swim = s.swim();
            c.crouched = s.crouched();
            c.airX = s.airX();
            c.airZ = s.airZ();
            c.left += time;
            int n = (int) (c.left / H);
            c.left -= n * H;
            if (n > 0) {
                Solid[] solids = solids(m, torso, hang.legs());
                float[] neck = {(held[0] + held[NX * 3 - 3]) / 2, (held[1] + held[NX * 3 - 2]) / 2, (held[2] + held[NX * 3 - 1]) / 2}, from = {c.now[0], c.now[1], c.now[2]};
                if (laid) { // and come to rest before it is first seen
                    c.speed = 0f;
                    c.still = 99f;
                    for (int q = 0; q < 3; q++) c.now[q] = neck[q];
                    for (int k = 0; k < 40 * STEPS; k++) step(c, solids, 0f, 0f, hang);
                }
                float moved = Math.abs(neck[0] - from[0]) + Math.abs(neck[1] - from[1]) + Math.abs(neck[2] - from[2]);
                c.still = laid || c.swim[0] == 0f && c.airX == 0f && c.airZ == 0f && moved < 0.03f * time && Math.abs(rise) < 0.05f && Math.abs(turned) < 0.005f * time ? c.still + time : 0f;
                for (int k = 1; k <= n; k++) {
                    for (int q = 0; q < 3; q++) c.now[q] = net.minecraft.util.Mth.lerp((float) k / n, from[q], neck[q]);
                    step(c, solids, turned / time * H * hang.turn(), rise, hang); // at the speed they turn now, not all that this frame turned: frames and steps do not line up, and it would come in lumps
                }
            }
        }

        // between the last two steps, and from and back to vanilla's cape at the ends
        float w = s.cloth(), f = net.minecraft.util.Mth.clamp(c.left / H, 0f, 1f);
        sheet(c, held, f, hang);
        for (int q = 0; q < N * 3; q++) c.shown[q] = net.minecraft.util.Mth.lerp(w, stiff[q], c.shown[q]);
        mesh(c, body, normal, vc, light, overlay);
        return true;
    }

    /** Lays the sheet out along the middle line: every row level with the shoulders, turning only as far as the line bends under it. */
    private static void sheet(Cloth c, float[] held, float f, Hang hang) {
        float[] l = new float[NY * 3];
        for (int q = 0; q < l.length; q++) l[q] = net.minecraft.util.Mth.lerp(f, c.before[q], c.now[q]);
        float back = -(1f - f) * c.last, cos = (float) Math.cos(back), sin = (float) Math.sin(back); // both are as seen after the last step's turn, of which only this much has been drawn
        for (int q = 0; q < l.length; q += 3) {
            float x = l[q], z = l[q + 2];
            l[q] = x * cos + z * sin;
            l[q + 2] = z * cos - x * sin;
        }
        for (int k = 0; k < 3; k++) l[k] = (held[k] + held[(NX - 1) * 3 + k]) / 2;
        org.joml.Vector3f top = new org.joml.Vector3f(held[(NX - 1) * 3] - held[0], held[(NX - 1) * 3 + 1] - held[1], held[(NX - 1) * 3 + 2] - held[2]).normalize();
        org.joml.Vector3f along = new org.joml.Vector3f(), across = new org.joml.Vector3f(), out = new org.joml.Vector3f(), row = new org.joml.Vector3f();
        float full = Math.max(-c.speed, 0f) / FASTEST; // full: falling, it fills with air
        for (int j = 0; j < NY; j++) {
            int u = Math.max(j - 1, 0) * 3, d = Math.min(j + 1, NY - 1) * 3;
            along.set(l[d] - l[u], l[d + 1] - l[u + 1], l[d + 2] - l[u + 2]).normalize();
            float down = j / (NY - 1f), hips = hang.hips() * (0.4f + 0.6f * smooth((down - 0.35f) / 0.65f));
            row.set(top);
            if (hips > 0f) row.lerp(ACROSS, hips).normalize();
            float dot = row.dot(along) * hang.square() * Math.min(down * 3f, 1f);
            across.set(row).sub(along.x * dot, along.y * dot, along.z * dot).normalize();
            across.cross(along, out).normalize();
            for (int i = 0; i < NX; i++) {
                float x = (i - (NX - 1) / 2f) * DX, r = x / 5f, o = (0.9f * full * (float) Math.sin(Math.PI * down) + 0.3f * down) * (1f - r * r);
                int q = (j * NX + i) * 3;
                c.shown[q] = l[j * 3] + across.x * x + out.x * o;
                c.shown[q + 1] = l[j * 3 + 1] + across.y * x + out.y * o;
                c.shown[q + 2] = l[j * 3 + 2] + across.z * x + out.z * o;
            }
        }
    }

    /** The way across the hips, in the model's space. */
    private static final org.joml.Vector3f ACROSS = new org.joml.Vector3f(1f, 0f, 0f);

    private static float smooth(float x) {
        x = net.minecraft.util.Mth.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    /** One step of time, the neck already moved. {@code turned}: how far the rider turned in it (radians); {@code rise}: how fast they rise (pixels a tick). */
    private static void step(Cloth c, Solid[] solids, float turned, float rise, Hang hang) {
        float[] a = c.now, b = c.before;
        float was = c.speed;
        c.speed += (rise - c.speed) * (1f - (float) Math.exp(-1.5f * H));
        // seen from the rider: what they speed up by the cloth lags by, and the air comes past as fast as they go; falling, it also gets in between the cape and the back
        c.last = turned;
        float lag = c.speed - was, airY = c.speed, airZ = 1.2f * Math.max(-c.speed, 0f), take = 1f - (float) Math.exp(-(hang.air() + (c.crouched ? 1.6f * smooth(c.still / 2f) : 0.4f * smooth((c.still - 1f) / 5f))) * H); // on a rider who stands still it soon comes to rest
        // swimming, they are as if under water: it weighs little and drifts off the back, all of it; each stroke sweeps it in and down, each glide lets it
        // swing out again, and it sways to the side the body rolls away from
        float k = c.swim[0], surge = c.swim[1], airX = 0.7f * k * c.swim[2], weight = net.minecraft.util.Mth.lerp(k, hang.weight(), 0.28f);
        airY = net.minecraft.util.Mth.lerp(k, airY, 1.6f + 0.5f * surge);
        airZ = net.minecraft.util.Mth.lerp(k, airZ, 1.3f - 0.6f * surge);
        airX += c.airX;
        airZ += c.airZ;
        float[] rest = c.still > (c.crouched ? 2f : 4f) ? a.clone() : null;
        float cos = (float) Math.cos(turned), sin = (float) Math.sin(turned);
        for (int q = 3; q < a.length; q += 3) {
            for (float[] e : new float[][] {a, b}) { // the rider turned: the cloth, and the way it was going, stays where it was in the world
                float x = e[q], z = e[q + 2];
                e[q] = x * cos + z * sin;
                e[q + 2] = z * cos - x * sin;
            }
            float vx = (a[q] - b[q]) / H, vy = (a[q + 1] - b[q + 1]) / H, vz = (a[q + 2] - b[q + 2]) / H;
            vx += (airX - vx) * take;
            vy += (airY - vy) * take + weight * H + lag;
            vz += (airZ - vz) * take + Math.max(-lag, 0f) * 0.9f * q / a.length; // slowing down at the top of a jump, or stopped dead, the cloth runs on up and, with the back in its way, out: the hem the most
            b[q] = a[q];
            b[q + 1] = a[q + 1];
            b[q + 2] = a[q + 2];
            a[q] += vx * H;
            a[q + 1] += vy * H;
            a[q + 2] += vz * H;
        }
        for (int r = 0; r < ROUNDS; r++) {
            for (int j = 1; j < NY; j++) tie(a, j - 1, j, DY, 1f);
            for (int j = 4; j < NY; j++) tie(a, j - 4, j, 4 * DY, 0.06f); // cloth this thick bends in curves, not creases
        }
        for (int j = 1; j < NY; j++) {
            int q = j * 3;
            float most = j * DY, side = hang.side() * most, high = a[1] - 0.25f * most;
            float x = net.minecraft.util.Mth.clamp(a[q] - a[0], -side, side) + a[0]; // hung from both shoulders, it cannot go further round than this, nor over them
            b[q] += (x - a[q]) * 0.9f;
            a[q] = x;
            if (a[q + 1] < high) {
                b[q + 1] += (high - a[q + 1]) * 0.9f;
                a[q + 1] = high;
            }
        }
        for (Solid o : solids) for (int q = 3; q < a.length; q += 3) {
            POINT.set(a[q], a[q + 1], a[q + 2]);
            o.from.transformPosition(POINT);
            if (Math.abs(POINT.x) > o.halfX || POINT.y < o.y0 || POINT.y > o.y1 || POINT.z >= o.back || POINT.z < o.front) continue;
            POINT.z += (o.back - POINT.z) * (o.firm < 1f ? o.firm * (1f - 0.85f * k) : 1f); // swimming, the kicks hardly touch it
            o.to.transformPosition(POINT);
            b[q] += (POINT.x - a[q]) * 0.85f; // it comes to rest on the body instead of bouncing off
            b[q + 1] += (POINT.y - a[q + 1]) * 0.85f;
            b[q + 2] += (POINT.z - a[q + 2]) * 0.85f;
            a[q] = POINT.x;
            a[q + 1] = POINT.y;
            a[q + 2] = POINT.z;
        }
        if (rest != null) { // at rest on them it stays put: its weight and the push of the legs would keep it creeping to and fro (by then it has long fallen back: until then only once it has all but stopped, or it would stop in mid-air)
            float most = 0f;
            for (int q = 3; q < a.length; q++) most = Math.max(most, Math.abs(a[q] - rest[q]));
            if (most < (c.crouched || c.still > 14f ? 0.08f : 0.012f)) for (int q = 3; q < a.length; q++) a[q] = b[q] = rest[q];
        }
    }

    /** Pulls two points of the middle line towards their distance in the cloth. The neck never gives. */
    private static void tie(float[] a, int from, int to, float length, float stiff) {
        int p = from * 3, q = to * 3;
        float dx = a[q] - a[p], dy = a[q + 1] - a[p + 1], dz = a[q + 2] - a[p + 2], d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1e-4f) return;
        float k = (d - length) / d * stiff * (from == 0 ? 1f : 0.5f);
        if (from != 0) {
            a[p] += dx * k;
            a[p + 1] += dy * k;
            a[p + 2] += dz * k;
        }
        a[q] -= dx * k;
        a[q + 1] -= dy * k;
        a[q + 2] -= dz * k;
    }

    private static final org.joml.Vector3f POINT = new org.joml.Vector3f();
    private static final float[] NORMAL = new float[3];

    /** The way the outside of the cloth faces at a point. */
    private static void normal(float[] a, int i, int j, float[] out) {
        int l = (j * NX + Math.max(i - 1, 0)) * 3, r = (j * NX + Math.min(i + 1, NX - 1)) * 3, u = (Math.max(j - 1, 0) * NX + i) * 3, d = (Math.min(j + 1, NY - 1) * NX + i) * 3;
        float ax = a[r] - a[l], ay = a[r + 1] - a[l + 1], az = a[r + 2] - a[l + 2], bx = a[d] - a[u], by = a[d + 1] - a[u + 1], bz = a[d + 2] - a[u + 2];
        float x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx, n = (float) Math.sqrt(x * x + y * y + z * z);
        if (n < 1e-5f) n = 1f;
        out[0] = x / n;
        out[1] = y / n;
        out[2] = z / n;
    }

    /** The sheet, a pixel thick like vanilla's cape and with its texture: the outside, the inside and the four edges. */
    private static void mesh(Cloth c, org.joml.Matrix4f pose, org.joml.Matrix3f normal, com.mojang.blaze3d.vertex.VertexConsumer vc, int light, int overlay) {
        for (int j = 0; j < NY; j++) for (int i = 0; i < NX; i++) {
            normal(c.shown, i, j, NORMAL);
            System.arraycopy(NORMAL, 0, c.normals, (j * NX + i) * 3, 3);
        }
        Pen pen = new Pen(c, pose, normal, vc, light, overlay);
        for (int j = 0; j < NY - 1; j++) {
            float v0 = 1f + 16f * j / (NY - 1), v1 = 1f + 16f * (j + 1) / (NY - 1);
            for (int i = 0; i < NX - 1; i++) {
                float u0 = 11f - 10f * i / (NX - 1), u1 = 11f - 10f * (i + 1) / (NX - 1);
                pen.at(i, j, 1, u0, v0);
                pen.at(i + 1, j, 1, u1, v0);
                pen.at(i + 1, j + 1, 1, u1, v1);
                pen.at(i, j + 1, 1, u0, v1);
                u0 = 23f - u0;
                u1 = 23f - u1;
                pen.at(i, j, -1, u0, v0);
                pen.at(i, j + 1, -1, u0, v1);
                pen.at(i + 1, j + 1, -1, u1, v1);
                pen.at(i + 1, j, -1, u1, v0);
            }
            pen.edge(0, j, 0, j + 1, 11f, v0, 12f, v1, false);
            pen.edge(NX - 1, j, NX - 1, j + 1, 1f, v0, 0f, v1, false);
        }
        for (int i = 0; i < NX - 1; i++) {
            float x0 = 10f * i / (NX - 1), x1 = 10f * (i + 1) / (NX - 1);
            pen.edge(i, 0, i + 1, 0, 11f - x0, 1f, 11f - x1, 0f, true);
            pen.edge(i, NY - 1, i + 1, NY - 1, 21f - x0, 1f, 21f - x1, 0f, true);
        }
    }

    private record Pen(Cloth c, org.joml.Matrix4f pose, org.joml.Matrix3f normal, com.mojang.blaze3d.vertex.VertexConsumer vc, int light, int overlay) {
        void at(int i, int j, int side, float u, float v) {
            int q = (j * NX + i) * 3;
            float nx = c.normals[q], ny = c.normals[q + 1], nz = c.normals[q + 2];
            POINT.set(c.shown[q] + nx * 0.5f * side, c.shown[q + 1] + ny * 0.5f * side, c.shown[q + 2] + nz * 0.5f * side).div(16f);
            pose.transformPosition(POINT);
            float x = POINT.x, y = POINT.y, z = POINT.z;
            normal.transform(POINT.set(nx * side, ny * side, nz * side)).normalize();
            vc.addVertex(x, y, z, -1, u / 64f, v / 32f, overlay, light, POINT.x, POINT.y, POINT.z);
        }

        /** A strip across the cloth's thickness between two neighbouring points, seen from both sides. {@code along}: the texture runs along it in u, not v. */
        void edge(int i0, int j0, int i1, int j1, float u0, float v0, float u1, float v1, boolean along) {
            for (int s = 1; s >= -1; s -= 2) {
                at(i0, j0, s, u0, v0);
                at(i0, j0, -s, along ? u0 : u1, along ? v1 : v0);
                at(i1, j1, -s, u1, v1);
                at(i1, j1, s, along ? u1 : u0, along ? v0 : v1);
            }
        }
    }
    //?}
}
