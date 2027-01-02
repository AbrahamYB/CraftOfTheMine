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

    // Every length here is a pixel of the original at 1080 lines, measured in it; everything is drawn on the screen's own pixels.
    private static final int CREAM = 0xFFFFF0, INK = 0x2A1C10;

    private static String flashing, shown;
    private static float flash, shownAt, goneAt = -100;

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
        UltraClient.Act a = UltraClient.mine();
        float now = UltraClient.now();
        String what = a == null ? null : a.phase == Ultrahand.AIM ? "grab" : a.phase == Ultrahand.HOLD && a.side != null ? "attach" : null;
        if (flashing != null && now - flash >= 3.5f) flashing = null;
        if (what != null && !what.equals(shown)) shownAt = now;
        if (what != null) goneAt = now;
        if (what != null) shown = what;
        else if (now - goneAt > 2f) shown = null;
        if (a == null && flashing == null && shown == null) return;
        GuiGraphics g = ClientCompat.gui(event);
        float gui = gui(), k = k();
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        ClientCompat.pushPose(g);
        ClientCompat.scale(g, 1f / gui, 1f / gui);
        float y = Math.min(h / 2f + 329.5f * k, h - 39f * gui - 36f * k); // never over the hearts
        if (flashing != null) prompt(g, w / 2f + 117.5f * k, y, k, flashing, 1f, now - flash, 1f);
        else if (shown != null && a != null) prompt(g, w / 2f + 117.5f * k, y, k, shown, pop(now - shownAt), 0f, 1f - Mth.clamp((now - goneAt) / 2f, 0f, 1f));
        if (a != null && a.phase == Ultrahand.AIM) {
            crosshair(g, w / 2f, h / 2f, k, a.target != null || a.prey != null, now - a.started);
            hints(g, w, h, gui, k, "cancel");
        } else if (a != null && a.phase == Ultrahand.HOLD) hints(g, w, h, gui, k, "move", "turn", "cancel");
        ClientCompat.popPose(g);
    }

    /** The prompt comes in too big, goes a little too small and settles. */
    private static float pop(float age) {
        float[] at = {0f, 0.7f, 2f, 3.3f, 5.3f, 8f}, size = {1.2f, 1.33f, 1.1f, 0.95f, 1.05f, 1f};
        for (int i = 1; i < at.length; i++) if (age < at[i]) return Mth.lerp((age - at[i - 1]) / (at[i] - at[i - 1]), size[i - 1], size[i]);
        return 1f;
    }

    /** A cross with four strokes round it that close in as it comes; on something movable they are arrow heads, and beat. */
    private static void crosshair(GuiGraphics g, float x, float y, float k, boolean on, float age) {
        float in = Mth.clamp(age / 1.7f, 0f, 1f);
        if (in <= 0.03f) return;
        int white = (int) (255 * in) << 24 | 0xF8FFF2;
        int t = Math.max(1, Math.round(3f * k)), T = Math.max(1, Math.round(4f * k)), arm = Math.round(14f * k), cx = Math.round(x - t / 2f), cy = Math.round(y - t / 2f);
        float flash = age < 1.2f ? 0f : 1f - Mth.clamp((age - 1.6f) / 3f, 0f, 1f);
        if (flash > 0f) for (int i = 1; i <= 9; i++) disc(g, x, y, 4f * i * k, (int) (38 * flash) << 24 | 0xFFFFFF); // it lights up
        g.fill(cx + t / 2 - arm, cy, cx + t / 2 - arm + 2 * arm, cy + t, white);
        g.fill(cx, cy + t / 2 - arm, cx + t, cy, white);
        g.fill(cx, cy + t, cx + t, cy + t / 2 - arm + 2 * arm, white);
        float ease = 1f - Mth.clamp((age - 1.3f) / 7f, 0f, 1f), away = on ? 51f - 3f * Mth.cos(age * Mth.TWO_PI / 10.5f) : 55f + 11f * ease * ease; // of its outer end
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? 1 : side == 1 ? -1 : 0, dy = side == 2 ? 1 : side == 3 ? -1 : 0;
            int out = Math.round(away * k), long_ = Math.round((on ? 9.5f : 12f) * k);
            for (int glow = 4; glow >= 1; glow--) { // soft green light round it
                int e = Math.round(glow * 1.4f * k), half = on ? Math.round(7f * k) : T / 2;
                bar(g, x, y, dx, dy, out - long_ - e, out + e, half + e, (int) (20 * in) << 24 | 0x28E8B0);
            }
            if (!on) bar(g, x, y, dx, dy, out - long_, out, T / 2f, white);
            else for (int i = 0; i < long_; i++) bar(g, x, y, dx, dy, out - long_ + i, out - long_ + i + 1, 9f * k * (i + 1) / long_, white); // it points inward
        }
    }

    /** A bar across a way out from the middle, from here to there, so far to each side. */
    private static void bar(GuiGraphics g, float x, float y, int dx, int dy, int from, int to, float half, int rgb) {
        int cx = Math.round(x), cy = Math.round(y), lo = -Math.round(half), hi = Math.max(lo + 1, Math.round(half));
        if (dx != 0) g.fill(cx + (dx > 0 ? from : -to), cy + lo, cx + (dx > 0 ? to : -from), cy + hi, rgb);
        else g.fill(cx + lo, cy + (dy > 0 ? from : -to), cx + hi, cy + (dy > 0 ? to : -from), rgb);
    }

    /**
     * What the button does: the mouse in a dark ring on a strip that runs out to the right, on its place in a faint cross of four.
     * {@code x, y}: the middle of the cross. {@code gone}: ticks since it was pressed (0: it was not): it turns white, comes through again and is gone.
     */
    private static void prompt(GuiGraphics g, float x, float y, float k, String what, float size, float gone, float a) {
        float white = gone <= 0f ? 0f : 1f - 0.3f * Mth.clamp((gone - 1f) / 0.5f, 0f, 1f);
        if (gone > 1f) a *= 1f - Mth.clamp((gone - 1f) / 2.5f, 0f, 1f);
        if (a <= 0.03f) return;
        float s = k * size, ax = x + 38f * s, ring = 35.5f * s, r = 29f * s, off = 38f * s;
        rows(g, y - off - r, y + off + r, (row, spans) -> { // the other three, as one shape, with a gap round the ring
            circle(spans, x, y - off, r, row);
            circle(spans, x, y + off, r, row);
            circle(spans, x - off, y, r, row);
            if (Math.abs(row - y) < 20f * s) spans.add(new float[] {x - 20f * s, x + 10f * s});
            cut(spans, ax, y, ring + 2.2f * s, row);
        }, (int) (0x57 * a) << 24);
        Component label = Component.translatable("gui.botwclimb.ultrahand." + what);
        int n = text(18.5f), back = gone > 0f ? lerp(white, INK, 0xFFFDE8) : 0, from = Math.round(ax), words = wide(label, n);
        float top = 21f * s, solid = Math.max(100f * s, 35f * s + words * size - 10f * k), end = solid + 95f * s, dark = gone > 0f ? 1f : 0.58f;
        int step = Math.max(1, Math.round(3f * k)), y0 = Math.round(y - top), y1 = Math.round(y + top);
        for (int i = Math.round(Mth.sqrt(ring * ring - top * top)); i < end; i += step) {
            float f = i < solid ? 1f : 1f - (i - solid) / (end - solid);
            g.fill(from + i, y0, from + i + step, y1, (int) (255 * dark * a * f) << 24 | back);
        }
        disc(g, ax, y, ring, (int) (255 * a * (gone > 0f ? 1f : 0.62f)) << 24 | back);
        if (gone > 0f && gone < 1f) return;
        int alpha = (int) (255 * a) << 24;
        disc(g, ax, y, 20.7f * s, alpha | CREAM);
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, ax, y, 0f);
        ClientCompat.scale(g, size, size);
        mouse(g, 0f, 0f, Math.max(1, Math.round(3f * k)), true, alpha);
        if ((int) (255 * a) > 8) say(g, label, Math.round(35.5f * k), 0, n, alpha | CREAM, false);
        ClientCompat.popPose(g);
    }

    /** The small line of the other controls, along the bottom. */
    private static void hints(GuiGraphics g, int w, int h, float gui, float k, String... what) {
        int n = text(17f), gap = Math.round(14f * k), apart = Math.round(68f * k), wide = -apart, tall = Math.round(16f * k);
        int y = Math.min(h - tall, Math.max(Math.round(h - 63.5f * k), Math.round(h - 30f * gui) + tall)); // under the hearts
        for (String each : what) wide += wide(Component.translatable("gui.botwclimb.ultrahand." + each), n) + gap + keyWide(each.equals("turn") ? UltraClient.TURN : null) + apart;
        int x = (w - wide) / 2;
        for (String each : what) {
            Component label = Component.translatable("gui.botwclimb.ultrahand." + each);
            say(g, label, x, y, n, 0xFF000000 | CREAM, true);
            x += wide(label, n) + gap;
            if (each.equals("turn")) key(g, UltraClient.TURN, x, y);
            else {
                float r = 14f * k;
                int p = Math.max(1, Math.round(2f * k)), cx = Math.round(x + r);
                disc(g, x + r, y, r, 0xFF000000 | CREAM);
                if (each.equals("cancel")) mouse(g, x + r, y, p, false, 0xFF000000);
                else for (int i = 0; i < 3; i++) { // the wheel: an arrow up and one down
                    g.fill(cx - (i + 1) * p, y - (4 - i) * p, cx + (i + 1) * p, y - (3 - i) * p, 0xFF000000 | INK);
                    g.fill(cx - (i + 1) * p, y + (3 - i) * p, cx + (i + 1) * p, y + (4 - i) * p, 0xFF000000 | INK);
                }
            }
            x += keyWide(each.equals("turn") ? UltraClient.TURN : null) + apart;
        }
    }

    // ---------------------------------------------------------------- pieces, all in pixels of the screen

    private static float gui() {
        return (float) Minecraft.getInstance().getWindow().getGuiScale();
    }

    private static float k() {
        return Minecraft.getInstance().getWindow().getHeight() / 1080f;
    }

    private static int lerp(float t, int from, int to) {
        return net.minecraft.util.FastColor.ARGB32.lerp(t, from, to) & 0xFFFFFF;
    }

    /** How many pixels of the screen one of the font's takes, for capitals this tall in the original. With a big GUI scale it is rounded up: whoever chose that wants to read it. */
    static int text(float capitals) {
        float n = capitals * k() / 7f;
        return Math.max(1, gui() >= 4f ? Mth.ceil(n - 0.1f) : Math.round(n));
    }

    private static Component slanted(Component c) {
        return c.copy().withStyle(net.minecraft.ChatFormatting.ITALIC);
    }

    static int wide(Component c, int n) {
        return Minecraft.getInstance().font.width(slanted(c)) * n;
    }

    /** Words, slanted as the original's, {@code y} being the middle of their capitals. */
    static void say(GuiGraphics g, Component c, int x, int y, int n, int rgb, boolean shadow) {
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, x, y - Math.round(3.5f * n), 0f);
        ClientCompat.scale(g, n, n);
        g.drawString(Minecraft.getInstance().font, slanted(c), 0, 0, rgb, shadow);
        ClientCompat.popPose(g);
    }

    /** How wide {@link #key} is; null: a round button. */
    static int keyWide(net.minecraft.client.KeyMapping key) {
        int round = Math.round(28.6f * k());
        if (key == null || key.getKey().getType() == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE && key.getKey().getValue() < 3) return round;
        int p = Math.max(1, Math.round(2f * k()));
        return Math.max(round, Minecraft.getInstance().font.width(key.getTranslatedKeyMessage()) * p + 6 * p);
    }

    /** A key as a light plate with its letter; one of the mouse's three buttons as the mouse. */
    static void key(GuiGraphics g, net.minecraft.client.KeyMapping key, int x, int y) {
        int w = keyWide(key), p = Math.max(1, Math.round(2f * k())), half = Math.round(13f * k());
        var mc = Minecraft.getInstance();
        if (key.getKey().getType() == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE && key.getKey().getValue() < 3) {
            disc(g, x + w / 2f, y, 14.3f * k(), 0xFF000000 | CREAM);
            mouse(g, x + w / 2f, y, p, key.getKey().getValue() == 2 ? null : (Boolean) (key.getKey().getValue() == 1), 0xFF000000);
            return;
        }
        g.fill(x + p, y - half, x + w - p, y + half, 0xFF000000 | CREAM);
        g.fill(x, y - half + p, x + p, y + half - p, 0xFF000000 | CREAM);
        g.fill(x + w - p, y - half + p, x + w, y + half - p, 0xFF000000 | CREAM);
        Component c = key.getTranslatedKeyMessage();
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, x + (w - (mc.font.width(c) - 1) * p) / 2, y - Math.round(3.5f * p), 0f);
        ClientCompat.scale(g, p, p);
        g.drawString(mc.font, c, 0, 0, 0xFF000000 | INK, false);
        ClientCompat.popPose(g);
    }

    /** A little mouse, 7 x 10, round x, y, with the right or the left button down, or (null) the wheel. */
    static void mouse(GuiGraphics g, float x, float y, int p, Boolean right, int alpha) {
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, Math.round(x - 3.5f * p), Math.round(y - 5f * p), 0f);
        ClientCompat.scale(g, p, p);
        int ink = alpha | INK, red = alpha | 0xE1502D;
        g.fill(1, 0, 6, 1, ink);
        g.fill(1, 9, 6, 10, ink);
        g.fill(0, 1, 1, 9, ink);
        g.fill(6, 1, 7, 9, ink);
        g.fill(3, 1, 4, 4, right == null ? red : ink);
        g.fill(1, 4, 6, 5, ink);
        if (right != null) g.fill(right ? 4 : 1, 1, right ? 6 : 3, 4, red);
        ClientCompat.popPose(g);
    }

    private interface Row {
        void at(float y, java.util.List<float[]> spans);
    }

    private static void circle(java.util.List<float[]> spans, float x, float y, float r, float row) {
        float d = r * r - (row - y) * (row - y);
        if (d > 0f) spans.add(new float[] {x - Mth.sqrt(d), x + Mth.sqrt(d)});
    }

    private static void cut(java.util.List<float[]> spans, float x, float y, float r, float row) {
        float d = r * r - (row - y) * (row - y);
        if (d <= 0f) return;
        float a = x - Mth.sqrt(d);
        for (float[] s : spans) if (s[1] > a && s[0] < x) s[1] = a; // what lies behind it on the right is taken away too
        for (float[] s : spans) if (s[0] >= x) s[0] = Math.max(s[0], x + Mth.sqrt(d));
    }

    static void disc(GuiGraphics g, float x, float y, float r, int rgb) {
        rows(g, y - r, y + r, (row, spans) -> circle(spans, x, y, r, row), rgb);
    }

    /** Fills a shape line by line, its ends as see-through as they cover their pixel. What overlaps is filled once. */
    private static void rows(GuiGraphics g, float top, float bottom, Row shape, int rgb) {
        java.util.List<float[]> spans = new java.util.ArrayList<>();
        for (int y = Mth.floor(top); y <= Mth.floor(bottom); y++) {
            spans.clear();
            shape.at(y + 0.5f, spans);
            spans.sort((a, b) -> Float.compare(a[0], b[0]));
            for (int i = 0; i < spans.size(); i++) {
                float a = spans.get(i)[0], b = spans.get(i)[1];
                while (i + 1 < spans.size() && spans.get(i + 1)[0] <= b) b = Math.max(b, spans.get(++i)[1]);
                if (b <= a) continue;
                int l = Mth.ceil(a), r = Mth.floor(b);
                if (r > l) g.fill(l, y, r, y + 1, rgb);
                if (l > a) g.fill(l - 1, y, l, y + 1, part(rgb, l - a));
                if (b > r) g.fill(r, y, r + 1, y + 1, part(rgb, b - r));
            }
        }
    }

    private static int part(int rgb, float of) {
        return (int) ((rgb >>> 24) * Mth.clamp(of, 0f, 1f)) << 24 | rgb & 0xFFFFFF;
    }
}
