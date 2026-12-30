package com.botwclimb.ultrahand;

import com.botwclimb.BotwClimb;
import com.botwclimb.common.Net;
import com.botwclimb.common.climb.ClimbState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ultrahand, server side: a player lifts a block, carries it through the air, turns it, and glues it to another one.
 * <p>
 * A lifted block is a vanilla falling block entity with our tag on it, so it is saved with the world like any other: whatever happens to the
 * player or the server, it comes down and becomes a block again. We move it ourselves (its own tick is cancelled): vanilla breaks a falling
 * block that lands badly and loses what was inside it.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID)
public final class Ultrahand {
    private Ultrahand() {}

    /** What Ultrahand can lift. */
    public static final TagKey<Block> MOVABLE = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultrahand"));

    /** The phases: nothing, looking for something, holding it, pulling it into place, stuck (sent once, for the effect; the player is out of it by then). */
    public static final int OFF = 0, AIM = 1, HOLD = 2, PULL = 3, STUCK = 4;

    public static final float REACH = 16f, NEAR = 2.2f, FAR = 14f;
    /** How far above the line of sight a held block hangs, so the head is not in front of it. */
    public static final float RISE = 0.8f;
    /** Ticks the pull into place takes. */
    public static final int PULL_TICKS = 9;
    /** How close (middle to middle) the held block has to be to a free place beside a movable block for the glue to reach. */
    private static final double GLUE = 1.9;
    private static final String TAG = "botwclimb_ultrahand";

    private static final class Act {
        int phase = AIM, age, turn, tip;
        float dist = 4f, yaw;
        FallingBlockEntity block;
        BlockPos glue;
        Direction side;
        Vec3 from;
        Quaternionf fromTurn;
    }

    private static final Map<UUID, Act> ACTS = new HashMap<>();

    /** Whether a block is one Ultrahand can lift, as it stands. */
    public static boolean movable(BlockState s, BlockGetter level, BlockPos pos) {
        return s.is(MOVABLE) && s.getDestroySpeed(level, pos) >= 0f && !(s.hasProperty(BlockStateProperties.EXTENDED) && s.getValue(BlockStateProperties.EXTENDED))
                && !s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && !s.hasProperty(BlockStateProperties.BED_PART);
    }

    public static int phase(ServerPlayer p) {
        Act a = ACTS.get(p.getUUID());
        return a == null ? OFF : a.phase;
    }

    public static void ask(ServerPlayer p, UltraNet.Ask q) {
        Act a = ACTS.get(p.getUUID());
        switch (q.what()) {
            case UltraNet.START -> {
                if (a == null && free(p)) {
                    ACTS.put(p.getUUID(), new Act());
                    tell(p, AIM, 0, null, BlockPos.ZERO, Direction.UP);
                } else if (a == null) tell(p, OFF, 0, null, BlockPos.ZERO, Direction.UP);
            }
            case UltraNet.STOP -> {
                if (a != null && a.phase != PULL) stop(p);
            }
            case UltraNet.GRAB -> {
                if (a != null && a.phase == AIM) grab(p, a, q.pos());
            }
            case UltraNet.STEER -> {
                if (a == null || !Float.isFinite(q.dist())) return;
                a.dist = Mth.clamp(q.dist(), NEAR, FAR);
                a.turn = q.turn() & 7;
                a.tip = q.tip() & 7;
            }
            case UltraNet.ATTACH -> {
                if (a == null || a.phase != HOLD || a.side == null || a.block == null) return;
                a.phase = PULL;
                a.age = 0;
                a.from = middle(a.block);
                a.fromTurn = turned(p, a);
                tell(p, PULL, a.block.getId(), a.block.getBlockState(), a.glue, a.side);
            }
            default -> { }
        }
    }

    /** Whether the player is in a state to use it: on their own feet (or flying), with their hands free. */
    private static boolean free(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && p.mayBuild() && !p.isPassenger() && !p.isSleeping() && !p.isFallFlying()
                && p.getData(BotwClimb.CLIMB).state == ClimbState.NONE && !p.getData(BotwClimb.PARAGLIDER).gliding && !com.botwclimb.common.ascend.AscendRide.isRiding(p);
    }

    private static void grab(ServerPlayer p, Act a, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        Vec3 mid = Vec3.atCenterOf(pos);
        if (mid.distanceTo(p.getEyePosition()) > REACH + 1.5 || !level.isLoaded(pos)) return;
        BlockState s = level.getBlockState(pos);
        if (!movable(s, level, pos) || !level.mayInteract(p, pos) || !sees(p, pos)) return;
        if (CommonHooks.fireBlockBreak(level, p.gameMode.getGameModeForPlayer(), p, pos, s).isCanceled()) return; // claims and protected areas say no here
        var be = level.getBlockEntity(pos);
        var data = be == null ? null : be.saveWithoutMetadata(level.registryAccess());
        level.removeBlockEntity(pos); // first, so a chest does not spill what is in it
        if (s.hasProperty(BlockStateProperties.CHEST_TYPE)) s = s.setValue(BlockStateProperties.CHEST_TYPE, ChestType.SINGLE);
        FallingBlockEntity e = FallingBlockEntity.fall(level, pos, s);
        e.blockData = data;
        e.setNoGravity(true);
        e.addTag(TAG);
        a.block = e;
        a.phase = HOLD;
        a.age = 0;
        a.turn = a.tip = 0;
        a.yaw = p.getYRot();
        a.dist = Mth.clamp((float) mid.distanceTo(p.getEyePosition()), NEAR, FAR);
        tell(p, HOLD, e.getId(), s, pos, Direction.UP);
    }

