package com.botwclimb.ultrahand;

import com.botwclimb.BotwClimb;
import com.botwclimb.common.Net;
import com.botwclimb.common.climb.ClimbState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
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
import java.util.Set;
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

    /** The things that are made to be moved: they glow while the hand is out, and glue reaches for them from further away. Everything else can be lifted too. */
    public static final TagKey<Block> GLOWS = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultrahand"));

    /** The phases: nothing, looking for something, holding it, pulling it into place, stuck (sent once, for the effect; the player is out of it by then). */
    public static final int OFF = 0, AIM = 1, HOLD = 2, PULL = 3, STUCK = 4;

    public static final float REACH = 16f, NEAR = 2.2f, FAR = 14f;
    /** How far above the line of sight a held block hangs, so the head is not in front of it. */
    public static final float RISE = 0.8f;
    /** Ticks the pull into place takes. */
    public static final int PULL_TICKS = 9;
    /** How close (middle to middle) the held block has to be to a free place beside a movable block for the glue to reach. */
    private static final double GLUE = 1.9, GLUE_GROUND = 1.25;
    /** Mods whose blocks with a memory, and whose entities, are parts of a machine: taking one out from under it can bring the game down. */
    private static final Set<String> MACHINES = Set.of("create", "sable", "simulated", "aeronautics", "offroad");
    private static final String TAG = "botwclimb_ultrahand", LIES = "botwclimb_lies";

    private static final class Act {
        int phase = AIM, age, turn, tip;
        float dist = 4f;
        /** How the held thing lies: always square to the world, as it was picked up until the player turns it. */
        Quaternionf lie = new Quaternionf();
        /** What is held: one of our falling blocks, or an entity as it is. */
        Entity held;
        FallingBlockEntity block;
        /** Where a held entity is kept, whatever it tries. */
        Vec3 spot;
        /** Which way the body and the head of a held mob face (degrees), where the body wants to face when it is not simply after its head, and for how many ticks more. */
        float body, want, head, nod;
        int wants;
        boolean turning;
        BlockPos glue;
        Direction side;
        Vec3 from;
        Quaternionf fromTurn;
    }

    private static final Map<UUID, Act> ACTS = new HashMap<>();

    /** Whether a block is one Ultrahand can lift: anything that can be broken and is not a liquid, a tuft of grass or a part of something at work. */
    public static boolean movable(BlockState s, BlockGetter level, BlockPos pos) {
        if (s.isAir() || s.canBeReplaced() || s.getBlock() instanceof LiquidBlock || s.getBlock() instanceof PistonHeadBlock || s.getDestroySpeed(level, pos) < 0f) return false;
        if (s.hasProperty(BlockStateProperties.EXTENDED) && s.getValue(BlockStateProperties.EXTENDED)) return false;
        return !s.is(Tags.Blocks.RELOCATION_NOT_SUPPORTED) && !(s.hasBlockEntity() && MACHINES.contains(BuiltInRegistries.BLOCK.getKey(s.getBlock()).getNamespace()));
    }

    /** Whether an entity is one Ultrahand can lift: any animal, monster, boat, cart or item, but no player, and nothing hung on a wall or in many parts. */
    public static boolean movable(Entity e) {
        if (!(e instanceof LivingEntity || e instanceof VehicleEntity || e instanceof ItemEntity) || e instanceof Player || !e.isAlive() || e.isMultipartEntity()) return false;
        for (Entity on : e.getIndirectPassengers()) if (on instanceof Player) return false;
        return !MACHINES.contains(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace());
    }

    /** Where the other half of a door, a bed or a tall plant is, from the half that is lifted (the lower one, or the foot); null for anything else. */
    public static BlockPos half(BlockState s) {
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) return s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? new BlockPos(0, 1, 0) : new BlockPos(0, -1, 0);
        if (s.hasProperty(BlockStateProperties.BED_PART) && s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction d = s.getValue(BlockStateProperties.HORIZONTAL_FACING);
            return BlockPos.ZERO.relative(s.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? d : d.getOpposite());
        }
        return null;
    }

    /** The state of that other half. */
    public static BlockState otherHalf(BlockState s) {
        return s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) ? s.cycle(BlockStateProperties.DOUBLE_BLOCK_HALF) : s.cycle(BlockStateProperties.BED_PART);
    }

    private static boolean second(BlockState s) {
        return s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) ? s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                : s.hasProperty(BlockStateProperties.BED_PART) && s.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD;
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
            case UltraNet.CATCH -> {
                if (a != null && a.phase == AIM) grab(p, a, p.serverLevel().getEntity(q.entity()));
            }
            case UltraNet.STEER -> {
                if (a == null || !Float.isFinite(q.dist())) return;
                a.dist = Mth.clamp(q.dist(), NEAR, FAR);
                a.lie = square(new Quaternionf(a.lie).rotateLocalY(quarters(q.turn(), a.turn)).premul(new Quaternionf().rotationAxis(quarters(q.tip(), a.tip), p.getDirection().getCounterClockWise().step()))); // tipped away from the player
                a.turn = q.turn() & 3;
                a.tip = q.tip() & 3;
                if (a.spot != null) spin(a);
            }
            case UltraNet.ATTACH -> {
                if (a == null || a.phase != HOLD || a.side == null || a.block == null) return;
                a.phase = PULL;
                a.age = 0;
                a.from = middle(a.block);
                a.fromTurn = new Quaternionf(a.lie);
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
        BlockPos other = half(s);
        if (other != null) {
            BlockState o = level.getBlockState(pos.offset(other));
            if (!o.is(s.getBlock())) return; // half a door
            if (second(s)) {
                pos = pos.offset(other);
                s = o;
            }
            other = pos.offset(half(s));
        }
        if (!mayTake(level, p, pos, s)) return;
        CompoundTag data = null;
        var be = level.getBlockEntity(pos);
        try {
            if (be != null) data = be.saveWithoutMetadata(level.registryAccess());
        } catch (RuntimeException ex) { // a block that cannot be written down cannot be carried
            BotwClimb.LOGGER.warn("Ultrahand leaves {} at {} where it is: {}", s, pos, ex.toString());
            return;
        }
        level.removeBlockEntity(pos); // first, so a chest does not spill what is in it
        if (other != null) level.setBlock(other, level.getFluidState(other).createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        if (s.hasProperty(BlockStateProperties.CHEST_TYPE)) s = s.setValue(BlockStateProperties.CHEST_TYPE, ChestType.SINGLE);
        FallingBlockEntity e = FallingBlockEntity.fall(level, pos, s);
        e.blockData = data;
        e.setNoGravity(true);
        e.addTag(TAG);
        a.held = e;
        a.block = e;
        begin(p, a, s, pos);
    }

    /** Whether the world lets the player take a block: claims and protected areas say no here. Asked as if they sneaked, so a storage mod does not refuse for the items a break would spill: none are. */
    private static boolean mayTake(ServerLevel level, ServerPlayer p, BlockPos pos, BlockState s) {
        if (p.blockActionRestricted(level, pos, p.gameMode.getGameModeForPlayer())) return false;
        boolean sneaks = p.isShiftKeyDown();
        p.setShiftKeyDown(true);
        try {
            return !NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, s, p)).isCanceled();
        } finally {
            p.setShiftKeyDown(sneaks);
        }
    }

    private static void grab(ServerPlayer p, Act a, Entity e) {
        if (e == null || !movable(e) || middle(e).distanceTo(p.getEyePosition()) > REACH + 1.5 + e.getBbWidth() || !p.serverLevel().mayInteract(p, e.blockPosition())) return;
        for (Act other : ACTS.values()) if (other.held == e) return; // someone else has it
        if (!p.hasLineOfSight(e)) return;
        if (CommonHooks.onInteractEntity(p, e, InteractionHand.MAIN_HAND) != null) return; // a claim says no
        e.stopRiding();
        a.held = e;
        a.spot = e.position();
        a.body = e instanceof LivingEntity l ? l.yBodyRot : e.getYRot();
        a.head = e.getYHeadRot();
        a.nod = e.getXRot();
        begin(p, a, null, e.blockPosition());
    }

    private static void begin(ServerPlayer p, Act a, BlockState s, BlockPos pos) {
        a.phase = HOLD;
        a.age = 0;
        a.turn = a.tip = 0;
        a.lie = new Quaternionf();
        a.dist = Mth.clamp((float) middle(a.held).distanceTo(p.getEyePosition()), NEAR, FAR);
        tell(p, HOLD, a.held.getId(), s, pos, Direction.UP);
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
        return e.position().add(0, e instanceof FallingBlockEntity ? 0.49 : e.getBbHeight() / 2, 0);
    }

    /** The angle from one count of quarter turns to another, the short way round. */
    private static float quarters(int now, int before) {
        return ((now - before + 1 & 3) - 1) * Mth.HALF_PI;
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Act a = ACTS.get(p.getUUID());
        if (a == null) return;
        if (!free(p) || a.held != null && (!a.held.isAlive() || a.held.level() != p.level() || a.block == null && !movable(a.held) || middle(a.held).distanceTo(p.getEyePosition()) > FAR + 10)) {
            stop(p);
            return;
        }
        a.age++;
        if (a.phase == HOLD) {
            if (a.spot != null) a.held.setPos(a.spot);
            Vec3 want = p.getEyePosition().add(p.getLookAngle().scale(a.dist + a.held.getBbWidth() / 2 - 0.49)).add(0, RISE, 0), step = want.subtract(middle(a.held)).scale(0.22 * Math.min(1f, a.age / 8f));
            if (step.length() > 0.8) step = step.normalize().scale(0.8);
            a.held.move(MoverType.SELF, step); // stops at walls and floors
            if (a.block != null) findGlue(p, a);
            else {
                a.spot = a.held.position();
                calm(a.held);
            }
            Net.toWatchers(p, new UltraNet.Held(p.getId(), middle(a.held), new Quaternionf(a.lie), a.side == null ? BlockPos.ZERO : a.glue, a.side), true);
        } else if (a.phase == PULL) {
            float k = Math.min(1f, a.age / (float) PULL_TICKS);
            k = k * k * (3f - 2f * k);
            Vec3 at = a.from.lerp(Vec3.atCenterOf(a.glue), k);
            a.block.setPos(at.x, at.y - 0.49, at.z);
            Net.toWatchers(p, new UltraNet.Held(p.getId(), at, new Quaternionf(a.fromTurn).slerp(square(a.fromTurn), k), a.glue, a.side), true);
            if (a.age >= PULL_TICKS) stick(p, a);
        }
    }

    /** Something alive goes on living while it is held, but it does not get anywhere, and it is not hurt by having been high up. */
    private static void calm(Entity e) {
        e.setDeltaMovement(Vec3.ZERO);
        e.fallDistance = 0f;
        if (e instanceof Mob m) m.getNavigation().stop();
    }

    @SubscribeEvent
    public static void afterTick(EntityTickEvent.Post event) {
        if (ACTS.isEmpty() || event.getEntity().level().isClientSide()) return;
        for (Act a : ACTS.values()) if (a.spot != null && a.held == event.getEntity()) {
            a.held.setPos(a.spot);
            calm(a.held);
            if (a.held instanceof Mob m) face(a, m);
        }
    }

    /**
     * A held mob turns as it likes: after what it is angry at, after its own head, or the way it would have walked. Vanilla only turns a body that gets somewhere, and
     * tells nobody of the rest: each client was left with the way it faced when it was grabbed, and its head as far round as the neck goes. So the turn is made here,
     * and kept as the way the whole mob faces, which every client is told.
     */
    private static void face(Act a, Mob m) {
        if (m.isNoAi() || m instanceof Shulker) return; // a shulker is turned with what it sits on
        LivingEntity foe = m.getTarget();
        if (foe != null && foe.isAlive() && foe.level() == m.level()) {
            // its eyes are on it: with nowhere to walk its own fighting stops and starts, and in between it would look at anything
            Vec3 to = foe.getEyePosition().subtract(m.getEyePosition());
            m.setYHeadRot(a.head = Mth.approachDegrees(a.head, (float) Math.toDegrees(Math.atan2(-to.x, to.z)), 20f));
            m.setXRot(a.nod = Mth.approach(a.nod, Mth.clamp((float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance())), -m.getMaxHeadXRot(), m.getMaxHeadXRot()), 10f));
            a.wants = 0;
        } else if (Math.abs(Mth.wrapDegrees(m.getYRot() - a.body)) > 2f) { // it set off somewhere
            a.want = m.getYRot();
            a.wants = 20;
        }
        a.head = m.getYHeadRot();
        a.nod = m.getXRot();
        float off = Mth.wrapDegrees((a.wants-- > 0 ? a.want : m.getYHeadRot()) - a.body);
        a.turning = Math.abs(off) > (a.turning ? 3f : m.getTarget() != null ? 8f : 20f); // small looks to the side are the head's alone
        if (a.turning) a.body = Mth.wrapDegrees(a.body + Mth.clamp(off * 0.3f, -15f, 15f));
        m.setYRot(a.body);
        m.setYBodyRot(a.body);
    }

    /** The player turned something that is not a block: the turn is its own, from where it faced, and it may look elsewhere from there. Only what is tipped over stays as the hand has it. */
    private static void spin(Act a) {
        if (a.lie.transform(new Vector3f(0f, 1f, 0f)).y < 0.99f) return;
        Vector3f ahead = a.lie.transform(new Vector3f(0f, 0f, 1f));
        float by = (float) -Math.toDegrees(Math.atan2(ahead.x, ahead.z));
        a.lie = new Quaternionf();
        if (Math.abs(by) < 1f) return;
        a.body = a.want = Mth.wrapDegrees(a.body + by);
        a.wants = 10; // and holds still for a moment
        a.held.setYRot(Mth.wrapDegrees(a.held.getYRot() + by));
        if (a.held instanceof LivingEntity l) {
            l.setYBodyRot(Mth.wrapDegrees(l.yBodyRot + by));
            l.setYHeadRot(a.head = Mth.wrapDegrees(l.getYHeadRot() + by));
        }
    }

    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent.EnderEntity event) {
        for (Act a : ACTS.values()) if (a.held == event.getEntity()) event.setCanceled(true);
    }

    /** The free place beside another block that is nearest to the held block, if one is close enough. */
    private static void findGlue(ServerPlayer p, Act a) {
        Vec3 c = middle(a.block);
        BlockPos at = BlockPos.containing(c);
        BlockState s = laid(a);
        double best = Double.MAX_VALUE;
        BlockPos was = a.side == null ? null : a.glue;
        Direction wasSide = a.side;
        a.side = null;
        for (BlockPos base : BlockPos.betweenClosed(at.offset(-3, -3, -3), at.offset(3, 3, 3))) {
            BlockState b = p.level().getBlockState(base);
            if (b.isAir() || b.canBeReplaced() || b.getShape(p.level(), base).isEmpty()) continue;
            double reach = b.is(GLOWS) ? GLUE : GLUE_GROUND;
            for (Direction d : Direction.values()) {
                BlockPos cell = base.relative(d);
                double away = Vec3.atCenterOf(cell).distanceToSqr(c);
                if (d == wasSide && cell.equals(was)) away *= 0.7; // it does not flicker between two places that are as near
                if (away >= best || away >= reach * reach || !fits(p.serverLevel(), cell, s, a.block)) continue;
                best = away;
                a.glue = cell.immutable();
                a.side = d;
            }
        }
    }

    /** Whether a block could be there: room in the world, and nobody in the way (the lifted block itself, {@code e}, is not). */
    private static boolean fits(ServerLevel level, BlockPos cell, BlockState s, FallingBlockEntity e) {
        BlockPos other = half(s);
        return s.canSurvive(level, cell) && room(level, cell, s, e) && (other == null || room(level, cell.offset(other), otherHalf(s), e));
    }

    private static boolean room(ServerLevel level, BlockPos cell, BlockState s, FallingBlockEntity e) {
        return level.isInWorldBounds(cell) && level.getBlockState(cell).canBeReplaced()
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

    /** What is held, as it will lie when it is let go. */
    private static BlockState laid(Act a) {
        return lay(a.block.getBlockState(), a.lie);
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
        BlockPos other = half(s);
        if (other == null) s = Block.updateFromNeighbourShapes(s, level, pos);
        if (s.isAir() || !level.setBlock(pos, s, other == null ? 3 : Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
        if (by != null && EventHooks.onBlockPlace(by, before, side)) { // a protected area
            before.restore(3);
            return false;
        }
        if (other != null) {
            level.setBlock(pos.offset(other), otherHalf(s), 3);
            level.blockUpdated(pos, s.getBlock());
        }
        var be = e.blockData == null ? null : level.getBlockEntity(pos);
        if (be != null) {
            try {
                be.loadWithComponents(e.blockData, level.registryAccess());
            } catch (RuntimeException ex) {
                BotwClimb.LOGGER.error("Ultrahand could not give {} at {} back what it held: {}", s, pos, e.blockData, ex);
            }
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
            a.block.getPersistentData().put(LIES, NbtUtils.writeBlockState(laid(a))); // it comes down as it was turned
        }
        if (a.spot != null && a.held.isAlive()) {
            calm(a.held);
            a.held.hurtMarked = true; // its own client lets it fall from here
        }
        tell(p, OFF, a.block == null ? 0 : a.block.getId(), a.block == null ? null : laid(a), BlockPos.ZERO, Direction.UP);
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
        BlockState s = e.getPersistentData().contains(LIES) ? NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), e.getPersistentData().getCompound(LIES)) : e.getBlockState();
        for (int up = 0; up < 3; up++) if (fits(level, at.above(up), s, e) && place(level, at.above(up), s, e, null, Direction.UP)) return; // each client hears it land by itself
        ItemStack drop = new ItemStack(e.getBlockState().getBlock()); // no room for a block here: it becomes an item, still holding what was inside
        if (e.blockData != null && level.getBlockEntity(at) == null && e.getBlockState().getBlock() instanceof net.minecraft.world.level.block.EntityBlock maker) {
            var be = maker.newBlockEntity(at, e.getBlockState());
            if (be != null) BlockItem.setBlockEntityData(drop, be.getType(), e.blockData.copy());
        }
        e.spawnAtLocation(drop);
        e.discard();
    }
}
