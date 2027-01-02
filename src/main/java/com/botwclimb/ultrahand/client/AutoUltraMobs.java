package com.botwclimb.ultrahand.client;

import com.botwclimb.client.ClientCompat;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Dev scene (-Dbotwclimb.alive): a warden, a husk and a cow held one after the other, each with something to look at that goes round them, then turned with the key; where they face, on the server and as drawn, is printed. */
final class AutoUltraMobs {
    private AutoUltraMobs() {}

    static final boolean ON = Boolean.getBoolean("botwclimb.alive");
    private static final int LONG = 130;
    private static Mob held, foe;

    static void tick(Minecraft mc, BlockPos base, int t) {
        var p = mc.player;
        int part = Math.floorDiv(t, LONG), u = Math.floorMod(t, LONG);
        if (t < 0) return;
        if (part > 2) {
            mc.stop();
            return;
        }
        Vec3 mid = Vec3.atBottomCenterOf(base.offset(0, 0, -5));
        if (u == 0) mc.getSingleplayerServer().execute(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            level.setDayTime(6000);
            for (int x = -8; x <= 8; x++) for (int z = -14; z <= 3; z++) for (int y = 0; y < 8; y++) level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2 | 16);
            if (held != null) held.discard();
            if (foe != null) foe.discard();
            held = (part == 0 ? EntityType.WARDEN : part == 1 ? EntityType.HUSK : EntityType.COW).create(level);
            held.moveTo(mid.x, mid.y, mid.z, 0, 0);
            held.setYBodyRot(0);
            held.setYHeadRot(0);
            if (part == 0) held.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 1200L); // or it digs itself in
            level.addFreshEntity(held);
            foe = EntityType.IRON_GOLEM.create(level);
            foe.setNoAi(true);
            foe.setInvulnerable(true);
            foe.moveTo(mid.x, mid.y, mid.z + 4.5 - 11, 0, 0);
            level.addFreshEntity(foe);
        });
        if (held == null) return;
        if (u > 5) mc.getSingleplayerServer().execute(() -> {
            double a = u < 60 ? Math.PI : Math.PI + (u - 60) * 0.05; // stays behind it for a while, then goes round
            foe.setPos(held.getX() + Math.sin(a) * 5, mid.y, held.getZ() + Math.cos(a) * 5);
            if (held instanceof net.minecraft.world.entity.monster.warden.Warden w) {
                if (w.getTarget() == null) w.setAttackTarget(foe); // first, or it roars
                if (u % 20 == 6) w.increaseAngerAt(foe, 150, false);
            } else if (part == 1) held.setTarget(foe);
        });
        if (u == 4 && UltraClient.mine() == null) UltraClient.toggle();
        if (u > 1 && u < 26) Aim.at(p, held.position().add(0, 0.9, 0));
        if (u == 24) UltraClient.press();
        UltraClient.Act a = UltraClient.mine();
        if (u > 30 && u < 120) {
            Aim.look(p, mid.add(0, 1.6, 0));
            UltraClient.hold(5f);
        }
        if (u == 100) UltraClient.wheel(1, true, false);
        if (u == 122 && UltraClient.mine() != null) UltraClient.toggle();
        if (u % 5 == 4 && a != null && a.prey instanceof LivingEntity e) System.out.println(String.format(java.util.Locale.ROOT, "ALIVE %s %d %s server yaw %.0f body %.0f head %.0f drawn yaw %.0f body %.0f head %.0f foe %.0f", held.getType().toShortString(), u, a.phase == Ultrahand.HOLD ? "held" : "aimed",
                Mth.wrapDegrees(held.getYRot()), Mth.wrapDegrees(held.yBodyRot), Mth.wrapDegrees(held.yHeadRot), Mth.wrapDegrees(e.getYRot()), Mth.wrapDegrees(e.yBodyRot), Mth.wrapDegrees(e.yHeadRot),
                Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-(foe.getX() - held.getX()), foe.getZ() - held.getZ())))));
        if (u == 22 || u == 40 || u == 58 || u == 75 || u == 90 || u == 99 || u == 108) ClientCompat.screenshot(mc.gameDirectory, String.format("a_%d_%03d.png", part, u));
    }

    private static final class Aim {
        static void at(net.minecraft.client.player.LocalPlayer p, Vec3 to) {
            turn(p, to.subtract(ClientCompat.cameraPos()));
        }

        static void look(net.minecraft.client.player.LocalPlayer p, Vec3 to) {
            turn(p, to.subtract(p.getEyePosition()));
        }

        private static void turn(net.minecraft.client.player.LocalPlayer p, Vec3 to) {
            p.setYRot(p.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-to.x, to.z)) - p.getYRot()) * 0.4f);
            p.setXRot(p.getXRot() + ((float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z))) - p.getXRot()) * 0.4f);
        }
    }
}
