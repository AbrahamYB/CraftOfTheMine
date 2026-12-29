package com.botwclimb.common.ascend;

import com.botwclimb.BotwClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Ascend and Descend: up through the ceiling overhead onto its top, and (the same key again near where they came up) back down to where they began; with Shift held, down into the nearest space below. This
 * class only finds the spot and checks the player may go; {@link AscendRide} does the ride.
 */
public final class Ascend {
    /** How far above the head the ceiling may be, and how much may be passed through, in blocks. */
    public static final int REACH = 20, DEPTH = 64;

    /** Where the player passes into the blocks (the ceiling's underside), and where the feet end up (x and z as they were, or just enough aside to fit). */
    public record Target(double ceilingY, double x, double feetY, double z) {}

    private Ascend() {}

    /**
     * The way up for a player with this bounding box: the first solid block straight overhead (centre column) within REACH of the
     * head, then the first top surface above it where the player fits, moved to within that column if a block beside it (uneven ground, a
     * wall) is in the way. Null if there is no ceiling, no room on top within DEPTH,
     * unbreakable blocks (bedrock, barriers) in the way, or lava on top.
     */
    public static Target find(Level level, AABB box) {
        int bx = Mth.floor((box.minX + box.maxX) / 2), bz = Mth.floor((box.minZ + box.maxZ) / 2);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double ceiling = Double.NaN;
        int first = Mth.floor(box.maxY - 1e-3), by = first;
        for (; by <= first + REACH + 1; by++) {
            pos.set(bx, by, bz);
            VoxelShape s = level.getBlockState(pos).getCollisionShape(level, pos);
            if (s.isEmpty() || by + s.max(Direction.Axis.Y) <= box.maxY + 1e-3) continue;
            ceiling = Math.max(by + s.min(Direction.Axis.Y), box.maxY);
            break;
        }
        if (Double.isNaN(ceiling) || ceiling - box.maxY > REACH) return null;
        for (int y = by; y <= by + DEPTH; y++) {
            pos.set(bx, y, bz);
            BlockState st = level.getBlockState(pos);
            VoxelShape s = st.getCollisionShape(level, pos);
            if (s.isEmpty()) continue;
            if (st.getDestroySpeed(level, pos) < 0) return null; // bedrock, barriers: no way through
            double feet = y + s.max(Direction.Axis.Y);
            double x = (box.minX + box.maxX) / 2, z = (box.minZ + box.maxZ) / 2, half = Math.min(box.getXsize() / 2 + 1e-4, 0.5);
            double inX = Mth.clamp(x, bx + half, bx + 1 - half), inZ = Mth.clamp(z, bz + half, bz + 1 - half);
            for (double[] to : new double[][] {{x, z}, {inX, z}, {x, inZ}, {inX, inZ}}) {
                AABB at = box.move(to[0] - x, feet - box.minY, to[1] - z);
                if (fits(level, at)) return new Target(ceiling, to[0], feet, to[1]);
            }
        }
        return null;
    }

    /** Room for this box, and no lava. A hair smaller than it is: standing right against a wall is touching it, not being in it. */
    private static boolean fits(Level level, AABB at) {
        return level.noCollision(at.deflate(1e-5)) && !lava(level, at);
    }

    private static boolean lava(Level level, AABB box) {
        return level.getBlockStates(box).anyMatch(s -> s.getFluidState().is(FluidTags.LAVA));
    }

    /** Blocks of open air above the spot (the player's box fits all the way), up to {@code max}: the ride comes down onto it from there. */
    private static double room(Level level, AABB at, double max) {
        double d = 0;
        while (d < max && level.noCollision(at.deflate(1e-5).move(0, d + 0.5, 0))) d += 0.5;
        return d;
    }

    /** How far this entity can rise before its head meets a block, at most {@code max}. */
    public static double headroom(net.minecraft.world.entity.Entity e, double max) {
        return headroom(e, e.getBoundingBox(), max);
    }

    /** The same for this entity if it stood in {@code box}. */
    public static double headroom(net.minecraft.world.entity.Entity e, AABB box, double max) {
        return net.minecraft.world.phys.shapes.Shapes.collide(Direction.Axis.Y, box, e.level().getBlockCollisions(e, box.expandTowards(0, max, 0)), max);
    }

