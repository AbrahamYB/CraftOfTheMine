package com.botwclimb.common.ascend;

import com.botwclimb.BotwClimb;
import com.botwclimb.network.AscendRidePayload;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The ride of an Ascend or a Descend, server side: the player floats up to the ceiling (or sinks into the ground), and while their screen
 * shows only the void they are moved to the spot {@link Ascend} found, in the same world. Nothing is placed in the world; everything that
 * is seen is drawn by the clients from the phase this class announces.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID)
public final class AscendRide {
    /** Going up: ticks the ribbons take to gather; the longest rise or sinking; the pause in the void; and the whole-ride limit. */
    private static final int GRAB_UP = 44, RISE_MAX = 60, HOLD = 6, TIMEOUT = 400;
    /** Descend (all of it a little quicker than going up): ticks before the marker pulls the rider under, held in the void, and on the ground after landing. */
    public static final int GRAB_HOME = 36, HOLD_HOME = 5, LANDED_HOME = 32;
    /** How high the void's climb and fall are paced for, in blocks (an Ascend itself stays under its ceiling). */
    public static final int RISE_HEIGHT = 60;
    /** How far a Descend sinks through the ground before the rider is moved. */
    public static final int SINK_DEPTH = 16;
    /** Going up: ticks the rider floats up through the ribbons in the world before the climb begins (the clients cut to the void as it ends). */
    public static final int FLOAT_TICKS = 57;
    /** Going up: ticks of the float the rider rises for; then they stop dead, as if they hit something (the rumble and the camera's jolt), and hang until they pass through (the cut). */
    public static final int FLOAT_RISE = 33;
    /** Going up: ticks the rider is held in the void before they are moved (the void's sound covers about 3.8 s of void). */
    public static final int HOLD_UP = HOLD + 14;
    /** The float's speed: FLOAT_SPEED at first, FLOAT_ACCEL more each tick (about 7 blocks in all, through three crossings of the ribbons). */
    public static final double FLOAT_SPEED = 0.02, FLOAT_ACCEL = 0.008;
    /** An Ascend through at most this many blocks (the underside of the first one overhead to the top they land on) skips the void. */
    public static final int BRIEF_SPAN = 8;
    /** Ticks a rider who came up is held after touching down: they crouch in a ripple, jump, land, and the landing glow plays (TotkRide). */
    public static final int ARRIVE = 88; // TotkRide's jump lands 44 ticks in (after the wait); the flames' last flakes are gone 44 ticks later
    /** Ticks a Descend waits in its marker before it starts to sink. */
    public static final int SINK_DELAY = 11; // long enough for the rider's turn and the arms going up to be seen (at 6 it read as a glitch); 16, then 13, felt too slow
    /** Blocks per tick: the rise starts at START_SPEED, gains ACCEL each tick, and tops out at MAX_SPEED, both ways. */
    public static final double MAX_SPEED = 2.6, START_SPEED = 0.5, ACCEL = 0.32;
    private static final Logger LOG = LogUtils.getLogger();
    private static final int DESCENT_MAX = 120;
    /** Blocks above the ground at which a Descend's rider leaves the void and drifts the rest of the way down (TotkRide.land). */
    public static final float HOME_SLOW = 7f; // high enough that they are seen coming down while they turn, not only touching down
    /** Blocks above the ground a Descend's rider is moved to: just over HOME_SLOW, so the void lasts about 0.9 s, as in the recording of its sound. */
    private static final double HOME_DROP = 9.5;
    /** Ticks a Descend's drop waits at most for the rider's game to show the spot (a client without the mod never says). */
    private static final int LOAD_WAIT = 60;
    private static final String RIDING_TAG = BotwClimb.MOD_ID + ":ascend_ride";
    /** Where a Descend began, saved with the player until they are moved: cut off before that, they are inside the ground. */
    private static final String START_TAG = BotwClimb.MOD_ID + ":ascend_start_";
    private static final Map<UUID, Ride> RIDES = new HashMap<>();

