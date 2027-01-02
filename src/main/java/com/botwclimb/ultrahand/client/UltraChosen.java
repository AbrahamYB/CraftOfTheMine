package com.botwclimb.ultrahand.client;

import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * The block that is aimed at, really round and not only painted so. While it is, the world's drawing of its section leaves it out
 * ({@code UltraHideMixin}) and {@link UltraWorld} draws it, as it does with a held one. Only a picture: the world keeps the block.
 */
public final class UltraChosen {
    private UltraChosen() {}

    static final class Shown {
        final BlockState state;
        float round, was;
        /** Ticks since the world draws it again; a few, until its section is built. */
        int back;

        Shown(BlockState state) {
            this.state = state;
        }

        float round(float pt) {
            float k = Mth.lerp(pt, was, round);
            return k * k * (3f - 2f * k);
        }
    }

    static final Map<BlockPos, Shown> SHOWN = new HashMap<>();
    /** What the world leaves out. Read while sections are built, on other threads: never changed, only replaced. */
    private static volatile long[] hidden = {};
    private static Object level;

    public static boolean hides(int x, int y, int z) {
        long[] all = hidden;
        if (all.length == 0) return false;
        long at = BlockPos.asLong(x, y, z);
        for (long l : all) if (l == at) return true;
        return false;
    }

    /** Once a tick. {@code target}: the block that is aimed at, or null. */
    static void tick(Minecraft mc, BlockPos target) {
        if (mc.level != level) { // another world: there is nothing to give back
            level = mc.level;
            SHOWN.clear();
            hidden = new long[0];
        }
        if (mc.level == null || target == null && SHOWN.isEmpty()) return;
        if (target != null) {
            BlockState s = mc.level.getBlockState(target);
            Shown is = SHOWN.get(target);
            if ((is == null || is.state != s) && UltraShape.bends(mc, s, target)) SHOWN.put(target.immutable(), new Shown(s));
        }
        SHOWN.entrySet().removeIf(e -> {
            Shown s = e.getValue();
            if (mc.level.getBlockState(e.getKey()) != s.state) return true; // taken, or broken
            s.was = s.round;
            boolean on = e.getKey().equals(target);
            s.round = Mth.clamp(s.round + (on ? 0.25f : -0.25f), 0f, 1f);
            s.back = on || s.was > 0f ? 0 : s.back + 1;
            return s.back > 6;
        });
        long[] now = SHOWN.entrySet().stream().filter(e -> e.getValue().back == 0).flatMap(e -> {
            BlockPos half = Ultrahand.half(e.getValue().state);
            return half == null ? java.util.stream.Stream.of(e.getKey()) : java.util.stream.Stream.of(e.getKey(), e.getKey().offset(half));
        }).mapToLong(BlockPos::asLong).sorted().toArray();
        long[] old = hidden;
        if (java.util.Arrays.equals(now, old)) return;
        hidden = now;
        for (long l : old) if (java.util.Arrays.binarySearch(now, l) < 0) again(mc, l);
        for (long l : now) if (java.util.Arrays.binarySearch(old, l) < 0) again(mc, l);
    }

    private static void again(Minecraft mc, long at) {
        int x = BlockPos.getX(at), y = BlockPos.getY(at), z = BlockPos.getZ(at);
        mc.levelRenderer.setBlocksDirty(x, y, z, x, y, z);
    }
}
