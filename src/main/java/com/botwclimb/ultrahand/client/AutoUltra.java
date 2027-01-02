package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Dev only (the auto client with -Dbotwclimb.ultra=true): plays the reference's Ultrahand scene, at its timing, and saves stills. No real keys. */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class AutoUltra {
    private AutoUltra() {}

    /** Which file each of our sounds turns out to be, and whether it is there. */
    private static void sounds(Minecraft mc) {
        for (String n : "start aim target grab hold glue stick drop opened hover choose".split(" ")) {
            var all = mc.getSoundManager().getSoundEvent(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_" + n));
            var one = all == null ? null : all.getSound(net.minecraft.util.RandomSource.create());
            BotwClimb.LOGGER.info("AutoUltra: sound {} is {}, {}", n, one == null ? null : one.getLocation(), one != null && mc.getResourceManager().getResource(one.getPath()).isPresent() ? "there" : "MISSING");
        }
    }

    /** Every frame, where the held block is drawn, and where it would be if it jumped to each packet as it came: to measure how evenly it moves. */
    @SubscribeEvent
    public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        UltraClient.Act a = ON && Boolean.getBoolean("botwclimb.motion") ? UltraClient.mine() : null;
        if (a == null || a.phase != Ultrahand.HOLD || a.goal == null) return;
        if (a.goal != raw) {
            rawO = raw == null ? a.goal : raw;
            raw = a.goal;
        }
        float pt = ClientCompat.partialTick(false);
        Vec3 now = a.at(pt), old = rawO.lerp(raw, pt);
        System.out.println(String.format(java.util.Locale.ROOT, "MOTION %.4f %.5f %.5f %.5f %.5f %.5f %.5f", UltraClient.now(), now.x, now.y, now.z, old.x, old.y, old.z));
    }

    private static Vec3 raw, rawO;

    private static final boolean ON = Boolean.getBoolean("botwclimb.autotest") && Boolean.getBoolean("botwclimb.ultra");
    private static int wait, t = -1000;
    private static BlockPos base;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ON) return;
        Minecraft mc = Minecraft.getInstance();
        com.botwclimb.dev.AutoConfirm.pump(mc);
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
        if (mc.player.isDeadOrDying()) {
            mc.player.respawn();
            return;
        }
        if (++wait == 60) mc.getSingleplayerServer().execute(AutoUltra::scene);
        if (wait == 100) sounds(mc);
        if (wait < 160 || base == null) return;
        if (t < -100) t = -10;
        t++;
        if (t % 20 == 0) System.out.println("FPS " + t + " " + mc.getFps());
        var p = mc.player;
        if (t == -9 && Integer.getInteger("botwclimb.gui") != null) {
            mc.options.guiScale().set(Integer.getInteger("botwclimb.gui"));
            mc.resizeDisplay();
        }
        if (AutoUltraPose.ON) {
            AutoUltraPose.tick(mc, base, t);
            return;
        }
        if (Boolean.getBoolean("botwclimb.clip")) {
            clip(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.heard")) {
            heard(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.wheel")) {
            wheel(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.herd")) {
            herd(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.round")) {
            round(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.view")) {
            view(mc);
            return;
        }
        if (Boolean.getBoolean("botwclimb.mobs")) {
            mobs(mc);
            return;
        }
        Vec3 chest = Vec3.atCenterOf(base.offset(3, 0, -3)), top = Vec3.atCenterOf(base.offset(0, 4, -4));
        if (t < 0) look(p, base.getCenter().add(0.6, 1.2, -4), 1f);
        if (t == 0) UltraClient.toggle(); // 2.7 s into the clip
        if (t >= 8 && t < 34) aim(p, chest, 0.22f);
        if (t == 34) UltraClient.press();
        if (t >= 34 && t < 46) aim(p, chest, 0.2f);
        UltraClient.Act a = UltraClient.mine();
        if (t >= 50 && a != null && a.phase == Ultrahand.HOLD) {
            Vec3 to = t < 70 ? chest.add(0.2, 1.3, -0.2) : t < 100 ? Vec3.atCenterOf(base.offset(2, 2, -4)).add(-0.35, 0.1, 0.3) : t < 150 ? top.add(0.5, 0.9, 0.2) : top.add(0.35, 0.75, 0.1);
            look(p, to.add(0, -Ultrahand.RISE, 0), 0.12f);
            UltraClient.hold((float) to.add(0, -Ultrahand.RISE, 0).distanceTo(p.getEyePosition()));
        }
        if ((t == 110 || t == 116) && Boolean.getBoolean("botwclimb.turn")) UltraClient.wheel(1, true, false); // a quarter turn
        if (t == 184) UltraClient.press();
        if (t >= 0 && t % 2 == 0) ClientCompat.screenshot(mc.gameDirectory, String.format("u_%03d.png", t));
        if (t == 236) {
            BotwClimb.LOGGER.info("AutoUltra: on top is {}", mc.level.getBlockState(base.offset(0, 4, -4)));
            mc.stop();
        }
    }

    /** The user's clip on a bare stone floor: aim, grab, hold it near, far and over another block, stick it there; to lay its colours beside the game's. */
    private static void clip(Minecraft mc) {
        var p = mc.player;
        BlockPos floor = base.below();
        if (t == -9) mc.getSingleplayerServer().execute(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            for (int x = -14; x <= 14; x++) for (int z = -18; z <= 12; z++) {
                level.setBlock(floor.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 2 | 16);
                for (int y = 1; y < 8; y++) level.setBlock(floor.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2 | 16);
            }
            level.setBlock(base.offset(0, 0, -5), Blocks.BARREL.defaultBlockState(), 2 | 16);
            for (int x = 2; x < 4; x++) level.setBlock(base.offset(x, 0, -6), Blocks.OAK_PLANKS.defaultBlockState(), 2 | 16);
        });
        Vec3 barrel = Vec3.atCenterOf(base.offset(0, 0, -5));
        if (t == -8 && Boolean.getBoolean("botwclimb.eyes")) com.botwclimb.client.ClientConfig.set(com.botwclimb.client.ClientConfig.ultrahandCameraValue(), false);
        if (Boolean.getBoolean("botwclimb.back")) { // aimed at one block, then another, then put away: each is the world's own again
            if (t == 0 || t == 45) UltraClient.toggle();
            if (t < 45) aim(p, t < 22 ? barrel : Vec3.atCenterOf(base.offset(2, 0, -6)), 0.5f);
            if (t > 0 && t % 2 == 0 && t < 70) ClientCompat.screenshot(mc.gameDirectory, String.format("c_%03d.png", t));
            if (t % 10 == 0) System.out.println("HIDDEN " + t + " " + UltraChosen.SHOWN.keySet());
            if (t == 72) mc.stop();
            return;
        }
        if (t < 34) aim(p, barrel, 0.5f);
        if (t == 0) UltraClient.toggle();
        if (t == 24) UltraClient.press();
        UltraClient.Act a = UltraClient.mine();
        if (t >= 38 && a != null && a.phase == Ultrahand.HOLD) {
            Vec3 to = t < 60 ? barrel.add(-1.6, 1.0, 0.6) : t < 85 ? barrel.add(-1.2, 2.2, -3) : t < 105 ? barrel.add(0.9, 1.2, -0.2) : Vec3.atCenterOf(base.offset(2, 1, -6)).add(0, 0.6, 0);
            if (Boolean.getBoolean("botwclimb.glue") && t >= 60) to = Vec3.atCenterOf(base.offset(2, 1, -6)).add(t < 95 ? 0.1 : 0.5, 2.3 - 0.55 * ((t - 60) / 14), 0.1); // over the planks, lower each time
            look(p, to.add(0, -Ultrahand.RISE, 0), 0.2f);
            UltraClient.hold((float) to.add(0, -Ultrahand.RISE, 0).distanceTo(p.getEyePosition()));
        }
        if (t == (Boolean.getBoolean("botwclimb.glue") ? 140 : 125)) UltraClient.press();
        if (t >= 0 && (t < 24 ? t % 10 == 8 : t < 42 || t > 124 && t < 150 || t % 8 == 4 || t > 60 && (t - 60) % 14 == 12)) ClientCompat.screenshot(mc.gameDirectory, String.format("c_%03d.png", t));
        if (t == 165) mc.stop();
    }

    /** Every sound of ours, as it is played. */
    @SubscribeEvent
    public static void play(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        if (ON && (event.getName().startsWith("ultra_") || event.getName().startsWith("block.") && !event.getName().contains("spawner"))) System.out.println("HEARD " + t + " " + event.getName());
    }

    private static void at(String what) {
        System.out.println("DOES " + t + " " + what);
    }

    /** The user's own clip again, for its sounds: the choice opened and moved in, things aimed at one after the other, held, glued, let go, stuck. */
    private static void heard(Minecraft mc) {
        var p = mc.player;
        var key = UltraClient.KEY.getKey();
        if (t == -5) {
            mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).setData(BotwClimb.ASCEND_LEARNED, true);
            p.setData(BotwClimb.ASCEND_LEARNED, true);
        }
        if (t == 0 || t == 30) {
            at("open the choice");
            net.minecraft.client.KeyMapping.set(key, true);
            net.minecraft.client.KeyMapping.click(key);
        }
        if (mc.screen instanceof AbilityWheel w) {
            int side = switch (t) { case 4, 12 -> 0; case 2, 8, 9, 16, 34 -> 1; default -> -1; };
            if (side >= 0) at(side == 0 ? "point at ascend" : "point at ultrahand");
            if (side >= 0) w.point(side == 0 ? -999f : 999f, 0f);
            if (t == 20 || t == 38) {
                at("let go");
                w.keyReleased(key.getValue(), 0, 0);
            }
        }
        Vec3 chest = Vec3.atCenterOf(base.offset(3, 0, -3)), other = Vec3.atCenterOf(base.offset(0, 1, -4));
        if (t == 27) { at("put the hand away"); UltraClient.toggle(); }
        if (t == 50) at("look at the chest");
        if (t >= 44 && t < 50) look(p, p.getEyePosition().add(0, 5, -3), 1f);
        if (t >= 50 && t < 64) aim(p, chest, 1f);
        if (t == 64) at("look at another block");
        if (t >= 64 && t < 78) aim(p, other, 1f);
        if (t == 78) at("look at the sky");
        if (t >= 78 && t < 84) look(p, p.getEyePosition().add(0, 5, -3), 1f);
        if (t == 84) at("look at the chest");
        if (t >= 84 && t < 100) aim(p, chest, 1f);
        if (t == 96) { at("grab"); UltraClient.press(); }
        UltraClient.Act a = UltraClient.mine();
        if (t > 102 && a != null && a.phase == Ultrahand.HOLD) {
            Vec3 to = t < 125 ? chest.add(0, 2.6, 0) : t < 150 ? Vec3.atCenterOf(base.offset(0, 4, -4)).add(0.3, 0.2, 0.1) : chest.add(0, 2.6, 0);
            if (t == 125) at("bring it to the pile");
            if (t == 150) at("take it from the pile");
            look(p, to.add(0, -Ultrahand.RISE, 0), 0.3f);
            UltraClient.hold((float) to.add(0, -Ultrahand.RISE, 0).distanceTo(p.getEyePosition()));
        }
        if (t == 175) { at("cancel"); UltraClient.toggle(); }
        if (t == 215) mc.stop();
    }

    /** The choice of abilities with two, three and four sides; then it is taken, and the hand comes out. */
    private static void wheel(Minecraft mc) {
        var me = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
        var key = UltraClient.KEY.getKey();
        if (t == 0) {
            if (Boolean.getBoolean("botwclimb.middle")) {
                UltraClient.KEY.setKey(com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(2));
                net.minecraft.client.KeyMapping.resetMapping();
                return;
            }
            me.setData(BotwClimb.ASCEND_LEARNED, false);
            mc.player.setData(BotwClimb.ASCEND_LEARNED, false);
            AbilityWheel.show(2, 0); // not learned
        }
        if (t == 10) {
            me.setData(BotwClimb.ASCEND_LEARNED, true);
            mc.player.setData(BotwClimb.ASCEND_LEARNED, true);
            AbilityWheel.show(2, 0);
        }
        if (t == 20) AbilityWheel.show(3, 1);
        if (t == 30) AbilityWheel.show(4, 3);
        if (t == 40) mc.setScreen(null);
        if (t == 42 || t == 60) { // held (as the keyboard would say it), then a short press
            net.minecraft.client.KeyMapping.set(key, true);
            net.minecraft.client.KeyMapping.click(key);
            net.minecraft.client.KeyMapping.set(key, t == 42);
        }
        if (t >= 43 && t < 52 && mc.screen instanceof AbilityWheel w) { // the cursor comes out off the middle, and moves a little; then to the left, and to the right
            w.mouseMoved((t < 44 ? 300 : t == 44 ? 303 : t < 49 ? 0 : 600) + 0.5, t < 44 ? 90 : 91);
            System.out.println("POINTER " + t + " " + w.where());
        }
        if (t == 52 && mc.screen != null) {
            if (Boolean.getBoolean("botwclimb.middle")) mc.screen.mouseReleased(0, 0, 2);
            else mc.screen.keyReleased(key.getValue(), 0, 0);
        }
        if (t == 59 || t == 66) BotwClimb.LOGGER.info("AutoUltra: at {} the hand is {}", t, UltraClient.mine() == null ? "away" : "out"); // out by the choice, away by the press
        if (t == 70) { // and a short press again: out, without the choice
            net.minecraft.client.KeyMapping.click(key);
        }
        if (t < 40 && t % 10 == 8 || t == 42 || t == 43 || t == 44 || t == 45 || t == 46 || t == 48 || t == 51 || t == 53 || t == 54) ClientCompat.screenshot(mc.gameDirectory, String.format("w_%03d.png", t));
        if (t == 90) {
            BotwClimb.LOGGER.info("AutoUltra: after the choice the screen is {} and the hand is {}", mc.screen, UltraClient.mine() == null ? "away" : "out");
            mc.stop();
        }
    }

    /** Blocks of every kind aimed at and lifted, one after the other, near the camera: their round corners. */
    private static void round(Minecraft mc) {
        var kinds = java.util.List.of(Blocks.GRASS_BLOCK, Blocks.OAK_PLANKS, Blocks.OAK_STAIRS, Blocks.REPEATER, Blocks.REDSTONE_LAMP, Blocks.CHEST, Blocks.RED_BED, Blocks.OAK_DOOR, Blocks.HOPPER);
        int k = t % 46, i = t / 46;
        if (t < 0 || i >= kinds.size()) {
            if (i >= kinds.size()) mc.stop();
            return;
        }
        var p = mc.player;
        BlockPos at = base.offset(2, 0, -2);
        if (t == 0) com.botwclimb.client.ClientConfig.set(com.botwclimb.client.ClientConfig.ultrahandCameraValue(), false);
        if (t == 0) mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        if (k == 0) mc.getSingleplayerServer().execute(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            level.getEntities(net.minecraft.world.entity.EntityType.FALLING_BLOCK, e -> true).forEach(net.minecraft.world.entity.Entity::discard);
            for (int x = -2; x < 6; x++) for (int y = 0; y < 5; y++) for (int z = -6; z < 1; z++) level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2 | 16);
            var s = kinds.get(i).defaultBlockState();
            level.setBlock(at, s, 2 | 16);
            if (Ultrahand.half(s) != null) level.setBlock(at.offset(Ultrahand.half(s)), Ultrahand.otherHalf(s), 2 | 16);
        });
        if (k == 3) UltraClient.toggle();
        if (k < 13) aim(p, at.getCenter().add(0, kinds.get(i) == Blocks.REPEATER ? -0.42 : -0.1, 0), 0.6f);
        if (k == 13) UltraClient.press();
        if (k > 13) {
            look(p, base.getCenter().add(1.6, 0.4, -2.2), 0.3f);
            UltraClient.hold(2.6f);
        }
        if (k == 22) UltraClient.wheel(1, true, i % 2 == 1);
        if (k == 12 || k == 38) ClientCompat.screenshot(mc.gameDirectory, String.format("r_%03d.png", t));
        if (k == 40) UltraClient.toggle();
    }

    /** The camera from first person out and back, in one move; a drag with the turn key; and with the setting off, no camera at all. */
    private static void view(Minecraft mc) {
        var p = mc.player;
        if (t == -9) mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        Vec3 chest = Vec3.atCenterOf(base.offset(3, 0, -3));
        int k = t >= 100 ? t - 100 : t;
        if (t == 95) com.botwclimb.client.ClientConfig.set(com.botwclimb.client.ClientConfig.ultrahandCameraValue(), false);
        if (k < 26) aim(p, t < 95 ? chest : base.getCenter().add(-1, 1, -4), 0.4f);
        if (k == 0) UltraClient.toggle();
        if (k == 26) UltraClient.press();
        if (k > 30 && k < 60) look(p, base.getCenter().add(3, 3.5, -5), 0.12f);
        if (k == 44) UltraClient.drag(100, 0); // a quarter to the right
        if (k == 70) UltraClient.toggle();
        if (t >= 0 && k < 90) BotwClimb.LOGGER.info("AutoUltra: view {} {} out {} away {} up {} lie {}", t, mc.options.getCameraType(), String.format("%.2f", ClientCompat.cameraPos().distanceTo(p.getEyePosition())),
                UltraClient.mine() == null, String.format("%.2f", com.botwclimb.client.ClimbCamera.overShoulder(1f)), UltraClient.mine() == null ? null : UltraClient.mine().goalTurn);
        if (t >= 0 && (k % 10 == 4 || k > 69 && k < 78)) ClientCompat.screenshot(mc.gameDirectory, String.format("v_%03d.png", t));
        if (t == 80) BotwClimb.LOGGER.info("AutoUltra: the chest let go of: {}", BlockPos.betweenClosedStream(base.offset(-8, -1, -14), base.offset(12, 6, 6)).map(b -> mc.level.getBlockState(b)).filter(b -> b.is(Blocks.CHEST)).toList());
        if (t == 195) mc.stop();
    }

    /** Many kinds of animals and monsters at once, washed orange; then a cow held close; and what it costs. */
    private static void herd(Minecraft mc) {
        var p = mc.player;
        if (t == -9) mc.options.framerateLimit().set(260);
        if (t == 0) mc.getSingleplayerServer().execute(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            for (int y = 0; y < 6; y++) for (int x = -1; x < 1; x++) level.setBlock(base.offset(x, y, -4), Blocks.AIR.defaultBlockState(), 2);
            String[] kinds = "cow sheep pig chicken wolf cat rabbit villager horse llama fox bee creeper zombie skeleton spider enderman slime iron_golem blaze phantom axolotl witch drowned".split(" ");
            for (int i = 0; i < kinds.length; i++) {
                var e = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(kinds[i])).create(level);
                e.moveTo(base.getX() + 0.5 + (i % 8 - 3.5) * 1.7, base.getY() + i / 8 * 0.9, base.getZ() - 4.5 - i / 8 * 2.4, 25, 0);
                if (e instanceof net.minecraft.world.entity.Mob m) m.setNoAi(true);
                e.setNoGravity(true);
                level.addFreshEntity(e);
                if (i == 0) cow = e.getId();
            }
        });
        var e = mc.level.getEntity(cow);
        if (t > 0 && t < 60) look(p, base.getCenter().add(0, 1, -7), 0.3f);
        if (t == 38 || t == 78 || t == 138) BotwClimb.LOGGER.info("AutoUltra: {} fps, the hand is {}", mc.getFps(), UltraClient.mine() == null ? "away" : "out");
        if (t == 40) UltraClient.toggle();
        if (e != null && t > 80 && t < 100) aim(p, e.position().add(0, 0.8, 0), 0.5f);
        if (t == 100) UltraClient.press();
        if (t > 104) {
            look(p, base.getCenter().add(-1, 1.6, -5), 0.2f);
            if (t < 120) UltraClient.hold(2.6f);
        }
        if (t == 39 || t == 60 || t == 79 || t == 98 || t == 125 || t == 139) ClientCompat.screenshot(mc.gameDirectory, String.format("h_%03d.png", t));
        if (t == 145) mc.stop();
    }

    private static int cow;

    /** Animals, then a door, a bed and plain earth, each aimed at, lifted and let go. */
    private static void mobs(Minecraft mc) {
        var p = mc.player;
        if (t == 0) mc.getSingleplayerServer().execute(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            var kinds = java.util.List.of(net.minecraft.world.entity.EntityType.COW, net.minecraft.world.entity.EntityType.SHEEP, net.minecraft.world.entity.EntityType.CREEPER, net.minecraft.world.entity.EntityType.BOAT, net.minecraft.world.entity.EntityType.WOLF);
            for (int i = 0; i < kinds.size(); i++) {
                var e = kinds.get(i).create(level);
                e.moveTo(base.getX() + 0.5 + (i - 1.5) * 1.9, base.getY(), base.getZ() - 5.5, 0, 0);
                if (e instanceof net.minecraft.world.entity.Mob m) m.setNoAi(i != 0);
                level.addFreshEntity(e);
                if (i == 0) cow = e.getId();
            }
            for (int y = 0; y < 6; y++) for (int x = -1; x < 1; x++) level.setBlock(base.offset(x, y, -4), Blocks.AIR.defaultBlockState(), 2);
            var door = Blocks.OAK_DOOR.defaultBlockState();
            level.setBlock(base.offset(-3, 0, -3), door, 2 | 16);
            level.setBlock(base.offset(-3, 1, -3), Ultrahand.otherHalf(door), 2 | 16);
        });
        if (t == 10) UltraClient.toggle();
        var e = mc.level.getEntity(cow);
        UltraClient.Act a = UltraClient.mine();
        if (a != null && e != null && t < 60) aim(p, e.position().add(0, 0.8, 0), 0.4f);
        if (t == 40) UltraClient.press();
        if (t >= 60 && t < 130) look(p, base.getCenter().add(1.5, 1.2, -5), 0.1f);
        if (t == 80) UltraClient.wheel(1, true, true);
        if (t == 110) UltraClient.press(); // lets go
        if (t == 118) UltraClient.toggle();
        if (t >= 125 && t < 150) aim(p, Vec3.atCenterOf(base.offset(-3, 1, -3)), 0.3f);
        if (t == 150) UltraClient.press();
        if (t >= 155 && t < 200) look(p, base.getCenter().add(1, 1, -5), 0.1f);
        if (t == 190) UltraClient.press();
        if (t % 6 == 0) ClientCompat.screenshot(mc.gameDirectory, String.format("m_%03d.png", t));
        if (t == 200) {
            BotwClimb.LOGGER.info("AutoUltra: the cow is {}", e);
            mc.stop();
        }
    }

    private static void aim(net.minecraft.client.player.LocalPlayer p, Vec3 at, float k) {
        turn(p, at.subtract(ClientCompat.cameraPos()), k);
    }

    private static void look(net.minecraft.client.player.LocalPlayer p, Vec3 at, float k) {
        turn(p, at.subtract(p.getEyePosition()), k);
    }

    private static void turn(net.minecraft.client.player.LocalPlayer p, Vec3 to, float k) {
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z)), pitch = (float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)));
        p.setYRot(p.getYRot() + Mth.wrapDegrees(yaw - p.getYRot()) * k);
        p.setXRot(p.getXRot() + (pitch - p.getXRot()) * k);
        p.setYHeadRot(p.getYRot());
    }

    private static void scene() {
        var p = Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
        ServerLevel level = p.serverLevel();
        BlockPos b = new BlockPos(p.blockPosition().getX(), 170, p.blockPosition().getZ());
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        level.setDayTime(3000);
        level.setWeatherParameters(6000, 0, false, false);
        for (int x = -22; x <= 22; x++) for (int z = -26; z <= 10; z++) {
            int hill = Math.max(0, (-z - 11) / 2) + Math.max(0, (Math.abs(x) - 12) / 2);
            for (int y = -2; y < 14; y++) level.setBlock(b.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            for (int y = -2; y < hill; y++) level.setBlock(b.offset(x, y, z), (y == hill - 1 || y == -1 ? Blocks.GRASS_BLOCK : Blocks.DIRT).defaultBlockState(), 2);
            if (hill == 0 && (x * 7 + z * 13 & 7) < 4 && Math.abs(x) + Math.abs(z) > 1) level.setBlock(b.offset(x, 0, z), Blocks.SHORT_GRASS.defaultBlockState(), 2);
        }
        for (int y = 0; y < 6; y++) for (int x : new int[] {-7, 6}) level.setBlock(b.offset(x, y, -9), Blocks.OAK_LOG.defaultBlockState(), 2);
        for (int x = 2; x < 5; x++) level.setBlock(b.offset(x, 0, -8), Blocks.STONE.defaultBlockState(), 2);
        var piston = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
        Object[][] tower = {{piston, Blocks.SLIME_BLOCK}, {piston, piston}, {Blocks.SLIME_BLOCK, piston}, {Blocks.SLIME_BLOCK, Blocks.SLIME_BLOCK}, {Blocks.TNT, null}};
        for (int y = 0; y < tower.length; y++) for (int i = 0; i < 2; i++) if (tower[y][i] != null)
            level.setBlock(b.offset(i - 1, y, -4), tower[y][i] instanceof Block k ? k.defaultBlockState() : (net.minecraft.world.level.block.state.BlockState) tower[y][i], 2);
        level.setBlock(b.offset(3, 0, -3), Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH), 3);
        if (level.getBlockEntity(b.offset(3, 0, -3)) instanceof net.minecraft.world.Container c) c.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
        p.teleportTo(level, b.getX() + 0.5, b.getY(), b.getZ() + 0.5, 180f, 5f);
        base = b;
    }
}
