package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Ultrahand's sounds (sounds.json says which; a resource pack may put others in their place). Each client plays them itself from the phases it is told of. */
final class UltraSounds {
    private UltraSounds() {}

    private static SoundEvent sound(String name) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_" + name));
    }

    private static void play(String name, Vec3 at, float volume, float pitch) {
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound(name), SoundSource.PLAYERS, volume, pitch, RandomSource.create(), at.x, at.y, at.z));
    }

    /** The ability choice's own small sounds, at no place in the world. */
    static void ui(String name, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound(name), 1f, volume));
    }

    static void phase(Entity player, UltraClient.Act a) {
        if (player == null) return;
        if (a.phase == Ultrahand.AIM) {
            play("start", player.getEyePosition(), 0.7f, 1f);
            Minecraft.getInstance().getSoundManager().play(new Hum(player, a, "aim"));
        } else if (a.phase == Ultrahand.HOLD) {
            play("grab", player.getEyePosition(), 1f, 1f);
            Minecraft.getInstance().getSoundManager().play(new Hum(player, a, "hold"));
        }
    }

    static void glue(Vec3 at) {
        play("glue", at, 0.5f, 0.95f + 0.1f * (float) Math.random());
    }

    static void stuck(BlockPos pos) {
        play("stick", Vec3.atCenterOf(pos), 0.8f, 1f);
    }

    /** A block that was let go has come down. */
    static void landed(Vec3 at) {
        play("drop", at, 0.5f, 1f);
    }

    /** The quiet hum of the hand while it looks for something, and another while it holds it: one goes as the other comes. */
    private static final class Hum extends AbstractTickableSoundInstance {
        private final Entity player;
        private final UltraClient.Act act;
        private final int phase;

        Hum(Entity player, UltraClient.Act act, String name) {
            super(sound(name), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.player = player;
            this.act = act;
            phase = act.phase;
            looping = true;
            delay = 0;
            volume = 0.01f;
            tick();
        }

        @Override
        public void tick() {
            boolean on = UltraClient.ACTS.get(player.getId()) == act && act.phase == phase;
            volume += ((on ? 0.3f : 0f) - volume) * 0.15f;
            if (player.isRemoved() || !on && volume < 0.012f) {
                stop();
                return;
            }
            x = player.getX();
            y = player.getEyeY();
            z = player.getZ();
        }
    }
}