    private static final class Ride {
        /** A Descend: the rider sinks through the ground; an Ascend floats up. */
        final boolean sink;
        /** An Ascend through so little that there is no void: from the float straight onto the top. */
        boolean brief;
        /** The ground the rider comes down to; the start of the ride until they have been moved. */
        double x, y, z;
        int phase = 1, t, phaseT;
        /** The rider has been moved to the spot. */
        boolean moved;
        /** Descend: the rider's game shows the spot they were moved to; until then (at most LOAD_WAIT ticks) the drop waits at the top, or a slow load would hide most of it. */
        boolean loaded;
        int waited;
        /** Where the ride ends (feet x, y, z); a Descend drops onto it from at most {@code room} blocks above. */
        final double[] spot;
        final double room;
        /** Ascend: the float's speed is scaled by this so the head meets the ceiling at the rumble and the camera's jolt. */
        final double floatScale;

        Ride(ServerPlayer p, boolean sink, double[] spot, double room, double floatScale) {
            this.sink = sink;
            this.spot = spot;
            this.room = room;
            this.floatScale = floatScale;
            x = p.getX();
            y = p.getY();
            z = p.getZ();
        }
    }

    private AscendRide() {}

    /** The rider's game says it shows the spot they were moved to. */
    public static void loaded(ServerPlayer p) {
        Ride r = RIDES.get(p.getUUID());
        if (r != null && r.phase == 4) r.loaded = true;
    }

    public static boolean isRiding(ServerPlayer p) {
        return RIDES.containsKey(p.getUUID());
    }

    /**
     * Starts an Ascend, or ({@code down}) a Descend, that ends at x, y, z in this world. {@code room}: the blocks of open air above that spot,
     * which a Descend comes down through; {@code headroom}: the blocks between an Ascend's head and its ceiling.
     */
    public static void start(ServerPlayer p, boolean down, double x, double y, double z, double room, double headroom) {
        if (isRiding(p)) return;
        Ride r = new Ride(p, down, new double[] {x, y, z}, room, headroom / FLOAT_HEIGHT);
        r.brief = !down && y - (p.getBoundingBox().maxY + headroom) <= BRIEF_SPAN + 1e-3;
        RIDES.put(p.getUUID(), r);
        p.setNoGravity(true);
        p.getPersistentData().putBoolean(RIDING_TAG, true); // no gravity is saved with the player, so a ride cut short must be undone on the next login
        if (down) {
            p.getPersistentData().putDouble(START_TAG + "x", r.x);
            p.getPersistentData().putDouble(START_TAG + "y", r.y);
            p.getPersistentData().putDouble(START_TAG + "z", r.z);
        }
        send(p, r);
    }

    /** Ticks an Ascend's float takes to bring the head to the ceiling. */
    private static final int HIT_TICKS = FLOAT_RISE - 3;
    /** Blocks a ride up floats in HIT_TICKS. */
    private static final double FLOAT_HEIGHT;
    static {
        double h = 0;
        for (int t = 1; t <= HIT_TICKS; t++) h += FLOAT_SPEED + FLOAT_ACCEL * t;
        FLOAT_HEIGHT = h;
    }

    /** Ticks a climb of RISE_HEIGHT would take after the float: an Ascend, held under its ceiling, stays in the void that long. */
    private static final int CLIMB_TICKS;
    static {
        int t = 0;
        for (double h = 0; h < RISE_HEIGHT; ) h += Math.min(MAX_SPEED, START_SPEED + ACCEL * ++t);
        CLIMB_TICKS = t;
    }

