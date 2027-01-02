package com.botwclimb.dev;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ascend.RideClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Dev only (run: gradlew runAutoClient, which sets -Dbotwclimb.autotest): joins the world in run-auto, digs a
 * cave, Ascends out of it and Descends back, and saves a screenshot of every third tick of each ride to run-auto/screenshots, then
 * quits. It is how the rides' look is checked without anyone at the keyboard.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class AutoShots {
    private static final boolean ON = Boolean.getBoolean("botwclimb.autotest");
    private static final boolean EVERY = Boolean.getBoolean("botwclimb.record"); // -Precord: a 60 fps video (three frames per tick) of before, during and after both rides
    private static final boolean COLORS = Boolean.getBoolean("botwclimb.colors"); // -Pcolors: a colour per body part on the default skins, to read a pose from a frame (1.21.1 only)
    private static int recN;
    //? if <1.21.5 {
    private static final boolean PIPE = EVERY; // straight into the video encoder (dev/VideoPipe.java)
    //?} else {
    /*private static final boolean PIPE = false; // a picture per tick
    *///?}
    private static final boolean SCREENS = Boolean.getBoolean("botwclimb.screens"); // -Pscreens: the pause menu's button, the mod's menu, settings, altar screen and guide, then quit
    private static final boolean SHADOW = Boolean.getBoolean("botwclimb.shadow"); // -Pshadow: close-ups of the altar's shadow on a red floor

    private static int stage, wait;
    private static int guideScene, guideFrame;
    private static boolean shotNow;
    private static String shotName;

    private AutoShots() {}

    /** The paraglider's cloth menu in the inventory: the button, the list, a fabric to learn and one that is known. */
    private static void fabrics(Minecraft mc, int at) {
        if (at == 10) mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
        if (at == 18) snap("ui_1_inventory.png");
        if (!(mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> s)) return;
        if (at == 20) com.botwclimb.client.paraglider.FabricPicker.press(s, -1);
        if (at == 22) com.botwclimb.client.paraglider.FabricPicker.press(s, 1);
        if (at == 32) snap("ui_2_cloth_locked.png");
        if (at == 34) mc.player.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STRING, 64));
        if (at == 36) com.botwclimb.client.paraglider.FabricPicker.press(s, 0);
        if (at == 48) snap("ui_3_cloth_first.png");
        if (at == 50) mc.setScreen(null);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ON || Boolean.getBoolean("botwclimb.ultra")) return; // Ultrahand has its own scene (AutoUltra)
        if (EVERY) {
            com.botwclimb.client.ascend.TotkRide.recordClock += 1f;
            com.botwclimb.client.ascend.TotkRide.recordPartial = 0f;
        }
        Minecraft mc = Minecraft.getInstance();
        AutoConfirm.pump(mc);
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
        if (mc.player.isDeadOrDying()) { // a world saved on the death screen: come back to life first
            mc.player.respawn();
            return;
        }
        wait++;
        var server = mc.getSingleplayerServer();
        switch (stage) {
            case 0 -> { // let the world settle, then set the scene
                if (COLORS && wait == 5) colorSkin();
                if (Boolean.getBoolean("botwclimb.cape") && wait == 5) cape(); // -Pcape: the rider wears one (1.21.1 only)
                if (wait < 150) return;
                if (Boolean.getBoolean("botwclimb.guide")) { // -Pguide: film our guide scenes, three frames per tick (a 60 fps video)
                    stage = 55;
                    wait = 0;
                    return;
                }
                if (SCREENS) {
                    stage = 40;
                    wait = 0;
                    return;
                }
                if (SHADOW) {
                    server.execute(AutoShots::prepareShadow);
                    stage = 20;
                    wait = 0;
                    return;
                }
                server.execute(AutoShots::prepareAscend);
                stage = 70;
                wait = 0;
            }
            case 20 -> { // shadow close-ups: a view from above at the base, a low one, then the altar as an item, then quit
                if (wait == 30) server.execute(() -> look(1.6, 0.5, -90f, 45f));
                if (wait == 45) snap("shadow_a.png");
                if (wait == 50) server.execute(() -> look(0.3, 0.5, -90f, 28f));
                if (wait == 65) snap("shadow_b.png");
                if (wait == 70) server.execute(() -> look(-1.4, 0.5, 90f, 45f));
                if (wait == 85) snap("shadow_c.png");
                if (wait == 90) server.execute(() -> look(-2.2, 2.2, 135f, 30f));
                if (wait == 105) snap("shadow_d.png");
                if (wait == 130) server.execute(() -> look(3.2, 5.5, 90f, 30f, 3));
                if (wait == 145) snap("shadow_f.png");
                if (wait == 160) server.execute(AutoShots::altarItems); // the altar as an item: hotbar, hand, on the ground, at 0, 3 and 8 upgrades
                if (wait == 175) snap("altar_0.png");
                if (wait == 180) server.execute(() -> player().setData(BotwClimb.STAMINA_UPGRADES, 3));
                if (wait == 195) snap("altar_3.png");
                if (wait == 200) server.execute(() -> player().setData(BotwClimb.STAMINA_UPGRADES, 8));
                if (wait == 215) snap("altar_8.png");
                if (wait == 225) {
                    mc.stop();
                    stage = 6;
                }
            }
            case 40 -> { // one screen every 12 ticks: open, let it draw, snap
                if (wait == 1 && Integer.getInteger("botwclimb.gui") != null) {
                    mc.options.guiScale().set(Integer.getInteger("botwclimb.gui"));
                    //? if <26.1
                    mc.resizeDisplay();
                }
                fabrics(mc, wait);
                if (wait == 58) mc.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)); // the pause menu with our button beside Report Bugs
                if (wait == 66) snap("ui_5_pause.png");
                if (wait == 68) mc.setScreen(new com.botwclimb.client.ModMenu.Menu(mc.screen));
                if (wait == 76) snap("ui_6_menu.png");
                if (wait == 78) mc.setScreen(new com.botwclimb.client.altar.AltarScreen(mc.player.blockPosition()));
                if (wait == 86) snap("ui_7_altar.png");
                if (wait == 90) { // the guide's altar scene: the items being thrown, then the notes after the table
                    com.botwclimb.client.guide.GuideScreen.clockOverride = 330f;
                    mc.setScreen(new com.botwclimb.client.guide.GuideScreen(com.botwclimb.client.guide.GuideScenes.all(), 0, null));
                }
                if (wait == 100) snap("ui_8_guide_throw.png");
                if (wait == 102) com.botwclimb.client.guide.GuideScreen.clockOverride = 560f;
                if (wait == 110) snap("ui_9_guide_notes.png");
                if (wait == 114) mc.setScreen(new com.botwclimb.client.BotwConfigScreen(null));
                if (wait == 122) snap("ui_10_config.png");
                //? if <1.21.9 {
                if (wait >= 115 && wait < 121 && mc.screen instanceof com.botwclimb.client.BotwConfigScreen c) { // the keyboard: to the first row, switched and back; then the mouse
                    if (wait == 115) mc.setLastInputType(net.minecraft.client.InputType.KEYBOARD_TAB);
                    if (wait == 116) c.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_TAB, 0, 0);
                    if (wait == 117 || wait == 118) c.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0);
                    if (wait == 119 && c.children().get(1) instanceof net.minecraft.client.gui.components.AbstractWidget w) c.mouseClicked(w.getX() + 5, w.getY() + 5, 0);
                    BotwClimb.LOGGER.info("AutoShots: settings at {}: {} {}, focus {}", wait, com.botwclimb.client.ClientConfig.gliderCameraValue().get(), com.botwclimb.client.ClientConfig.ascendCameraValue().get(), c.getFocused());
                }
                //?}
                if (wait == 123) server.execute(() -> { // the altar's Ascend page: without a shard, then learned
                    player().setData(BotwClimb.ASCEND_LEARNED, false);
                    player().setData(BotwClimb.STAMINA_UPGRADES, 3);
                });
                if (wait == 124) mc.setScreen(new com.botwclimb.client.altar.AltarScreen(mc.player.blockPosition())); // the Stamina page with upgrades left
                if (wait == 126) snap("ui_10b_altar_part.png");
                if (wait == 127) mc.setScreen(new com.botwclimb.client.altar.AltarScreen(mc.player.blockPosition()).showAscend());
                if (wait == 134) snap("ui_11_ascend.png");
                if (wait == 136) server.execute(() -> player().setData(BotwClimb.ASCEND_LEARNED, true));
                if (wait == 144) snap("ui_12_ascend_learned.png");
                if (wait == 146) server.execute(() -> player().setData(BotwClimb.STAMINA_UPGRADES, 8));
                if (wait == 152) snap("ui_13_ascend_maxed.png");
                if (wait == 154) mc.setScreen(new com.botwclimb.client.altar.AltarScreen(mc.player.blockPosition()));
                if (wait == 160) snap("ui_14_altar_maxed.png");
                if (wait == 161 && mc.screen instanceof com.botwclimb.client.altar.AltarScreen altar) altar.mouseClicked(altar.helpCentre()[0], altar.helpCentre()[1], 0); // the "?": the altar's lesson
                if (wait == 163) snap("ui_15_altar_lesson.png");
                if (wait == 163 && Boolean.getBoolean("botwclimb.screensonly")) mc.stop();
                int n = (wait - 168) / 3;
                if (wait == 164) { // the Ascend lesson, a still every 8 ticks of it
                    com.botwclimb.client.guide.GuideScreen.clockOverride = 0f;
                    mc.setScreen(new com.botwclimb.client.guide.GuideScreen(com.botwclimb.client.guide.GuideScenes.all(), com.botwclimb.client.guide.GuideScenes.ASCEND_INDEX, null));
                }
                if (n * 8 > com.botwclimb.client.guide.GuideScenes.ASCEND.length() + 8) {
                    learn(mc, server);
                    return;
                }
                if (wait >= 168 && (wait - 168) % 3 == 0) com.botwclimb.client.guide.GuideScreen.clockOverride = n * 8f;
                if (wait >= 168 && (wait - 168) % 3 == 1) snap(String.format("lesson_%03d.png", n * 8));
            }
            case 55 -> { // each scene from the start, its clock a third of a tick per frame, then a pause on its last frame
                var scenes = com.botwclimb.client.guide.GuideScenes.all();
                if (wait == 1) {
                    guideScene = Integer.getInteger("botwclimb.guide.first", 0);
                    guideFrame = 0;
                    com.botwclimb.client.guide.GuideScreen.clockOverride = 0f;
                    mc.setScreen(new com.botwclimb.client.guide.GuideScreen(scenes, guideScene, null));
                }
                if (wait < 4) return;
                float t = guideFrame / 3f;
                com.botwclimb.client.guide.GuideScreen.clockOverride = t;
                snap(String.format("guide%d_%04d.png", guideScene, guideFrame));
                guideFrame++;
                if (t > scenes.get(guideScene).length() + 20) {
                    if (++guideScene >= scenes.size()) {
                        mc.stop();
                        return;
                    }
                    guideFrame = 0;
                    com.botwclimb.client.guide.GuideScreen.clockOverride = 0f;
                    mc.setScreen(new com.botwclimb.client.guide.GuideScreen(scenes, guideScene, null));
                }
            }
            case 70 -> { // in a cave under real ground: Ascend to the surface, look round a moment, Descend back into the cave, then quit
                if (wait >= 10) rec();
                if (Boolean.getBoolean("botwclimb.rain")) mc.level.setRainLevel(1f); // -Prain: full rain at once
                var ride = RideClient.get(mc.player.getId());
                if (!EVERY && ride != null && (mc.level.getGameTime() - ride.since()) % 3 == 1) snap(String.format("%s_%03d.png", LEGS[leg], mc.level.getGameTime() - ride.since()));
                if (wait == 30) server.execute(() -> com.botwclimb.common.ascend.Ascend.request(player()));
                if (wait == 34 && RideClient.get(mc.player.getId()) == null) BotwClimb.LOGGER.warn("AutoShots: the Ascend did not start");
                if (wait > 40 && RideClient.get(mc.player.getId()) == null && ++ascendAfter == 20) {
                    BotwClimb.LOGGER.info("AutoShots: after {} at {}", LEGS[leg], player().position().subtract(net.minecraft.world.phys.Vec3.atLowerCornerOf(cave)));
                    if (leg == Integer.getInteger("botwclimb.legs", LEGS.length) - 1) { // -Plegs=1: only the Ascend
                        BotwClimb.LOGGER.info("AutoShots finished");
                        mc.stop();
                        stage = 6;
                    } else {
                        boolean below = ++leg == 2; // still standing where the Ascend came up: the same key takes them back down; then with Shift into the pit below, and the key alone back up from it
                        ascendAfter = -1000;
                        server.execute(() -> { if (below) com.botwclimb.common.ascend.Ascend.requestDown(player()); else com.botwclimb.common.ascend.Ascend.request(player()); });
                    }
                }
                if (leg > 0 && ascendAfter < 0 && wait > 40 && RideClient.get(mc.player.getId()) != null) ascendAfter = 0; // count again once the Descend has begun
            }
            default -> { }
        }
    }

    private static int learnTick;

    /** Learning Ascend for real: unlearned the key only says so, then a shard is offered at an altar through the screen's own clicks, and the lesson opens. */
    private static void learn(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        int i = ++learnTick;
        if (i == 1) {
            com.botwclimb.client.guide.GuideScreen.clockOverride = -1f;
            mc.setScreen(null);
            server.execute(() -> {
                player().setGameMode(GameType.SURVIVAL);
                player().setData(BotwClimb.ASCEND_LEARNED, false);
                player().setData(BotwClimb.STAMINA_UPGRADES, 0);
                player().getInventory().clearContent();
                com.botwclimb.common.Compat.level(player()).setBlock(player().blockPosition().above(3), BotwClimb.ALTAR_BLOCK.get().defaultBlockState(), 3);
            });
        }
        if (i == 5) com.botwclimb.client.ClientCompat.sendToServer(new com.botwclimb.network.AscendPayload());
        if (i == 12) snap("ui_15_unknown.png");
        var screen = mc.screen;
        if (i == 14) mc.setScreen(new com.botwclimb.client.altar.AltarScreen(mc.player.blockPosition().above(3)).showAscend());
        if (screen instanceof com.botwclimb.client.altar.AltarScreen altar) {
            double[] b = altar.learnButtonCentre();
            if (i == 18) altar.mouseClicked(b[0], b[1], 0); // no shard yet: the button is grey and does nothing
            if (i == 21) snap("ui_16_no_shard.png");
            if (i == 22) server.execute(() -> player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ECHO_SHARD, 2)));
            if (i == 30) snap("ui_17_has_shard.png");
            if (i == 35) altar.mouseClicked(b[0], b[1], 0);
            if (i == 40) snap("ui_18a_learning.png"); // the words changing over
            if (i == 45) snap("ui_18b_learning.png");
            if (i == 49) snap("ui_18c_learning.png");
            if (i == 58) snap("ui_18_learning.png");
        }
        if (i == 120) {
            snap("ui_19_lesson.png");
            BotwClimb.LOGGER.info("AutoShots: learned={} known by the client={} shards left={} screen={}", player().getData(BotwClimb.ASCEND_LEARNED), mc.player.getData(BotwClimb.ASCEND_LEARNED),
                    player().getInventory().countItem(net.minecraft.world.item.Items.ECHO_SHARD), screen);
        }
        if (i == 130) mc.stop();
    }

    /**
     * Replaces every default skin (in memory only, nothing on disk) with one that has a colour per body part: head red, body green, right arm
     * blue, left arm yellow, right leg magenta, left leg cyan, and nothing on the outer layers.
     */
    private static void colorSkin() {
        //? if <1.21.2 {
        int[][] parts = {{0, 0, 32, 16, 0xE02020}, {16, 16, 40, 32, 0x20C040}, {40, 16, 56, 32, 0x2060F0}, {32, 48, 48, 64, 0xF0E020}, {0, 16, 16, 32, 0xE020E0}, {16, 48, 32, 64, 0x20E0E0}};
        for (String model : new String[] {"wide", "slim"}) {
            for (String name : new String[] {"alex", "ari", "efe", "kai", "makena", "noor", "steve", "sunny", "zuri"}) {
                var img = new com.mojang.blaze3d.platform.NativeImage(64, 64, true);
                for (int[] r : parts) {
                    int abgr = 0xFF000000 | (r[4] & 255) << 16 | (r[4] >> 8 & 255) << 8 | (r[4] >> 16 & 255);
                    for (int x = r[0]; x < r[2]; x++) for (int y = r[1]; y < r[3]; y++) img.setPixelRGBA(x, y, abgr);
                }
                Minecraft.getInstance().getTextureManager().register(net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/entity/player/" + model + "/" + name + ".png"),
                        new net.minecraft.client.renderer.texture.DynamicTexture(img));
            }
        }
        //?}
    }

    private static void cape() {
        //? if <1.21.2 {
        var img = new com.mojang.blaze3d.platform.NativeImage(64, 32, true);
        for (int x = 0; x < 22; x++) for (int y = 0; y < 17; y++) img.setPixelRGBA(x, y, (y / 3 + x / 3) % 2 == 0 ? 0xFF2030D0 : 0xFF30B0F0);
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "dev_cape");
        Minecraft mc = Minecraft.getInstance();
        mc.getTextureManager().register(id, new net.minecraft.client.renderer.texture.DynamicTexture(img));
        try {
            var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            var f = net.minecraft.client.multiplayer.PlayerInfo.class.getDeclaredField("skinLookup");
            f.setAccessible(true);
            var k = info.getSkin();
            java.util.function.Supplier<net.minecraft.client.resources.PlayerSkin> worn = () -> new net.minecraft.client.resources.PlayerSkin(k.texture(), k.textureUrl(), id, k.elytraTexture(), k.model(), k.secure());
            f.set(info, worn);
        } catch (ReflectiveOperationException e) {
            BotwClimb.LOGGER.warn("AutoShots: no cape", e);
        }
        //?}
    }

    /** The number of the next recorded frame (to line sounds up with the video). */
    public static int frame() {
        return PIPE ? VideoPipe.frames() : recN;
    }

    private static void rec() {
        if (!EVERY || shotNow) return;
        if (PIPE) {
            if (!(Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen)) VideoPipe.tick();
            return;
        }
        shotNow = true;
        shotName = String.format("rec_%04d.png", recN++);
    }

    private static void snap(String name) {
        shotNow = true;
        shotName = name;
    }

    private static ServerPlayer player() {
        return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
    }

    //? if <1.21.2 {
    private static final float SIDE = Float.parseFloat(System.getProperty("botwclimb.side", "0")); // -Pside[=degrees]: the rider drawn turned, to see a ride from the side

    @SubscribeEvent
    public static void turned(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre event) {
        if (!ON || SIDE == 0f) return;
        event.getPoseStack().pushPose();
        event.getPoseStack().mulPose(com.mojang.math.Axis.YP.rotationDegrees(SIDE));
    }

    @SubscribeEvent
    public static void turnedBack(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post event) {
        if (ON && SIDE != 0f) event.getPoseStack().popPose();
    }
    //?}

    @SubscribeEvent
    public static void beforeFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        if (ON && PIPE) VideoPipe.before(event.getPartialTick());
    }

    @SubscribeEvent
    public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        if (ON && PIPE) VideoPipe.after(event.getPartialTick());
        if (!ON || !shotNow || Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen) return; // after the whole frame, GUI included
        shotNow = false;
        Minecraft mc = Minecraft.getInstance();
        com.botwclimb.client.ClientCompat.screenshot(mc.gameDirectory, shotName);
    }

    private static int ascendAfter;

    private static final String[] LEGS = {"up", "down", "below", "back"};
    private static int leg;
    /** The middle of the cave's floor. */
    private static BlockPos cave;

    /** A land spot near the player, and a lit 7 x 7 room, 7 high, dug four blocks under its surface (real ground overhead), the player in the middle of it. */
    private static void prepareAscend() {
        ServerPlayer p = player();
        if (com.botwclimb.common.Compat.level(p) != p.level().getServer().overworld()) com.botwclimb.common.Compat.teleport(p, p.level().getServer().overworld(), 0.5, 100, 0.5, 0f, 0f);
        ServerLevel level = com.botwclimb.common.Compat.level(p);
        p.setGameMode(GameType.SURVIVAL);
        p.setData(BotwClimb.ASCEND_LEARNED, true);
        p.level().getServer().getWorldData().overworldData().setGameTime(470_000_000L); // a very old world: effects timed by the world's age in floats go by jumps there
        p.getInventory().clearContent();
        if (Boolean.getBoolean("botwclimb.armor")) { // -Parmor: leggings and boots, to see them bend with the knees
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS));
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_BOOTS));
        }
        if (EVERY) level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "tick rate 5");
        level.setDayTime(6000);
        if (Boolean.getBoolean("botwclimb.rain")) level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "weather rain");
        if (Boolean.getBoolean("botwclimb.night")) // -Pnight: midnight, to hold the ride's glow against footage shot in dark rooms (a command: setDayTime is gone in 26.x)
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set midnight");
        BlockPos spot = null;
        for (int r = 0; r < 200 && spot == null; r += 8) for (int a = 0; a < 8 && spot == null; a++) { // the nearest dry, open ground
            int x = p.blockPosition().getX() + (int) (r * Math.cos(a * Math.PI / 4)), z = p.blockPosition().getZ() + (int) (r * Math.sin(a * Math.PI / 4));
            level.getChunkAt(new BlockPos(x, 0, z));
            int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            var ground = level.getBlockState(new BlockPos(x, top - 1, z));
            if (ground.getFluidState().isEmpty() && (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT) || ground.is(Blocks.SAND) || ground.is(Blocks.STONE))) spot = new BlockPos(x, top, z);
        }
        if (spot == null) spot = p.blockPosition();
        int high = Integer.getInteger("botwclimb.ascend.high", 7), floor = spot.getY() - high - Integer.getInteger("botwclimb.ascend.over", 4); // -Pover=<blocks>: how much rock is over the cave // -Pascend=<blocks>: how high the cave is; a tall one is filmed from right against a wall
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            level.setBlock(spot.offset(x, floor - 1 - spot.getY(), z), Blocks.STONE.defaultBlockState(), 2);
            for (int y = 0; y < high; y++) level.setBlock(new BlockPos(spot.getX() + x, floor + y, spot.getZ() + z), Blocks.AIR.defaultBlockState(), 2);
        }
        for (int y = Math.min(high - 1, 6); y < high; y += 7) for (int x = -3; x <= 3; x += 2) for (int z = -3; z <= 3; z += 2) // light all over, so the cave is bright
            level.setBlock(new BlockPos(spot.getX() + x, floor + y, spot.getZ() + z), Blocks.LIGHT.defaultBlockState(), 2);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = floor + high; y < spot.getY(); y++) { // solid overhead: no natural cave in what the ride passes through
            var at = new BlockPos(spot.getX() + x, y, spot.getZ() + z);
            if (level.getBlockState(at).getCollisionShape(level, at).isEmpty()) level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
        }
        cave = new BlockPos(spot.getX(), floor, spot.getZ());
        for (int x = 1; x <= 7; x++) for (int z = -3; z <= 3; z++) for (int y = -10; y <= -2; y++) // a pit in solid stone under the cave, only its edge within reach of a Descend with Shift
            level.setBlock(cave.offset(x, y, z), (x >= 3 && x <= 6 && Math.abs(z) <= 2 && y >= -9 && y <= -5 ? (y == -5 ? Blocks.LIGHT : Blocks.AIR) : Blocks.STONE).defaultBlockState(), 2);
        com.botwclimb.common.Compat.teleport(p, level, spot.getX() + 0.5, floor, spot.getZ() + (high > 7 ? 3.69 : 0.5), -90f, 8f);
    }

    /** A red concrete floor (so a shadow shows), an altar three blocks west of the pad's middle. */
    private static void prepareShadow() {
        ServerPlayer p = Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
        ServerLevel level = com.botwclimb.common.Compat.level(p);
        BlockPos base = p.blockPosition();
        p.setGameMode(GameType.CREATIVE);
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
            level.setBlock(base.offset(x, -1, z), floor().defaultBlockState(), 2);
            for (int y = 0; y <= 10; y++) level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        level.setBlock(base.offset(-3, 0, 0), BotwClimb.ALTAR_BLOCK.get().defaultBlockState(), 3);
        // and one on a corner of a small plateau: no shadow should hang over the air beside it
        for (int y = -1; y <= 1; y++) level.setBlock(base.offset(-1, y, 6), floor().defaultBlockState(), 2);
        for (int x = -2; x <= 0; x++) for (int z = 5; z <= 7; z++) level.setBlock(base.offset(x, 2, z), floor().defaultBlockState(), 2);
        level.setBlock(base.offset(0, 3, 5), BotwClimb.ALTAR_BLOCK.get().defaultBlockState(), 3);
        level.setDayTime(6000);
        shadowBase = base;
    }

    private static BlockPos shadowBase = BlockPos.ZERO;

    private static void altarItems() {
        ServerPlayer p = player();
        look(0.3, 0.5, -90f, 25f);
        p.setData(BotwClimb.STAMINA_UPGRADES, 0);
        for (int i = 0; i < 3; i++) p.getInventory().setItem(i, new net.minecraft.world.item.ItemStack(BotwClimb.ALTAR_ITEM.get()));
        var level = com.botwclimb.common.Compat.level(p);
        var drop = new net.minecraft.world.entity.item.ItemEntity(level, shadowBase.getX() + 1.9, shadowBase.getY() + 0.2, shadowBase.getZ() + 0.5, new net.minecraft.world.item.ItemStack(BotwClimb.ALTAR_ITEM.get()));
        drop.setPickUpDelay(32767);
        drop.setDeltaMovement(0, 0, 0);
        level.addFreshEntity(drop);
    }

    private static net.minecraft.world.level.block.Block floor() { // red, so a shadow shows (26.2 renamed it, so those versions use stone)
        //? if >=26.2 {
        /*return Blocks.SMOOTH_STONE;
        *///?} else {
        return Blocks.RED_WOOL;
        //?}
    }

    private static void look(double dx, double dz, float yaw, float pitch) {
        look(dx, dz, yaw, pitch, 0);
    }

    private static void look(double dx, double dz, float yaw, float pitch, int dy) {
        ServerPlayer p = player();
        p.setNoGravity(true);
        com.botwclimb.common.Compat.teleport(p, com.botwclimb.common.Compat.level(p), shadowBase.getX() + 0.5 + dx, shadowBase.getY() + dy, shadowBase.getZ() + dz, yaw, pitch);
    }
}
