package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/** Ultrahand on the screen: its crosshair, what the button would do, and the other controls along the bottom. */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class UltraHud {
    private UltraHud() {}

    private static String flashing;
    private static float flash;
    private static float close, closeAt;

    /** A prompt whose button was just pressed: it flashes white and is gone. */
    static void pressed(String what) {
        flashing = what;
        flash = UltraClient.now();
    }

    /** The hands are busy: no hotbar (nor vanilla's crosshair). */
    @SubscribeEvent
    public static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (UltraClient.mine() == null) return;
        ResourceLocation n = event.getName();
        if (n.equals(VanillaGuiLayers.HOTBAR) || n.equals(VanillaGuiLayers.CROSSHAIR) || n.equals(VanillaGuiLayers.EXPERIENCE_BAR) || n.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || n.equals(VanillaGuiLayers.SELECTED_ITEM_NAME)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;
        GuiGraphics g = ClientCompat.gui(event);
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        UltraClient.Act a = UltraClient.mine();
        float now = UltraClient.now(), since = now - flash;
        if (flashing != null && since < 7f) prompt(mc, g, cx + 29, cy + 84, flashing, since, true);
        if (a == null) return;
        if (a.phase == Ultrahand.AIM) {
            if (now - a.started > 2f) crosshair(g, cx, cy, (a.target != null || a.prey != null), now);
            if (since >= 7f || flashing == null) prompt(mc, g, cx + 29, cy + 84, "grab", 0f, (a.target != null || a.prey != null));
            hints(mc, g, "cancel");
        } else if (a.phase == Ultrahand.HOLD) {
            if (a.side != null) prompt(mc, g, cx + 29, cy + 84, "attach", 0f, true);
            hints(mc, g, "move", "turn", "cancel");
        }
    }

    /** A cross with four strokes round it; on something movable they close in and become dots. */
    private static void crosshair(GuiGraphics g, int x, int y, boolean on, float now) {
        close = Mth.clamp(close + (on ? 1f : -1f) * Mth.clamp(now - closeAt, 0f, 1f) * 0.45f, 0f, 1f);
        closeAt = now;
        int white = 0xF2FFFFFF, from = Math.round(Mth.lerp(close, 10f, 11f)), to = Math.round(Mth.lerp(close, 15f, 13f)), w = close > 0.5f ? 1 : 0;
        g.fill(x - 4, y, x + 5, y + 1, white);
        g.fill(x, y - 4, x + 1, y, white);
        g.fill(x, y + 1, x + 1, y + 5, white);
        g.fill(x - to, y, x - from, y + 1 + w, white);
        g.fill(x + 1 + from, y, x + 1 + to, y + 1 + w, white);
        g.fill(x, y - to, x + 1 + w, y - from, white);
        g.fill(x, y + 1 + from, x + 1 + w, y + 1 + to, white);
    }

    /** What the button does, on the button's place in a faint cross of four. {@code gone}: ticks since it was pressed (0: it was not). */
    private static void prompt(Minecraft mc, GuiGraphics g, int x, int y, String what, float gone, boolean ready) {
        float a = gone > 0f ? 1f - Mth.clamp((gone - 3f) / 4f, 0f, 1f) : ready ? 1f : 0.8f;
        if (a <= 0.03f) return;
        int dark = (int) (0x58 * a) << 24, c = 13;
        g.fill(x - c / 2, y - c / 2 - c, x + c / 2 + 1, y + c / 2 + 1 + c, dark);
        g.fill(x - c / 2 - c, y - c / 2, x - c / 2, y + c / 2 + 1, dark);
        g.fill(x + 3, y - 1, x + 6, y + 2, (int) (0xE0 * a) << 24 | 0xF5B43C);
        boolean flash = gone > 0f && gone < 4f;
        int bx = x + c / 2 + 2, by = y - 8, back = flash ? 0xFFFFFF : 0x0A0A0A, alpha = (int) (255 * a) << 24;
        Component label = Component.translatable("gui.botwclimb.ultrahand." + what);
        int wide = mc.font.width(label) + 22;
        for (int i = 0; i < wide; i += 2) g.fill(bx + 15 + i, by + 2, bx + 17 + i, by + 14, (int) (0xB4 * a * (1f - i / (float) wide)) << 24 | back); // the label's strip runs out to the right
        g.fill(bx, by, bx + 16, by + 16, alpha | back);
        g.fill(bx + 2, by + 2, bx + 14, by + 14, alpha | 0xF5F5F5);
        mouse(g, bx + 5, by + 3, true, alpha);
        if ((int) (255 * a) > 8) g.drawString(mc.font, label, bx + 19, by + 4, alpha | 0xFFFFFF, false);
    }

    /** A little mouse, 6 x 9, with the right or the left button down. */
    static void mouse(GuiGraphics g, int x, int y, boolean rightButton, int alpha) {
        int ink = alpha | 0x1E1E1E, red = alpha | 0xE1502D;
        g.fill(x + 1, y, x + 6, y + 1, ink);
        g.fill(x + 1, y + 9, x + 6, y + 10, ink);
        g.fill(x, y + 1, x + 1, y + 9, ink);
        g.fill(x + 6, y + 1, x + 7, y + 9, ink);
        g.fill(x + 3, y + 1, x + 4, y + 4, ink);
        g.fill(x + 1, y + 4, x + 6, y + 5, ink);
        if (rightButton) g.fill(x + 4, y + 1, x + 6, y + 4, red);
        else g.fill(x + 1, y + 1, x + 3, y + 4, red);
    }

    /** The small line of the other controls, along the bottom. */
    private static void hints(Minecraft mc, GuiGraphics g, String... what) {
        float s = 0.75f;
        int gap = 16, box = 12, wide = -gap;
        for (String w : what) wide += mc.font.width(Component.translatable("gui.botwclimb.ultrahand." + w)) + 3 + box + gap;
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, g.guiWidth() / 2f - wide * s / 2f, g.guiHeight() - 11f, 0f);
        ClientCompat.scale(g, s, s);
        int x = 0;
        for (String w : what) {
            Component label = Component.translatable("gui.botwclimb.ultrahand." + w);
            g.drawString(mc.font, label, x, 1, 0xF0FFFFFF, true);
            x += mc.font.width(label) + 3;
            g.fill(x, -1, x + box, box - 1, 0xF0F5F5F5);
            if (w.equals("cancel")) mouse(g, x + 3, 0, false, 0xFF000000);
            else if (w.equals("move")) { // the wheel: an arrow up and one down
                for (int i = 0; i < 3; i++) {
                    g.fill(x + 5 - i, 1 + i, x + 7 + i, 2 + i, 0xFF1E1E1E);
                    g.fill(x + 5 - i, 8 - i, x + 7 + i, 9 - i, 0xFF1E1E1E);
                }
            } else {
                Component key = UltraClient.TURN.getTranslatedKeyMessage();
                g.drawString(mc.font, key, x + (box - mc.font.width(key)) / 2 + 1, 1, 0xFF1E1E1E, false);
            }
            x += box + gap;
        }
        ClientCompat.popPose(g);
    }
}