    /**
     * Ticks a fall of RISE_HEIGHT would take. An Ascend is put on the ground right away but waits that long there, still in the void: the void's sound is made for that length, and would otherwise run on into the crouch.
     */
    public static final int DROP_TICKS;
    static {
        int t = 1;
        for (double h = RISE_HEIGHT; h > 0.02; t++) h -= Math.min(h, Math.min(MAX_SPEED, 0.3 + 0.2 * h));
        DROP_TICKS = t;
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Ride r = RIDES.get(p.getUUID());
        if (r == null) {
            Ascend.tick(p);
            return;
        }
        r.t++;
        r.phaseT++;
        p.fallDistance = 0;
        p.setPose(net.minecraft.world.entity.Pose.STANDING); // sunk in the ground the game would make the rider crouch or crawl, which jerks the drawn model
        if (p.connection != null) p.connection.aboveGroundTickCount = 0; // a dedicated server kicks anyone who floats for 80 ticks
        switch (r.phase) {
            case 1 -> {
                hold(p);
                if (r.t >= (r.sink ? GRAB_HOME : GRAB_UP)) next(p, r, 2);
            }
            case 2 -> {
                if (r.sink) { // the rider's own client moves them straight down, through anything in the way
                    p.noPhysics = true;
                    double sunk = r.y - p.getY();
                    if (sunk >= SINK_DEPTH || r.phaseT >= RISE_MAX + SINK_DELAY || r.phaseT > 6 + SINK_DELAY && sunk < 0.5 * (r.phaseT - SINK_DELAY)) next(p, r, 3);
                } else if (r.brief && r.phaseT >= FLOAT_TICKS) {
                    travel(p, r);
                    next(p, r, 5);
                } else {
                    int climb = r.phaseT - FLOAT_TICKS; // first the rider floats up to the ceiling (the clients cut to the void as that ends), then is held against it as long as the climb in the void lasts
                    double v = climb > 0 ? Math.min(MAX_SPEED, START_SPEED + ACCEL * climb)
                            : r.phaseT <= HIT_TICKS ? (FLOAT_SPEED + FLOAT_ACCEL * r.phaseT) * r.floatScale // quicker or slower, so the head meets the ceiling at the rumble
                            : 0.1; // then pressed lightly against it, in case a late packet left it short
                    lift(p, v);
                    if (climb >= CLIMB_TICKS || p.getY() - r.y >= RISE_HEIGHT) next(p, r, 3);
                }
            }
            case 3 -> {
                hold(p);
                if (r.phaseT >= (r.sink ? HOLD_HOME : HOLD_UP)) {
                    travel(p, r);
                    next(p, r, 4);
                }
            }
            case 4 -> {
                if (r.sink && !r.loaded && r.waited++ < LOAD_WAIT) { hold(p); r.phaseT = 0; break; }
                if (!r.sink) { // an Ascend is already on the ground
                    hold(p);
                    if (r.phaseT >= DROP_TICKS) next(p, r, 5);
                    break;
                }
                double remaining = p.getY() - r.y;
                double rem = Math.max(remaining, 0);
                // fast from high up, then its last blocks (seen in the world, out of the void) drift down, slowly enough to see the rider turn
                lift(p, -Math.min(rem, rem < HOME_SLOW ? 0.123 + 0.16 * rem : Math.min(MAX_SPEED, (0.3 + 0.2 * rem) * 1.57))); // never past the floor, so it ends on it without a jump
                if (remaining <= 0.02 || p.onGround() && r.phaseT > 5 || r.phaseT >= DESCENT_MAX) { // never leave the rider hanging
                    p.teleportTo(r.x, r.y, r.z);
                    next(p, r, 5);
                }
            }
            case 5 -> {
                hold(p);
                if (r.phaseT >= (r.sink ? LANDED_HOME : ARRIVE)) end(p, r); // after a Descend the turn stops first (TotkRide.SPIN_STOP), then the landing plays (and its strands fade)
            }
        }
        if (RIDES.containsKey(p.getUUID()) && r.t > TIMEOUT) end(p, r);
    }

    /** The hidden move: an Ascend appears on top of the ceiling itself, crouching (the arrival begins with the crouch); a Descend comes down out of the void onto the ground it left. */
    private static void travel(ServerPlayer p, Ride r) {
        r.loaded = false;
        r.waited = 0;
        r.moved = true;
        forgetStart(p);
        r.x = r.spot[0];
        r.y = r.spot[1];
        r.z = r.spot[2];
        p.teleportTo(r.x, r.y + (r.sink ? Math.min(r.room, HOME_DROP) : 0), r.z);
        p.noPhysics = false;
        hold(p);
    }

