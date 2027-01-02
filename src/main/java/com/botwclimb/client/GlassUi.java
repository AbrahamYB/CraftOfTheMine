package com.botwclimb.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The look of the mod's panels (altar, settings, menu, the paraglider's cloth menu, the guide's table): smoked glass over the
 * world instead of solid black, a thin silver edge with brighter corners, translucent green buttons, flat text, and one way
 * to put something in the middle of something else: by the pixels that are seen ({@link #centred}).
 */
public final class GlassUi {
    private GlassUi() {}

    public static final int SILVER = 0xE8EEF2;
    /** Wells inside a panel (slots, cards, rows): a little darker glass, a faint silver edge, brighter when hovered. */
    public static final int WELL = 0x46000000, WELL_EDGE = 0x3AE8EEF2, WELL_HOVER = 0x9AE8EEF2;
    /** Tracks and disabled things. */
    public static final int QUIET = 0x33FFFFFF;
    /** Words: ordinary, less important, titles; then what is on or chosen, what comes next, what is wrong. */
    public static final int TEXT = 0xFFD2D8E0, MUTED = 0xFF7D8694, BRIGHT = 0xFFEDF1F6, GREEN = 0xFF00F25A, AMBER = 0xFFFFD34D, DANGER = 0xFFFF6B5B, DISABLED = 0xFF7F8998;
    /** How tall a letter is, without the room under it for tails and the next line. */
    public static final int INK = 7;

    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        panel(g, x, y, w, h, 1f);
    }

    /** A panel, faded by {@code a} (0 to 1). */
    public static void panel(GuiGraphics g, int x, int y, int w, int h, float a) {
        g.fillGradient(x, y, x + w, y + h, fade(0xC4151D25, a), fade(0xB80A0F14, a));
        g.fill(x + 1, y + 1, x + w - 1, y + 2, fade(0x1EFFFFFF, a)); // a sheen along the top
        int edge = fade(0x66000000 | SILVER, a), corner = fade(0xE0000000 | SILVER, a);
        g.fill(x, y, x + w, y + 1, edge);
        g.fill(x, y + h - 1, x + w, y + h, edge);
        g.fill(x, y + 1, x + 1, y + h - 1, edge);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, edge);
        int c = Math.min(6, Math.min(w, h) / 4); // brighter corners
        g.fill(x, y, x + c, y + 1, corner);
        g.fill(x, y, x + 1, y + c, corner);
        g.fill(x + w - c, y, x + w, y + 1, corner);
        g.fill(x + w - 1, y, x + w, y + c, corner);
        g.fill(x, y + h - 1, x + c, y + h, corner);
        g.fill(x, y + h - c, x + 1, y + h, corner);
        g.fill(x + w - c, y + h - 1, x + w, y + h, corner);
        g.fill(x + w - 1, y + h - c, x + w, y + h, corner);
    }

    /** A panel that may lie over something bright or busy (the inventory, slots): darker under the glass. */
    public static void panelOver(GuiGraphics g, int x, int y, int w, int h, float a) {
        g.fill(x, y, x + w, y + h, fade(0xDC05080B, a));
        panel(g, x, y, w, h, a);
    }

    /** A well: darker glass with a silver edge, brighter when hovered, green when picked. */
    public static void well(GuiGraphics g, int x, int y, int w, int h, boolean hover, boolean picked) {
        well(g, x, y, w, h, picked ? 0xD000F25A : hover ? WELL_HOVER : WELL_EDGE);
    }

    public static void well(GuiGraphics g, int x, int y, int w, int h, int edge) {
        g.fill(x, y, x + w, y + h, WELL);
        g.fill(x, y, x + w, y + 1, edge);
        g.fill(x, y + h - 1, x + w, y + h, edge);
        g.fill(x, y + 1, x + 1, y + h - 1, edge);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, edge);
    }

    /** A button: translucent green with a light top edge, brighter when hovered; quiet glass when it cannot be pressed. */
    public static void button(GuiGraphics g, int x, int y, int w, int h, boolean hover, boolean enabled) {
        if (!enabled) {
            g.fill(x, y, x + w, y + h, QUIET);
            return;
        }
        g.fillGradient(x, y, x + w, y + h, hover ? 0xE61BC062 : 0xD012A04E, hover ? 0xE60E9A47 : 0xD0087F3C);
        g.fill(x, y, x + w, y + 1, hover ? 0x88FFFFFF : 0x55FFFFFF);
    }

    /** A button with its words: {@code main} green, otherwise a well (what is not the point of the page). */
    public static void button(GuiGraphics g, Font font, Component label, int x, int y, int w, int h, boolean hover, boolean enabled, boolean main) {
        if (main) button(g, x, y, w, h, hover, enabled);
        else well(g, x, y, w, h, hover, false);
        centred(g, font, label, x, y, w, h, !enabled ? DISABLED : main ? 0xFFFFFFFF : hover ? BRIGHT : TEXT);
    }

    /** A switch, 24 by 10: green with a bright knob at the right when on. */
    public static void toggle(GuiGraphics g, int x, int y, boolean on, boolean hover) {
        g.fill(x, y, x + 24, y + 10, on ? GREEN : hover ? 0x55FFFFFF : QUIET);
        g.fill(on ? x + 14 : x + 2, y + 2, on ? x + 22 : x + 10, y + 8, on ? 0xFF0A3D20 : TEXT);
    }

    /** A bar for a list of which {@code seen} of {@code all} rows show, {@code at} rows down. */
    public static void scrollBar(GuiGraphics g, int x, int y, int h, float at, int seen, int all) {
        if (all <= seen) return;
        int barH = Math.max(10, h * seen / all), barY = y + Math.round((h - barH) * at / (all - seen));
        g.fill(x, y, x + 2, y + h, QUIET);
        g.fill(x, barY, x + 2, barY + barH, MUTED);
    }

    /** The name of a page at the top of a panel; the page that is open has a green line under it (drawn apart where it glides). */
    public static void tab(GuiGraphics g, Font font, Component name, int x, int y, int colour, boolean line) {
        g.drawString(font, name, x, y, colour, false);
        if (line) g.fill(x, y + 10, x + ink(font, name), y + 11, GREEN);
    }

    // ---- putting words in the middle. The font counts an empty column after the last letter and an empty row under it: half of
    // each is what makes a word or a "?" sit up and to the left. Only what is seen counts here, to the nearest pixel of the screen.

    /** How wide the words look: without the empty column after the last letter. */
    public static int ink(Font font, Component text) {
        return Math.max(0, font.width(text) - 1);
    }

    /** Words in the middle of a box, both ways. */
    public static void centred(GuiGraphics g, Font font, Component text, int x, int y, int w, int h, int colour) {
        text(g, font, text, x + (w - ink(font, text)) / 2f, y + (h - INK) / 2f, colour);
    }

    /** Words with their middle at {@code cx}. */
    public static void centredAt(GuiGraphics g, Font font, Component text, float cx, float y, int colour) {
        text(g, font, text, cx - ink(font, text) / 2f, y, colour);
    }

    public static void centredAt(GuiGraphics g, Font font, FormattedCharSequence text, float cx, float y, int colour) {
        text(g, font, text, cx - (font.width(text) - 1) / 2f, y, colour);
    }

    /** Words anywhere, also between two GUI pixels where the screen has pixels there. */
    public static void text(GuiGraphics g, Font font, Component text, float x, float y, int colour) {
        text(g, font, text.getVisualOrderText(), x, y, colour);
    }

    public static void text(GuiGraphics g, Font font, FormattedCharSequence text, float x, float y, int colour) {
        float px = (float) Minecraft.getInstance().getWindow().getGuiScale();
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, Math.round(x * px) / px, Math.round(y * px) / px, 0);
        g.drawString(font, text, 0, 0, colour, false);
        ClientCompat.popPose(g);
    }

    /** Whether to light a widget up: the mouse is on it, or the keyboard has moved to it. */
    public static boolean lit(AbstractWidget w, double mx, double my) {
        return w.isMouseOver(mx, my) || w.isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
    }

    public static int fade(int argb, float a) {
        return ((int) ((argb >>> 24) * Math.max(0f, Math.min(1f, a))) << 24) | (argb & 0xFFFFFF);
    }
}
