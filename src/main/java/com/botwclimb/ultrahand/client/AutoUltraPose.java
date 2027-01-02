package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Dev scene (-Dbotwclimb.pose, with -Dbotwclimb.slim for the slim model, -Dbotwclimb.armor for armor and something in both hands): the body and the cape at every height, turning, walking, sneaking and flying, from the front and from behind. */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
final class AutoUltraPose {
    private AutoUltraPose() {}

    static final boolean ON = Boolean.getBoolean("botwclimb.pose") || AutoUltraMobs.ON;

    static void tick(Minecraft mc, BlockPos base, int t) {
        if (AutoUltraMobs.ON) {
            AutoUltraMobs.tick(mc, base, t);
            return;
        }
        var p = mc.player;
        var keys = mc.options;
        if (t == 0) {
            dress(mc);
            if (Boolean.getBoolean("botwclimb.armor")) mc.getSingleplayerServer().execute(() -> {
                var me = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                me.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
                me.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_LEGGINGS));
                me.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_BOOTS));
                me.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
                me.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TORCH));
            });
            UltraClient.toggle();
        }
        if (t >= 8 && t < 42) {
            Vec3 to = Vec3.atCenterOf(base.offset(3, 0, -3)).subtract(t < 30 && t > 20 ? p.getEyePosition() : ClientCompat.cameraPos());
            if (t < 20 || t > 30) {
                p.setYRot(p.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-to.x, to.z)) - p.getYRot()) * 0.3f);
                p.setXRot(p.getXRot() + ((float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z))) - p.getXRot()) * 0.3f);
            }
        }
        see(mc, t >= 22 && t < 28);
        if (t == 18 || t == 26) shot(mc, "aim", t);
        if (t == 41) UltraClient.press();
        if (t == 44) UltraClient.hold(4f);
        float[] pitch = {0, 45, -35, -80};
        if (t >= 46 && t < 126) {
            int k = (t - 46) / 20, u = (t - 46) % 20;
            p.setXRot(p.getXRot() + (pitch[k] - p.getXRot()) * 0.35f);
            p.setYRot(p.getYRot() + Mth.wrapDegrees(180 - p.getYRot()) * 0.3f);
            see(mc, u >= 14);
            if (u == 12 || u == 18) shot(mc, "hold" + (int) pitch[k], t);
        }
        if (t >= 126 && t < 166) { // round and round, faster than the block follows
            p.setXRot(-10);
            p.setYRot(p.getYRot() + (t < 150 ? 24 : -30));
            see(mc, t % 12 >= 6);
            if (t % 3 == 2) shot(mc, "turn", t);
        }
        if (t >= 166 && t < 206) {
            p.setYRot(p.getYRot() + Mth.wrapDegrees((t < 186 ? 90 : 270) - p.getYRot()) * 0.25f);
            keys.keyUp.setDown(t < 194);
            keys.keyLeft.setDown(t >= 178 && t < 194);
            keys.keyDown.setDown(t >= 194);
            see(mc, t % 10 >= 5);
            if (t % 5 == 4) shot(mc, "walk", t);
        }
        if (t == 206) {
            keys.keyUp.setDown(false);
            keys.keyLeft.setDown(false);
            keys.keyDown.setDown(false);
            keys.keyShift.setDown(true);
        }
        if (t >= 206 && t < 222) see(mc, t >= 216);
        if (t == 215 || t == 220) shot(mc, "sneak", t);
        if (t == 222) {
            keys.keyShift.setDown(false);
            mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).setGameMode(GameType.CREATIVE));
        }
        if (t == 226) {
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.setDeltaMovement(0, 0.6, 0);
        }
        if (t >= 228 && t < 252) {
            p.setXRot(-20);
            keys.keyUp.setDown(true);
            see(mc, t % 10 >= 5);
            if (t % 5 == 4) shot(mc, "fly", t);
        }
        if (t == 252) keys.keyUp.setDown(false);
        if (t == 258) UltraClient.toggle();
        if (t >= 258) see(mc, false);
        if (t == 260 || t == 263 || t == 268) shot(mc, "left", t);
        if (t == 272) { // aiming, and looking about
            p.getAbilities().flying = false;
            UltraClient.toggle();
        }
        if (t >= 284 && t < 308) {
            p.setXRot(12);
            p.setYRot(p.getYRot() + (t < 296 ? 14 : -14));
            if (t % 3 == 1) shot(mc, "look", t);
        }
        if (t == 310) mc.stop();
    }

    private static void see(Minecraft mc, boolean front) {
        mc.options.setCameraType(front ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK);
    }

    private static void shot(Minecraft mc, String what, int t) {
        ClientCompat.screenshot(mc.gameDirectory, String.format("p_%03d_%s.png", t, what));
    }

    /** What the body's turn is each time the player is drawn. */
    @SubscribeEvent
    public static void drawn(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre event) {
        UltraClient.Act a = ON ? UltraClient.mine() : null;
        var p = event.getEntity();
        if (a == null || a.phase == Ultrahand.PULL) return;
        System.out.println(String.format(java.util.Locale.ROOT, "BODY %.4f %.3f %.3f", UltraClient.now(), Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot), Mth.rotLerp(event.getPartialTick(), p.yHeadRotO, p.yHeadRot)));
    }

    private static void dress(Minecraft mc) {
        var img = new com.mojang.blaze3d.platform.NativeImage(64, 32, true);
        for (int x = 0; x < 22; x++) for (int y = 0; y < 17; y++) img.setPixelRGBA(x, y, (y / 3 + x / 3) % 2 == 0 ? 0xFF2030D0 : 0xFF30B0F0);
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "dev_cape");
        mc.getTextureManager().register(id, new net.minecraft.client.renderer.texture.DynamicTexture(img));
        try {
            var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            var f = net.minecraft.client.multiplayer.PlayerInfo.class.getDeclaredField("skinLookup");
            f.setAccessible(true);
            var k = info.getSkin();
            var model = Boolean.getBoolean("botwclimb.slim") ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE;
            java.util.function.Supplier<PlayerSkin> worn = () -> new PlayerSkin(k.texture(), k.textureUrl(), id, k.elytraTexture(), model, k.secure());
            f.set(info, worn);
        } catch (ReflectiveOperationException e) {
            BotwClimb.LOGGER.warn("AutoUltraPose: no cape", e);
        }
    }
}
