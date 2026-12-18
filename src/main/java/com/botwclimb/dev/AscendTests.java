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

    /** Solid ground 12 thick (its top at y 13), and the player's box standing on it at (4, 13, 4). */
    private static AABB ground(GameTestHelper h) {
        for (int x = 0; x <= 8; x++) for (int z = 0; z <= 8; z++) for (int y = 1; y <= 12; y++) h.setBlock(x, y, z, Blocks.STONE);
        return player(h).move(0, 12, 0);
    }

    private static void room(GameTestHelper h, int x, int z, int floor, int height) {
        for (int y = floor; y < floor + height; y++) h.setBlock(x, y, z, Blocks.AIR);
    }

    private static void below(GameTestHelper h, AABB box, double x, double y, double z, String what) {
        var v = Ascend.findBelow(h.getLevel(), box);
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        if (v == null || Math.abs(v.x - o.getX() - x) > 1e-6 || Math.abs(v.y - o.getY() - y) > 1e-6 || Math.abs(v.z - o.getZ() - z) > 1e-6) h.fail(what + ": " + (v == null ? "none" : v.subtract(o.getX(), o.getY(), o.getZ())));
    }

    /** Shift and the key: solid ground or a one-block gap is no space; a single free column 4 blocks off is, with its floor anywhere; straight below wins over a bump at the side; the level nearest below wins. */
    @GameTest(template = "empty")
    public static void descendBelowFindsSpace(GameTestHelper h) {
        AABB box = ground(h);
        for (int x = 0; x <= 8; x++) for (int z = 0; z <= 8; z++) h.setBlock(x, 0, z, Blocks.BEDROCK); // a whole floor: the gap under the test's platform is a space too
        if (Ascend.findBelow(h.getLevel(), box) != null) h.fail("went down into solid ground");
        for (int x = 2; x <= 6; x++) for (int z = 2; z <= 6; z++) room(h, x, z, 10, 1);
        if (Ascend.findBelow(h.getLevel(), box) != null) h.fail("took a space one block high");
        room(h, 8, 8, 2, 2);
        below(h, box, 8.5, 2, 8.5, "the one free column in the corner");
        room(h, 5, 4, 4, 2);
        room(h, 4, 4, 3, 2);
        below(h, box, 4.5, 3, 4.5, "straight below, not the bump beside it");
        room(h, 1, 4, 7, 2);
        below(h, box, 1.5, 7, 4.5, "the nearest level");
        h.setBlock(1, 11, 4, Blocks.BEDROCK);
        below(h, box, 4.5, 3, 4.5, "not through bedrock");
        h.setBlock(4, 3, 4, Blocks.LAVA);
        var v = Ascend.findBelow(h.getLevel(), box);
        if (v == null || v.x - h.absolutePos(BlockPos.ZERO).getX() == 4.5) h.fail("into lava: " + v);
        h.succeed();
    }

    /** Lower ground down a slope is not a space below: there must be something solid over it. */
    @GameTest(template = "empty")
    public static void descendBelowNotDownhill(GameTestHelper h) {
        AABB box = ground(h);
        h.setBlock(4, 0, 4, Blocks.BEDROCK);
        for (int x = 6; x <= 8; x++) for (int z = 0; z <= 8; z++) room(h, x, z, 6, 7);
        for (int x = 0; x <= 8; x++) for (int z = 0; z <= 8; z++) h.setBlock(x, 1, z, Blocks.BEDROCK);
        if (Ascend.findBelow(h.getLevel(), box) != null) h.fail("jumped down the slope");
        h.succeed();
    }

    /** Down two levels: near each landing the key leads back up to exactly where they went down from there, not from anywhere else. */
    @GameTest(template = "empty")
    public static void descendBelowRemembersCentre(GameTestHelper h) {
        var p = new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "below-test"));
        BlockPos at = h.absolutePos(new BlockPos(4, 40, 4));
        double x = at.getX() + 0.3, y = at.getY(), z = at.getZ() + 0.7;
        p.setPos(x, y, z);
        Ascend.rememberUp(p, x + 4, y - 10, z);
        p.setPos(x + 6, y - 10, z);
        Ascend.rememberUp(p, x + 6, y - 20, z);
        p.setPos(x + 5, y - 20, z + 1);
        var up = Ascend.wayUp(p);
        if (up == null || up.distanceTo(new net.minecraft.world.phys.Vec3(x + 6, y - 10, z)) > 1e-6) h.fail("wrong way up from the second level: " + up);
        p.setPos(x + 3, y - 10, z - 1);
        up = Ascend.wayUp(p);
        if (up == null || up.distanceTo(new net.minecraft.world.phys.Vec3(x, y, z)) > 1e-6) h.fail("wrong way up from the first level: " + up);
        p.setPos(x + 9, y - 10, z);
        if (Ascend.wayUp(p) != null) h.fail("a way up from too far off");
        h.succeed();
    }

    /** Shift and the key where an Ascend came up is its Descend: the way down is used up, and no way back up is left behind. */
    @GameTest(template = "empty")
    public static void descendShiftUsesTheAscend(GameTestHelper h) {
        var p = new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "shift-test"));
        p.setData(BotwClimb.ASCEND_LEARNED, true);
        BlockPos at = h.absolutePos(new BlockPos(4, 1, 4));
        double x = at.getX() + 0.5, y = at.getY(), z = at.getZ() + 0.5;
        p.setPos(x, y, z);
        Ascend.remember(p, x, y + 8, z);
        p.setPos(x + 2, y + 8, z);
        p.setOnGround(true);
        Ascend.requestDown(p);
        boolean used = !Ascend.canDescend(p), noWayUp = Ascend.wayUp(p) == null;
        p.setPos(x, y, z);
        boolean noUpBelow = Ascend.wayUp(p) == null;
        if (!used || !noWayUp || !noUpBelow) h.fail("the Ascend was kept: " + used + " " + noWayUp + " " + noUpBelow);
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