    /**
     * The nearest space below a player with this (standing) bounding box: under solid blocks, in any column up to BACK_RADIUS blocks each way across, at
     * most DEPTH down, with room to stand, no liquid, and no unbreakable block on the way. The highest floor wins; among floors about as high
     * (BACK_HEIGHT), the one nearest to straight below, so a bump at the cave's far side does not pull them over there. Null if there is none.
     */
    public static net.minecraft.world.phys.Vec3 findBelow(Level level, AABB box) {
        double x = (box.minX + box.maxX) / 2, z = (box.minZ + box.maxZ) / 2;
        int bx = Mth.floor(x), bz = Mth.floor(z), r = (int) BACK_RADIUS;
        java.util.List<net.minecraft.world.phys.Vec3> found = new java.util.ArrayList<>();
        double highest = Double.NEGATIVE_INFINITY;
        for (int cx = bx - r; cx <= bx + r; cx++) for (int cz = bz - r; cz <= bz + r; cz++) {
            net.minecraft.world.phys.Vec3 v = below(level, box, x, z, cx, cz);
            if (v == null) continue;
            found.add(v);
            highest = Math.max(highest, v.y);
        }
        net.minecraft.world.phys.Vec3 best = null;
        double near = Double.MAX_VALUE;
        for (net.minecraft.world.phys.Vec3 v : found) {
            double d = (v.x - x) * (v.x - x) + (v.z - z) * (v.z - z);
            if (v.y < highest - BACK_HEIGHT || d >= near) continue;
            near = d;
            best = v;
        }
        return best;
    }

