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
 * Ascend and Descend: the terminal ride, all of it (the gathering, the ribbons, the void, the arrival), but in the world the player is in:
 * up through the ceiling overhead onto its top, and (the same key again near where they came up) back down to where they began. This
 * class only finds the spot and checks the player may go; {@link com.botwclimb.common.shrine.TerminalRide} does the ride.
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
        AABB box = e.getBoundingBox();
        return net.minecraft.world.phys.shapes.Shapes.collide(Direction.Axis.Y, box, e.level().getBlockCollisions(e, box.expandTowards(0, max, 0)), max);
    }

    /** Keys in the player's saved data: where their last Ascend began and ended (so the same key takes them back down near the top). */
    private static final String BACK = BotwClimb.MOD_ID + ":ascend_back_";
    /** How near (blocks, across and up or down) the spot they came up at a player must be for the key to take them back down. */
    public static final double BACK_RADIUS = 4, BACK_HEIGHT = 2;

    /** Whether a player this far from the spot they came up at may Descend: both limits hold, so not from up a tall tree beside it. */
    public static boolean nearBack(double dx, double dy, double dz) {
        return dx * dx + dz * dz <= BACK_RADIUS * BACK_RADIUS && Math.abs(dy) <= BACK_HEIGHT + 1e-3;
    }

    /**
     * The Ascend key, from the player's client. Near where their last Ascend came up, it is Descend: the ride home, back down to where that
     * Ascend began. Anywhere else it is Ascend. Every check is made here.
     */
    public static void request(ServerPlayer p) {
        var climb = p.getData(BotwClimb.CLIMB);
        if (com.botwclimb.common.shrine.TerminalRide.isRiding(p)) return;
        if (!p.isAlive() || p.isSpectator() || p.isSleeping() || p.isPassenger() || p.isVehicle() || p.isFallFlying()
                || climb.state != com.botwclimb.common.climb.ClimbState.NONE || p.getData(BotwClimb.PARAGLIDER).gliding) return;
        AABB box = p.getBoundingBox();
        var data = p.getPersistentData();
        if (data.contains(BACK + "dim") && com.botwclimb.common.Nbt.getString(data, BACK + "dim").equals(p.level().dimension().location().toString())) {
            double tx = com.botwclimb.common.Nbt.getDouble(data, BACK + "tx"), ty = com.botwclimb.common.Nbt.getDouble(data, BACK + "ty"), tz = com.botwclimb.common.Nbt.getDouble(data, BACK + "tz");
            if (nearBack(p.getX() - tx, p.getY() - ty, p.getZ() - tz)) {
                double sx = com.botwclimb.common.Nbt.getDouble(data, BACK + "sx"), sy = com.botwclimb.common.Nbt.getDouble(data, BACK + "sy"), sz = com.botwclimb.common.Nbt.getDouble(data, BACK + "sz");
                AABB at = box.move(sx - p.getX(), sy - p.getY(), sz - p.getZ());
                if (!fits(p.level(), at)) return;
                for (String k : new String[] {"dim", "sx", "sy", "sz", "tx", "ty", "tz"}) data.remove(BACK + k);
                com.botwclimb.common.shrine.TerminalRide.startTo(p, true, sx, sy, sz, room(p.level(), at, 64), 0);
                return;
            }
        }
        Target t = find(p.level(), box);
        if (t == null) return;
        AABB at = box.move(t.x() - p.getX(), t.feetY() - box.minY, t.z() - p.getZ());
        data.putString(BACK + "dim", p.level().dimension().location().toString());
        data.putDouble(BACK + "sx", p.getX());
        data.putDouble(BACK + "sy", p.getY());
        data.putDouble(BACK + "sz", p.getZ());
        data.putDouble(BACK + "tx", t.x());
        data.putDouble(BACK + "ty", t.feetY());
        data.putDouble(BACK + "tz", t.z());
        com.botwclimb.common.shrine.TerminalRide.startTo(p, false, t.x(), t.feetY(), t.z(), room(p.level(), at, 64), headroom(p, REACH + 1));
    }
}
