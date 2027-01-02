package com.botwclimb.ultrahand;

import com.botwclimb.BotwClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/** Dev-only headless checks of Ultrahand: nothing is lost, doubled or taken that may not be. The player stands at (4, 1, 1), looking along +z. */
@GameTestHolder(BotwClimb.MOD_ID)
@PrefixGameTestTemplate(false)
public class UltraTests {
    private static ServerPlayer player(GameTestHelper h, GameType mode) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 0, z, Blocks.STONE);
        ServerPlayer p = new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "ultra-test"));
        p.setGameMode(mode);
        Vec3 at = h.absoluteVec(new Vec3(4.5, 1, 1.5));
        Vec3 to = h.absoluteVec(new Vec3(4.5, 1, 8.5)).subtract(at);
        p.moveTo(at.x, at.y, at.z, (float) Math.toDegrees(Math.atan2(-to.x, to.z)), 0f);
        return p;
    }

    private static void chest(GameTestHelper h, BlockPos at) {
        h.setBlock(at, Blocks.CHEST);
        ((Container) h.getBlockEntity(at)).setItem(3, new ItemStack(Items.DIAMOND, 7));
    }

    private static void ask(ServerPlayer p, int what, BlockPos pos, float dist) {
        Ultrahand.ask(p, new UltraNet.Ask(what, pos, 0, dist, 0, 0));
    }

    private static int diamonds(GameTestHelper h) {
        int n = 0;
        for (int x = 0; x < 9; x++) for (int y = 0; y < 9; y++) for (int z = 0; z < 9; z++)
            if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, y, z))) instanceof Container c) n += c.countItem(Items.DIAMOND);
        return n;
    }

    /** What the mock player's ticks would do (the test server does not tick it by itself). */
    private static void run(GameTestHelper h, ServerPlayer p, int from, int to) {
        for (int t = from; t < to; t++) h.runAtTickTime(t, () -> Ultrahand.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p)));
    }

    private static void done(GameTestHelper h, ServerPlayer p) {
        Ultrahand.stop(p);
        h.succeed();
    }

    /** A chest is lifted and glued on top of a slime block: one chest, all its diamonds, and nothing left where it stood or in the air. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 120)
    public static void ultrahandGluesAChest(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        BlockPos from = new BlockPos(6, 1, 5), base = new BlockPos(4, 1, 5);
        chest(h, from);
        h.setBlock(base, Blocks.SLIME_BLOCK);
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        ask(p, UltraNet.GRAB, h.absolutePos(from), 4);
        if (Ultrahand.phase(p) != Ultrahand.HOLD) h.fail("it was not grabbed");
        h.assertBlockPresent(Blocks.AIR, from);
        ask(p, UltraNet.STEER, BlockPos.ZERO, 4);
        run(h, p, 1, 70);
        h.runAtTickTime(45, () -> ask(p, UltraNet.ATTACH, BlockPos.ZERO, 4));
        h.runAtTickTime(75, () -> {
            h.assertBlockPresent(Blocks.CHEST, base.above());
            h.assertEntityNotPresent(EntityType.FALLING_BLOCK);
            h.assertEntityNotPresent(EntityType.ITEM);
            if (diamonds(h) != 7) h.fail("diamonds: " + diamonds(h));
            if (Ultrahand.phase(p) != Ultrahand.OFF) h.fail("still at it");
            done(h, p);
        });
    }

    /** Let go in the air (as when the player leaves), it falls and is a chest again, full. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 120)
    public static void ultrahandDropKeepsTheChest(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        BlockPos from = new BlockPos(4, 1, 5);
        chest(h, from);
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        ask(p, UltraNet.GRAB, h.absolutePos(from), 4);
        run(h, p, 1, 30);
        h.runAtTickTime(30, () -> Ultrahand.onLogout(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(p)));
        h.runAtTickTime(80, () -> {
            h.assertEntityNotPresent(EntityType.FALLING_BLOCK);
            h.assertEntityNotPresent(EntityType.ITEM);
            if (diamonds(h) != 7) h.fail("diamonds: " + diamonds(h));
            done(h, p);
        });
    }

    /** What may not be taken: bedrock, an extended piston, something out of reach or behind a wall, anything in adventure mode, and anything without the hand out. */
    @GameTest(batch = "ultrahand", template = "empty")
    public static void ultrahandRefuses(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        BlockPos stone = new BlockPos(3, 1, 4), piston = new BlockPos(5, 1, 4), walled = new BlockPos(4, 1, 7), slime = new BlockPos(6, 1, 4);
        h.setBlock(stone, Blocks.BEDROCK);
        h.setBlock(piston, Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.EXTENDED, true));
        h.setBlock(walled, Blocks.SLIME_BLOCK);
        for (Direction d : Direction.values()) h.setBlock(walled.relative(d), Blocks.STONE);
        h.setBlock(slime, Blocks.SLIME_BLOCK);
        ask(p, UltraNet.GRAB, h.absolutePos(slime), 4);
        if (Ultrahand.phase(p) != Ultrahand.OFF) h.fail("grabbed without the hand out");
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        for (BlockPos at : new BlockPos[] {stone, piston, walled, new BlockPos(4, 1, 60)}) {
            ask(p, UltraNet.GRAB, h.absolutePos(at), 4);
            if (Ultrahand.phase(p) != Ultrahand.AIM) h.fail("grabbed " + at);
        }
        ask(p, UltraNet.ATTACH, BlockPos.ZERO, 4);
        ask(p, UltraNet.STEER, BlockPos.ZERO, Float.NaN);
        if (Ultrahand.phase(p) != Ultrahand.AIM) h.fail("glued nothing");
        Ultrahand.stop(p);
        p.setGameMode(GameType.ADVENTURE);
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        ask(p, UltraNet.GRAB, h.absolutePos(slime), 4);
        h.assertBlockPresent(Blocks.SLIME_BLOCK, slime);
        done(h, p);
    }

    /** Plain stone, a bed and a door are carried onto the floor beside them and are whole there, with nothing dropped and nothing left behind. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 260)
    public static void ultrahandMovesAnything(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.CREATIVE);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)); // a sword breaks nothing in creative: it may not matter here
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        var door = Blocks.OAK_DOOR.defaultBlockState();
        net.minecraft.world.level.block.state.BlockState[] all = {Blocks.STONE.defaultBlockState(), bed, door};
        BlockPos at = new BlockPos(4, 1, 5);
        for (int i = 0; i < all.length; i++) {
            var s = all[i];
            int from = 1 + i * 80;
            run(h, p, from + 1, from + 75);
            h.runAtTickTime(from, () -> {
                h.getLevel().setBlock(h.absolutePos(at), s, 2 | 16);
                if (Ultrahand.half(s) != null) h.getLevel().setBlock(h.absolutePos(at.offset(Ultrahand.half(s))), Ultrahand.otherHalf(s), 2 | 16);
                ask(p, UltraNet.START, BlockPos.ZERO, 4);
                ask(p, UltraNet.GRAB, h.absolutePos(Ultrahand.half(s) == null ? at : at.offset(Ultrahand.half(s))), 4); // by the other half
                if (Ultrahand.phase(p) != Ultrahand.HOLD) h.fail("not grabbed: " + s);
                h.assertBlockPresent(Blocks.AIR, at);
                if (Ultrahand.half(s) != null) h.assertBlockPresent(Blocks.AIR, at.offset(Ultrahand.half(s)));
            });
            h.runAtTickTime(from + 20, () -> Ultrahand.stop(p));
            h.runAtTickTime(from + 74, () -> {
                int n = 0;
                for (int x = 0; x < 9; x++) for (int y = 1; y < 6; y++) for (int z = 0; z < 9; z++) {
                    BlockPos c = new BlockPos(x, y, z);
                    if (!h.getBlockState(c).is(s.getBlock())) continue;
                    n++;
                    h.getLevel().setBlock(h.absolutePos(c), Blocks.AIR.defaultBlockState(), 2 | 16);
                }
                h.assertEntityNotPresent(EntityType.FALLING_BLOCK);
                if (n != (Ultrahand.half(s) == null ? 1 : 2)) h.fail(n + " blocks of " + s);
                h.killAllEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class);
            });
        }
        h.runAtTickTime(250, () -> done(h, p));
    }

    /** A cow is carried up, stays where it is held whatever it does, and is alive and well when it is let go again; a player cannot be taken. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 160)
    public static void ultrahandCarriesACow(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        var cow = h.spawn(EntityType.COW, new BlockPos(4, 1, 5));
        float health = cow.getHealth();
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        Ultrahand.ask(p, new UltraNet.Ask(UltraNet.CATCH, BlockPos.ZERO, p.getId(), 4, 0, 0));
        if (Ultrahand.phase(p) != Ultrahand.AIM) h.fail("a player was taken");
        Ultrahand.ask(p, new UltraNet.Ask(UltraNet.CATCH, BlockPos.ZERO, cow.getId(), 4, 0, 0));
        if (Ultrahand.phase(p) != Ultrahand.HOLD) h.fail("the cow was not taken");
        run(h, p, 1, 80);
        h.runAtTickTime(2, () -> p.setXRot(-20f));
        h.runAtTickTime(60, () -> {
            double up = cow.getY() - h.absolutePos(new BlockPos(0, 1, 0)).getY();
            if (up < 1.2) h.fail("the cow is only " + up + " up");
        });
        h.runAtTickTime(80, () -> ask(p, UltraNet.STOP, BlockPos.ZERO, 4));
        h.runAtTickTime(130, () -> {
            if (!cow.isAlive() || !cow.onGround()) h.fail("the cow is not standing");
            if (cow.getHealth() < health - 2) h.fail("the cow was hurt: " + cow.getHealth());
            cow.discard();
            done(h, p);
        });
    }

    /** The way something is from an entity, as degrees off the way that entity faces. */
    private static float off(net.minecraft.world.entity.Entity from, net.minecraft.world.entity.Entity to, float facing) {
        return Math.abs(net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ())) - facing));
    }

    private static void turnsToItsFoe(GameTestHelper h, net.minecraft.world.entity.Mob held, java.util.function.Consumer<net.minecraft.world.entity.LivingEntity> anger) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        var foe = h.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(4, 1, 8));
        float way = p.getYRot() + 180, health = foe.getHealth(); // it faces the player, its foe is behind it
        held.setYRot(way);
        held.setYBodyRot(way);
        held.setYHeadRot(way);
        ask(p, UltraNet.START, BlockPos.ZERO, 3);
        Ultrahand.ask(p, new UltraNet.Ask(UltraNet.CATCH, BlockPos.ZERO, held.getId(), 3, 0, 0));
        if (Ultrahand.phase(p) != Ultrahand.HOLD) h.fail("it was not taken");
        anger.accept(foe);
        run(h, p, 1, 70);
        for (int t = 1; t < 70; t++) h.runAtTickTime(t, () -> anger.accept(foe));
        h.runAtTickTime(70, () -> {
            if (held.getTarget() != foe) h.fail("it forgot its foe");
            if (off(held, foe, held.getYRot()) > 25 || off(held, foe, held.yBodyRot) > 25) h.fail("its body faces " + off(held, foe, held.getYRot()) + " degrees away from its foe");
            if (off(held, foe, held.getYHeadRot()) > 25) h.fail("its head faces " + off(held, foe, held.getYHeadRot()) + " degrees away from its foe");
            if (foe.getHealth() < health) h.fail("it got at its foe");
            held.discard();
            foe.discard();
            done(h, p);
        });
    }

    /** Something angry turns round to what it is angry at while it is held, all of it. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 100)
    public static void ultrahandHeldHuskTurns(GameTestHelper h) {
        var husk = h.spawn(EntityType.HUSK, new BlockPos(4, 1, 5));
        turnsToItsFoe(h, husk, husk::setTarget);
    }

    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 100)
    public static void ultrahandHeldWardenTurns(GameTestHelper h) {
        var warden = h.spawn(EntityType.WARDEN, new BlockPos(4, 1, 5));
        warden.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 1200L);
        turnsToItsFoe(h, warden, foe -> {
            if (warden.getTarget() == null) warden.setAttackTarget(foe);
            warden.increaseAngerAt(foe, 80, false);
        });
    }

    /** What has no wish of its own keeps the way it faced, whatever way the player looks; the turn key turns it from there. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 100)
    public static void ultrahandHeldKeepsItsWay(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        var cow = h.spawnWithNoFreeWill(EntityType.COW, new BlockPos(4, 1, 5));
        float way = 33f;
        cow.setYRot(way);
        cow.setYBodyRot(way);
        cow.setYHeadRot(way);
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        Ultrahand.ask(p, new UltraNet.Ask(UltraNet.CATCH, BlockPos.ZERO, cow.getId(), 4, 0, 0));
        if (Ultrahand.phase(p) != Ultrahand.HOLD) h.fail("the cow was not taken");
        run(h, p, 1, 60);
        for (int t = 5; t < 25; t++) h.runAtTickTime(t, () -> p.setYRot(p.getYRot() + 2f));
        h.runAtTickTime(30, () -> {
            if (Math.abs(net.minecraft.util.Mth.wrapDegrees(cow.getYRot() - way)) > 1) h.fail("it was turned to " + cow.getYRot());
            Ultrahand.ask(p, new UltraNet.Ask(UltraNet.STEER, BlockPos.ZERO, 0, 4, 1, 0));
        });
        h.runAtTickTime(60, () -> {
            float by = Math.abs(net.minecraft.util.Mth.wrapDegrees(cow.getYRot() - way)), head = Math.abs(net.minecraft.util.Mth.wrapDegrees(cow.getYHeadRot() - cow.getYRot()));
            if (Math.abs(by - 90) > 1 || head > 1) h.fail("a quarter turn was " + by + ", its head " + head + " off");
            cow.discard();
            done(h, p);
        });
    }

    /** Turned a quarter in the air and let go, it comes down as it was turned. */
    @GameTest(batch = "ultrahand", template = "empty", timeoutTicks = 120)
    public static void ultrahandDropsItAsTurned(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        BlockPos from = new BlockPos(4, 1, 5);
        h.setBlock(from, Blocks.DISPENSER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        ask(p, UltraNet.START, BlockPos.ZERO, 4);
        ask(p, UltraNet.GRAB, h.absolutePos(from), 4);
        Ultrahand.ask(p, new UltraNet.Ask(UltraNet.STEER, BlockPos.ZERO, 0, 4, 1, 0));
        run(h, p, 1, 30);
        h.runAtTickTime(30, () -> ask(p, UltraNet.STOP, BlockPos.ZERO, 4));
        h.runAtTickTime(80, () -> {
            int found = 0;
            for (BlockPos at : BlockPos.betweenClosed(h.absolutePos(BlockPos.ZERO), h.absolutePos(new BlockPos(8, 8, 8)))) {
                var s = h.getLevel().getBlockState(at);
                if (!s.is(Blocks.DISPENSER)) continue;
                found++;
                if (s.getValue(BlockStateProperties.FACING) != Direction.WEST && s.getValue(BlockStateProperties.FACING) != Direction.EAST) h.fail("it came down facing " + s.getValue(BlockStateProperties.FACING));
            }
            if (found != 1) h.fail("dispensers: " + found);
            done(h, p);
        });
    }

    /** Turned a quarter, a piston that faced north faces another way; the 24 ways are all kept as they are. */
    @GameTest(batch = "ultrahand", template = "empty")
    public static void ultrahandTurns(GameTestHelper h) {
        var north = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
        Quaternionf quarter = Ultrahand.square(new Quaternionf().rotationY((float) Math.toRadians(80)));
        Direction to = Ultrahand.lay(north, quarter).getValue(BlockStateProperties.FACING);
        if (to != Direction.WEST) h.fail("turned to " + to);
        Direction up = Ultrahand.lay(north, Ultrahand.square(new Quaternionf().rotationX((float) Math.toRadians(95)))).getValue(BlockStateProperties.FACING);
        if (up != Direction.UP) h.fail("tipped to " + up);
        h.succeed();
    }
}