    /** Whether some part of a block can be seen from the player's eyes, or from a little above them, where the camera is. */
    private static boolean sees(ServerPlayer p, BlockPos pos) {
        for (double up = 0; up <= 1; up += 1) for (int i = -1; i < 6; i++) {
            Vec3 to = Vec3.atCenterOf(pos);
            if (i >= 0) to = to.add(Vec3.atLowerCornerOf(Direction.from3DDataValue(i).getNormal()).scale(0.49));
            var hit = p.level().clip(new ClipContext(p.getEyePosition().add(0, up, 0), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) return true;
        }
        return false;
    }

    private static Vec3 middle(Entity e) {
        return e.position().add(0, 0.49, 0);
    }

    /** How the held block is turned: it follows the player round, and has the turns they gave it. */
    private static Quaternionf turned(ServerPlayer p, Act a) {
        return new Quaternionf().rotationY((a.yaw - p.getYRot()) * Mth.DEG_TO_RAD).rotateY(a.turn * Mth.HALF_PI * 0.5f).rotateX(a.tip * Mth.HALF_PI * 0.5f);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Act a = ACTS.get(p.getUUID());
        if (a == null) return;
        if (!free(p) || a.block != null && (a.block.isRemoved() || a.block.level() != p.level() || middle(a.block).distanceTo(p.getEyePosition()) > FAR + 10)) {
            stop(p);
            return;
        }
        a.age++;
        if (a.phase == HOLD) {
            Vec3 want = p.getEyePosition().add(p.getLookAngle().scale(a.dist)).add(0, RISE, 0), step = want.subtract(middle(a.block)).scale(0.22 * Math.min(1f, a.age / 8f));
            if (step.length() > 0.8) step = step.normalize().scale(0.8);
            a.block.move(MoverType.SELF, step); // stops at walls and floors
            findGlue(p, a);
            Net.toWatchers(p, new UltraNet.Held(p.getId(), middle(a.block), turned(p, a), a.side == null ? BlockPos.ZERO : a.glue, a.side), true);
        } else if (a.phase == PULL) {
            float k = Math.min(1f, a.age / (float) PULL_TICKS);
            k = k * k * (3f - 2f * k);
            Vec3 at = a.from.lerp(Vec3.atCenterOf(a.glue), k);
            a.block.setPos(at.x, at.y - 0.49, at.z);
            Net.toWatchers(p, new UltraNet.Held(p.getId(), at, new Quaternionf(a.fromTurn).slerp(square(a.fromTurn), k), a.glue, a.side), true);
            if (a.age >= PULL_TICKS) stick(p, a);
        }
    }

    /** The free place beside a movable block that is nearest to the held block, if one is close enough. */
    private static void findGlue(ServerPlayer p, Act a) {
        Vec3 c = middle(a.block);
        BlockPos at = BlockPos.containing(c);
        double best = GLUE * GLUE;
        a.side = null;
        for (BlockPos base : BlockPos.betweenClosed(at.offset(-3, -3, -3), at.offset(3, 3, 3))) {
            if (!movable(p.level().getBlockState(base), p.level(), base)) continue;
            for (Direction d : Direction.values()) {
                BlockPos cell = base.relative(d);
                double away = Vec3.atCenterOf(cell).distanceToSqr(c);
                if (away >= best || !fits(p.serverLevel(), cell, a.block.getBlockState(), a.block)) continue;
                best = away;
                a.glue = cell.immutable();
                a.side = d;
            }
        }
    }

    /** Whether a block could be there: room in the world, and nobody in the way (the lifted block itself, {@code e}, is not). */
    private static boolean fits(ServerLevel level, BlockPos cell, BlockState s, FallingBlockEntity e) {
        return level.isInWorldBounds(cell) && level.getBlockState(cell).canBeReplaced() && s.canSurvive(level, cell)
                && level.isUnobstructed(e, s.getCollisionShape(level, cell, CollisionContext.empty()).move(cell.getX(), cell.getY(), cell.getZ()));
    }

    /** The nearest of the 24 ways a block can lie on the grid. */
    static Quaternionf square(Quaternionf q) {
        Quaternionf best = new Quaternionf();
        float most = -1f;
        for (int f = 0; f < 6; f++) for (int r = 0; r < 4; r++) {
            Quaternionf t = (f < 4 ? new Quaternionf().rotationX(f * Mth.HALF_PI) : new Quaternionf().rotationZ(f == 4 ? Mth.HALF_PI : -Mth.HALF_PI)).rotateLocalY(r * Mth.HALF_PI);
            float same = Math.abs(t.dot(q));
            if (same > most + 1e-4f) {
                most = same;
                best = t;
            }
        }
        return best;
    }

    /** A block state turned to lie as {@code q} (one of the 24) has it, as far as the block can. */
    @SuppressWarnings("unchecked")
    static BlockState lay(BlockState s, Quaternionf q) {
        for (Property<?> prop : s.getProperties()) {
            if (prop.getValueClass() == Direction.class) {
                Direction to = turn((Direction) s.getValue(prop), q);
                if (prop.getPossibleValues().contains(to)) s = s.setValue((Property<Direction>) prop, to);
            } else if (prop.getValueClass() == Direction.Axis.class) {
                Direction.Axis to = turn(Direction.fromAxisAndDirection((Direction.Axis) s.getValue(prop), Direction.AxisDirection.POSITIVE), q).getAxis();
                if (prop.getPossibleValues().contains(to)) s = s.setValue((Property<Direction.Axis>) prop, to);
            }
        }
        return s;
    }

    private static Direction turn(Direction d, Quaternionf q) {
        Vector3f v = q.transform(d.step());
        return Direction.getNearest(v.x, v.y, v.z);
    }

    private static void stick(ServerPlayer p, Act a) {
        ServerLevel level = p.serverLevel();
        FallingBlockEntity e = a.block;
        BlockState s = lay(e.getBlockState(), square(a.fromTurn));
        if (!fits(level, a.glue, s, e) || !level.mayInteract(p, a.glue) || !place(level, a.glue, s, e, p, a.side)) {
            stop(p);
            return;
        }
        ACTS.remove(p.getUUID());
        tell(p, STUCK, e.getId(), s, a.glue, a.side);
    }

    /** Turns a lifted block back into a real one, with everything that was in it. */
    private static boolean place(ServerLevel level, BlockPos pos, BlockState s, FallingBlockEntity e, ServerPlayer by, Direction side) {
        BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
        if (s.hasProperty(BlockStateProperties.WATERLOGGED)) s = s.setValue(BlockStateProperties.WATERLOGGED, level.getFluidState(pos).getType() == Fluids.WATER);
        s = Block.updateFromNeighbourShapes(s, level, pos);
        if (s.isAir() || !level.setBlock(pos, s, 3)) return false;
        if (by != null && EventHooks.onBlockPlace(by, before, side)) { // a protected area
            before.restore(3);
            return false;
        }
        var be = e.blockData == null ? null : level.getBlockEntity(pos);
        if (be != null) {
            be.loadWithComponents(e.blockData, level.registryAccess());
            be.setChanged();
            level.sendBlockUpdated(pos, s, s, 3);
        }
        e.discard();
        return true;
    }

    /** Ends it; a held block falls. */
    public static void stop(ServerPlayer p) {
        Act a = ACTS.remove(p.getUUID());
        if (a == null) return;
        if (a.block != null && !a.block.isRemoved()) {
            a.block.setDeltaMovement(Vec3.ZERO);
            a.block.setNoGravity(false);
        }
        tell(p, OFF, a.block == null ? 0 : a.block.getId(), a.block == null ? null : a.block.getBlockState(), BlockPos.ZERO, Direction.UP);
    }

    private static void tell(ServerPlayer p, int phase, int entity, BlockState s, BlockPos pos, Direction side) {
        Net.toWatchers(p, new UltraNet.Phase(p.getId(), phase, entity, s == null ? 0 : Block.getId(s), pos, side), true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }

    /** A lifted block does nothing of its own; one that was let go falls here. */
    @SubscribeEvent
    public static void onBlockTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof FallingBlockEntity e) || !(e.level() instanceof ServerLevel level) || !e.getTags().contains(TAG)) return;
        event.setCanceled(true);
        for (Act a : ACTS.values()) if (a.block == e) return;
        e.setNoGravity(false);
        e.setDeltaMovement(e.getDeltaMovement().add(0, -0.04, 0).scale(0.98));
        e.move(MoverType.SELF, e.getDeltaMovement());
        if (e.getY() < level.getMinBuildHeight() - 64) {
            e.discard();
            return;
        }
        if (!e.onGround()) return;
        BlockPos at = BlockPos.containing(middle(e));
        for (int up = 0; up < 3; up++) if (fits(level, at.above(up), e.getBlockState(), e) && place(level, at.above(up), e.getBlockState(), e, null, Direction.UP)) {
            var sound = e.getBlockState().getSoundType(level, at, e);
            level.playSound(null, at, sound.getPlaceSound(), net.minecraft.sounds.SoundSource.BLOCKS, (sound.getVolume() + 1f) / 2f, sound.getPitch() * 0.8f);
            return;
        }
        ItemStack drop = new ItemStack(e.getBlockState().getBlock()); // no room for a block here: it becomes an item, still holding what was inside
        if (e.blockData != null && level.getBlockEntity(at) == null && e.getBlockState().getBlock() instanceof net.minecraft.world.level.block.EntityBlock maker) {
            var be = maker.newBlockEntity(at, e.getBlockState());
            if (be != null) BlockItem.setBlockEntityData(drop, be.getType(), e.blockData.copy());
        }
        e.spawnAtLocation(drop);
        e.discard();
    }
}
