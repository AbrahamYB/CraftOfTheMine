package com.botwclimb.dev;

import com.botwclimb.BotwClimb;
import com.botwclimb.common.ascend.Ascend;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Dev-only headless checks of where Ascend takes a player (run: gradlew runGameTestServer). The player stands at (4, 1, 4) of the test. */
@GameTestHolder(BotwClimb.MOD_ID)
@PrefixGameTestTemplate(false)
public class AscendTests {
    private static AABB player(GameTestHelper h) {
        BlockPos at = h.absolutePos(new BlockPos(4, 1, 4));
        return new AABB(at.getX() + 0.2, at.getY(), at.getZ() + 0.2, at.getX() + 0.8, at.getY() + 1.8, at.getZ() + 0.8);
    }

    private static void layer(GameTestHelper h, int y, net.minecraft.world.level.block.Block b) {
        for (int x = 2; x <= 6; x++) for (int z = 2; z <= 6; z++) h.setBlock(x, y, z, b);
    }

    /** A three-block-thick ceiling three blocks over the head: the player comes out standing on it. */
    @GameTest(template = "empty")
    public static void ascendThroughCeiling(GameTestHelper h) {
        for (int y = 5; y <= 7; y++) layer(h, y, Blocks.STONE);
        Ascend.Target t = Ascend.find(h.getLevel(), player(h));
        int base = h.absolutePos(BlockPos.ZERO).getY();
        if (t == null) h.fail("no way up found");
        else if (Math.abs(t.feetY() - (base + 8)) > 1e-6 || Math.abs(t.ceilingY() - (base + 5)) > 1e-6) h.fail("wrong spot: " + t);
        h.succeed();
    }

    /** A slab on top: the feet end half a block up it; a pocket too small to stand in is passed. */
    @GameTest(template = "empty")
    public static void ascendSkipsLowPocket(GameTestHelper h) {
        layer(h, 4, Blocks.STONE);
        layer(h, 6, Blocks.STONE); // one-block air pocket at 5: too low
        h.setBlock(4, 7, 4, Blocks.SMOOTH_STONE_SLAB);
        Ascend.Target t = Ascend.find(h.getLevel(), player(h));
        int base = h.absolutePos(BlockPos.ZERO).getY();
        if (t == null || Math.abs(t.feetY() - (base + 7.5)) > 1e-6) h.fail("wrong spot: " + t);
        h.succeed();
    }

    /** Open sky, a ceiling out of reach, or bedrock in the way: no Ascend. */
    @GameTest(template = "empty")
    public static void ascendRefuses(GameTestHelper h) {
        if (Ascend.find(h.getLevel(), player(h)) != null) h.fail("ascended into open air");
        layer(h, 3 + Ascend.REACH + 1, Blocks.STONE);
        if (Ascend.find(h.getLevel(), player(h)) != null) h.fail("ceiling out of reach was taken");
        layer(h, 4, Blocks.STONE);
        h.setBlock(4, 5, 4, Blocks.BEDROCK);
        if (Ascend.find(h.getLevel(), player(h)) != null) h.fail("went through bedrock");
        h.succeed();
    }

    /** Descend works up to 4 blocks each way across and 2 up or down from where the player came up, and no further: not from up a tree beside it. */
    @GameTest(template = "empty")
    public static void descendOnlyNearby(GameTestHelper h) {
        if (!Ascend.nearBack(0, 0, 0) || !Ascend.nearBack(4, 0, 0) || !Ascend.nearBack(0, 2, 0) || !Ascend.nearBack(2, 2, -2)
                || !Ascend.nearBack(4, -2, -4) || !Ascend.nearBack(3, 0, 3)) h.fail("refused nearby");
        if (Ascend.nearBack(0, 3, 0) || Ascend.nearBack(1, 12, 1) || Ascend.nearBack(0, -3, 0)) h.fail("allowed too high or too low");
        if (Ascend.nearBack(4.5, 0, 0) || Ascend.nearBack(0, 0, -4.5) || Ascend.nearBack(4.5, 0, 4.5)) h.fail("allowed too far off");
        h.succeed();
    }

    /** Walking out of reach of where they came up and back again keeps the way back; changing dimension forgets it. */
    @GameTest(template = "empty")
    public static void descendKeptAfterWalkingOff(GameTestHelper h) {
        var p = new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "ascend-test"));
        BlockPos at = h.absolutePos(new BlockPos(4, 1, 4));
        double x = at.getX() + 0.5, y = at.getY(), z = at.getZ() + 0.5;
        p.setPos(x, y, z);
        Ascend.remember(p, x, y, z);
        p.setPos(x + 3, y, z);
        Ascend.tick(p);
        if (!Ascend.canDescend(p)) h.fail("forgotten while still near");
        p.setPos(x + 6, y, z);
        Ascend.tick(p);
        if (Ascend.canDescend(p)) h.fail("allowed from too far off");
        p.setPos(x, y, z);
        Ascend.tick(p);
        if (!Ascend.canDescend(p)) h.fail("forgotten after walking off and back");
        h.succeed();
    }

    /** The altar teaches Ascend for one Echo Shard, and takes nothing without one; creative players know it anyway. */
    @GameTest(template = "empty")
    public static void ascendLearnedForShard(GameTestHelper h) {
        var p = new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "learn-test"));
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        if (Ascend.knows(p)) h.fail("known from the start");
        p.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 5));
        if (com.botwclimb.common.altar.AltarServer.teach(p) || Ascend.knows(p)) h.fail("learned without a shard");
        p.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ECHO_SHARD, 3));
        if (!com.botwclimb.common.altar.AltarServer.teach(p) || !Ascend.knows(p)) h.fail("not learned with a shard");
        int shards = 0, diamonds = 0;
        for (var s : com.botwclimb.common.Compat.items(p.getInventory())) {
            if (s.is(net.minecraft.world.item.Items.ECHO_SHARD)) shards += s.getCount();
            if (s.is(net.minecraft.world.item.Items.DIAMOND)) diamonds += s.getCount();
        }
        if (shards != 2 || diamonds != 5) h.fail("took the wrong items: " + shards + " shards and " + diamonds + " diamonds left");
        h.succeed();
    }

    /** Standing across two blocks under uneven ground, one block higher on one side: they come out just beside the step, not nowhere. */
    @GameTest(template = "empty")
    public static void ascendBesideStep(GameTestHelper h) {
        layer(h, 5, Blocks.STONE);
        for (int y = 6; y <= 9; y++) for (int z = 2; z <= 6; z++) h.setBlock(5, y, z, Blocks.STONE);
        BlockPos at = h.absolutePos(new BlockPos(4, 1, 4));
        Ascend.Target t = Ascend.find(h.getLevel(), player(h).move(0.3, 0, 0));
        if (t == null || Math.abs(t.feetY() - (at.getY() + 5)) > 1e-6 || t.x() > at.getX() + 0.7 || Math.abs(t.z() - (at.getZ() + 0.5)) > 1e-6) h.fail("wrong spot: " + t);
        h.succeed();
    }
}