    /**
     * No gravity is saved with the player, so a game closed or killed mid-ride would leave them floating for good. The marker is
     * saved in the same file, so it is there whenever that happened; a survival player who floats without it (a save from before
     * the marker existed) is freed too.
     */
    /**
     * The rider sinks through solid ground on a Descend and is held inside it for a moment, and Player.tick() clears
     * the no-clip flag at the start of every tick, so the game would count the rider as stuck in a wall and hurt them (a rider with
     * little health died of it). Nothing of the ride is meant to hurt: no wall damage, and no fall damage at the end.
     */
    @SubscribeEvent
    public static void onDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && isRiding(p)
                && (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) || event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FALL))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        boolean cut = p.getPersistentData().contains(RIDING_TAG);
        if (!cut) return; // only a ride that was cut off: no-gravity from another mod or command is left alone
        p.getPersistentData().remove(RIDING_TAG);
        p.setNoGravity(false);
        p.setDeltaMovement(0, 0, 0);
        var data = p.getPersistentData();
        if (data.contains(START_TAG + "y")) { // the game stopped while they sank: back to where they began
            p.teleportTo(com.botwclimb.common.Compat.getDouble(data, START_TAG + "x"), com.botwclimb.common.Compat.getDouble(data, START_TAG + "y"),
                    com.botwclimb.common.Compat.getDouble(data, START_TAG + "z"));
            forgetStart(p);
        }
        setDown(p);
    }

    private static void forgetStart(ServerPlayer p) {
        for (String axis : new String[] {"x", "y", "z"}) p.getPersistentData().remove(START_TAG + axis);
    }

    /** A rider who died must not keep the ride: the respawned player has the same id. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !RIDES.containsKey(p.getUUID())) return;
        RIDES.remove(p.getUUID());
        p.getPersistentData().remove(RIDING_TAG);
        forgetStart(p);
        p.setNoGravity(false);
        p.noPhysics = false;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Ride r = RIDES.get(p.getUUID());
        if (r != null) end(p, r);
    }

    private static void hold(ServerPlayer p) {
        p.setDeltaMovement(0, 0, 0);
        p.hurtMarked = true;
    }

    private static void lift(ServerPlayer p, double dy) {
        p.setDeltaMovement(0, dy, 0);
        p.hurtMarked = true;
    }

    private static void next(ServerPlayer p, Ride r, int phase) {
        r.phase = phase;
        r.phaseT = 0;
        LOG.info("Ascend ride of {}: phase {} at y={} (ground y={}, tick {})", p.getName().getString(), phase, p.getY(), r.y, r.t);
        send(p, r);
    }

    private static void end(ServerPlayer p, Ride r) {
        LOG.info("Ascend ride of {} ended at tick {}", p.getName().getString(), r.t);
        RIDES.remove(p.getUUID());
        p.getPersistentData().remove(RIDING_TAG);
        p.setNoGravity(false);
        p.noPhysics = false;
        p.setDeltaMovement(0, 0, 0);
        p.hurtMarked = true;
        forgetStart(p);
        if (r.sink && !r.moved) p.teleportTo(r.x, r.y, r.z); // cut off while still in the ground (or wherever a modified client went from there): back to where they began
        setDown(p);
        com.botwclimb.common.Net.toWatchers(p, new AscendRidePayload(p.getId(), 0, (float) r.y, r.sink ? 1 : 0), true);
    }

    /** A rider whose ride was cut short in the air (timeout, logout, crash) is put on the ground below, so letting go never means a long fall. */
    private static void setDown(ServerPlayer p) {
        if (p.onGround()) return;
        ServerLevel level = com.botwclimb.common.Compat.level(p);
        level.getChunkAt(p.blockPosition()); // a player just logged in may not have their chunk yet, and an unloaded chunk has no floor
        AABB box = p.getBoundingBox();
        if (!level.noCollision(box)) return; // inside something: leave it to the game
        for (int d = 1; d <= 160; d++) {
            AABB lower = box.move(0, -d, 0);
            if (!level.noCollision(lower)) { // the first step down that hits something; walk back up to just above it
                double dy = -d + 1;
                while (level.noCollision(box.move(0, dy - 0.05, 0))) dy -= 0.05;
                p.teleportTo(p.getX(), p.getY() + dy, p.getZ());
                return;
            }
        }
    }

    private static void send(ServerPlayer p, Ride r) {
        com.botwclimb.common.Net.toWatchers(p, new AscendRidePayload(p.getId(), r.phase, (float) r.y, r.sink ? 1 : r.brief ? 2 : 0), true);
    }
}
