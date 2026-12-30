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
        Ultrahand.ask(p, new UltraNet.Ask(what, pos, dist, 0, 0));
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

    /** What may not be taken: stone, an extended piston, something out of reach or behind a wall, anything in adventure mode, and anything without the hand out. */
    @GameTest(batch = "ultrahand", template = "empty")
    public static void ultrahandRefuses(GameTestHelper h) {
        ServerPlayer p = player(h, GameType.SURVIVAL);
        BlockPos stone = new BlockPos(3, 1, 4), piston = new BlockPos(5, 1, 4), walled = new BlockPos(4, 1, 7), slime = new BlockPos(6, 1, 4);
        h.setBlock(stone, Blocks.STONE);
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