    /** The first spot in this column, under solid blocks below the feet, where the player can stand. */
    private static net.minecraft.world.phys.Vec3 below(Level level, AABB box, double x, double z, int cx, int cz) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double half = Math.min(box.getXsize() / 2 + 1e-4, 0.5), inX = Mth.clamp(x, cx + half, cx + 1 - half), inZ = Mth.clamp(z, cz + half, cz + 1 - half);
        boolean own = cx == Mth.floor(x) && cz == Mth.floor(z), under = false; // under: past something solid, so in a space of its own and not just further down a hillside
        int top = Mth.floor(box.minY - 1e-3);
        for (int y = top; y >= top - DEPTH; y--) {
            pos.set(cx, y, cz);
            BlockState st = level.getBlockState(pos);
            VoxelShape s = st.getCollisionShape(level, pos);
            if (s.isEmpty()) continue;
            double feet = y + s.max(Direction.Axis.Y);
            if (under && feet + box.getYsize() <= box.minY) for (double[] to : new double[][] {{own ? x : cx + 0.5, own ? z : cz + 0.5}, {inX, inZ}, {cx + 0.5, cz + 0.5}}) {
                AABB at = box.move(to[0] - x, feet - box.minY, to[1] - z);
                if (fits(level, at) && !level.containsAnyLiquid(at)) return new net.minecraft.world.phys.Vec3(to[0], feet, to[1]);
            }
            if (st.getDestroySpeed(level, pos) < 0) return null; // bedrock: to stand on, but not to pass
            under = true;
        }
        return null;
    }

    /** A way between a spot below (s) and one on top (t). {@code fixed}: made by going down with Shift, so the way up leads to that very spot on top again, not just straight up. */
    private record Back(Level level, double sx, double sy, double sz, double tx, double ty, double tz, boolean fixed) {
        boolean nearTop(ServerPlayer p) {
            return level == p.level() && nearBack(p.getX() - tx, p.getY() - ty, p.getZ() - tz);
        }

        boolean nearBottom(ServerPlayer p) {
            return level == p.level() && nearBack(p.getX() - sx, p.getY() - sy, p.getZ() - sz);
        }
    }

    /** The way back down of everyone who came up somewhere. Only in memory, and for this very player: never saved, and gone once used, or they Ascend again, die or change dimension. */
    private static final java.util.Map<ServerPlayer, Back> BACKS = new java.util.WeakHashMap<>();
    /** The ways back up of everyone who went down with Shift, the latest first (down several levels, the key leads back up through each of them). Kept as BACKS are. */
    private static final java.util.Map<ServerPlayer, java.util.ArrayDeque<Back>> UPS = new java.util.WeakHashMap<>();
    private static final int UPS_KEPT = 16;

    public static void remember(ServerPlayer p, double tx, double ty, double tz) {
        BACKS.put(p, new Back(p.level(), p.getX(), p.getY(), p.getZ(), tx, ty, tz, false));
    }

    public static boolean canDescend(ServerPlayer p) {
        Back b = BACKS.get(p);
        return b != null && p.isAlive() && b.nearTop(p);
    }

    /** A player goes down from where they stand to this spot with Shift: from there the key alone brings them back to exactly here. */
    public static void rememberUp(ServerPlayer p, double sx, double sy, double sz) {
        keepUp(p, new Back(p.level(), sx, sy, sz, p.getX(), p.getY(), p.getZ(), true));
    }

    private static void keepUp(ServerPlayer p, Back b) {
        var ups = UPS.computeIfAbsent(p, k -> new java.util.ArrayDeque<>());
        ups.removeIf(u -> nearBack(u.sx - b.sx, u.sy - b.sy, u.sz - b.sz)); // the same spot below again: the latest way counts
        ups.addFirst(b);
        while (ups.size() > UPS_KEPT) ups.removeLast();
    }

    /** Where the key alone takes a player back up to: the spot they went down from with Shift, while they are near where that brought them; null if none. */
    public static net.minecraft.world.phys.Vec3 wayUp(ServerPlayer p) {
        Back b = up(p);
        return b == null ? null : new net.minecraft.world.phys.Vec3(b.tx, b.ty, b.tz);
    }

    private static Back up(ServerPlayer p) {
        var ups = UPS.get(p);
        if (ups != null) for (Back b : ups) if (b.nearBottom(p)) return b;
        return null;
    }

    /**
     * Every tick of a player who is not riding: dying or changing dimension forgets the ways back. Walking off does not: back inside the zone, the key is
     * Descend again, whatever hangs overhead (a tree they came up under).
     */
    public static void tick(ServerPlayer p) {
        Back b = BACKS.get(p);
        if (b != null && (!p.isAlive() || b.level != p.level())) BACKS.remove(p);
        var ups = UPS.get(p);
        if (ups != null && (!p.isAlive() || !ups.isEmpty() && ups.peekFirst().level != p.level())) UPS.remove(p);
    }

    /** How near (blocks, each way across, and up or down) the spot they came up at a player must be for the key to take them back down. */
    public static final double BACK_RADIUS = 4, BACK_HEIGHT = 2;

    /** Whether a player this far from the spot they came up at may Descend: a box 4 blocks each way across and 2 up or down, so not from up a tall tree beside it. */
    public static boolean nearBack(double dx, double dy, double dz) {
        double e = 1e-3;
        return Math.abs(dx) <= BACK_RADIUS + e && Math.abs(dz) <= BACK_RADIUS + e && Math.abs(dy) <= BACK_HEIGHT + e;
    }

    /** Ascend is learned at the stamina altar for an Echo Shard; in creative everyone has it. */
    public static boolean knows(ServerPlayer p) {
        return p.isCreative() || p.getData(BotwClimb.ASCEND_LEARNED);
    }

    /** Whether this player may start a ride at all now. */
    private static boolean free(ServerPlayer p) {
        return !AscendRide.isRiding(p) && p.isAlive() && !p.isSpectator() && !p.isSleeping() && !p.isPassenger() && !p.isVehicle() && !p.isFallFlying()
                && p.getData(BotwClimb.CLIMB).state == com.botwclimb.common.climb.ClimbState.NONE && !p.getData(BotwClimb.PARAGLIDER).gliding;
    }

    /**
     * The Ascend key, from the player's client. Near where going down with Shift brought them, it is the way back up to where they went down from. Near
     * where their last Ascend came up, it is Descend: back down to where that Ascend began. Anywhere else it is Ascend. Every check is made here.
     */
    public static void request(ServerPlayer p) {
        if (!free(p)) return;
        AABB box = p.getBoundingBox();
        Back u = knows(p) ? up(p) : null;
        if (u != null) {
            AABB at = box.move(u.tx - p.getX(), u.ty - p.getY(), u.tz - p.getZ());
            if (fits(p.level(), at)) { // built over since: then it is an Ascend like any other
                UPS.get(p).remove(u);
                BACKS.put(p, u);
                AscendRide.start(p, false, u.tx, u.ty, u.tz, room(p.level(), at, 64), headroom(p, REACH + 1));
                return;
            }
        }
        if (canDescend(p)) {
            descend(p, box);
            return;
        }
        if (!knows(p)) return; // not learned yet: the key does nothing
        Target t = find(p.level(), box);
        if (t == null) return;
        AABB at = box.move(t.x() - p.getX(), t.feetY() - box.minY, t.z() - p.getZ());
        remember(p, t.x(), t.feetY(), t.z());
        AscendRide.start(p, false, t.x(), t.feetY(), t.z(), room(p.level(), at, 64), headroom(p, REACH + 1));
    }

    /** Back down to where the Ascend that brought them here began, which uses that way up: nothing if the spot has been built over. */
    private static boolean descend(ServerPlayer p, AABB box) {
        Back b = BACKS.get(p);
        AABB at = box.move(b.sx - p.getX(), b.sy - p.getY(), b.sz - p.getZ());
        if (!fits(p.level(), at)) return false;
        BACKS.remove(p);
        if (b.fixed) keepUp(p, b);
        AscendRide.start(p, true, b.sx, b.sy, b.sz, room(p.level(), at, 64), 0);
        return true;
    }

    /**
     * The Ascend key with Shift held: down into the nearest space below (see findBelow), wherever they stand and however they got there; never up. From the ground only, as
     * the way back up leads to this very spot. Near where an Ascend came up it is that Ascend's Descend instead, so it is used up like any other.
     */
    public static void requestDown(ServerPlayer p) {
        if (!free(p) || !knows(p) || !p.onGround()) return;
        AABB box = p.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(p.position()); // Shift makes them sneak: the space must be high enough to stand in
        if (canDescend(p) && descend(p, box)) return;
        net.minecraft.world.phys.Vec3 to = findBelow(p.level(), box);
        if (to == null) return;
        BACKS.remove(p); // gone down from that zone some other way: the key up there must not pull them back later
        rememberUp(p, to.x, to.y, to.z);
        AscendRide.start(p, true, to.x, to.y, to.z, room(p.level(), box.move(to.subtract(p.position())), 64), 0);
    }
}
