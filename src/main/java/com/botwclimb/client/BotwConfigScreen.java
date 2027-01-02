package com.botwclimb.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * The mod's settings, in the look of the altar screen ({@link GlassUi}): one panel of glass, a section's name as the altar's
 * tabs are, rows of a name on the left and its switch on the right, and a line under them saying what the row under the
 * pointer does. Every change is applied and saved at once; Done only closes. All the rows are listed in {@link #buildRows()},
 * so adding a setting is one line there plus its entry in ClientConfig and en_us.json.
 * <p>
 * The rows and buttons are the game's own buttons, so Tab, the arrows, Enter and the narrator work; only their look is ours.
 */
public class BotwConfigScreen extends Screen {
    /** PAD is the one gap everywhere, as at the altar. A heading is as tall as the altar's tabs; HELP_H holds two lines. */
    private static final int W = 230, PAD = 12, HEAD_H = 21, ROW_H = 20, GAP = 2, HELP_H = 19, BUTTON_H = 18;

    /** One line of the panel: a section heading, or a setting. */
    private sealed interface Row permits Heading, Toggle {}

    private record Heading(String key) implements Row {}

    private record Toggle(String key, ModConfigSpec.BooleanValue value) implements Row {}

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>(); // one for each row (null for a heading), then Reset and Done

    public BotwConfigScreen(Screen parent) {
        super(Component.translatable("gui.botwclimb.config.title"));
        this.parent = parent;
        buildRows();
    }

    /** The whole menu, top to bottom. */
    private void buildRows() {
        rows.add(new Heading("camera"));
        rows.add(new Toggle("glider_camera", ClientConfig.gliderCameraValue()));
        rows.add(new Toggle("ascend_camera", ClientConfig.ascendCameraValue()));
        //? if <1.21.2
        rows.add(new Toggle("ultrahand_camera", ClientConfig.ultrahandCameraValue()));
    }

    // ---- layout: everything hangs off the panel's top-left, nothing is placed by eye

    private static int rowH(Row r) {
        return r instanceof Heading ? HEAD_H + PAD : ROW_H + GAP;
    }

    private int rowsH() {
        int h = -GAP;
        for (Row r : rows) h += rowH(r);
        return h;
    }

    private int panelH() {
        return rowsH() + PAD + HELP_H + PAD + BUTTON_H + PAD; // the help sits inside the panel, so nothing runs off a small screen
    }

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return Math.max(4, (height - panelH()) / 2);
    }

    @Override
    protected void init() {
        buttons.clear();
        int x = left() + PAD, y = top(), w = W - 2 * PAD;
        for (Row r : rows) {
            Button b = null;
            if (r instanceof Toggle t) b = addWidget(Button.builder(spoken(t), self -> {
                ClientConfig.set(t.value(), !t.value().get());
                say();
            }).bounds(x, y, w, ROW_H).build());
            buttons.add(b);
            y += rowH(r);
        }
        int by = top() + panelH() - PAD - BUTTON_H, bw = (w - 8) / 2;
        buttons.add(addWidget(Button.builder(Component.translatable("gui.botwclimb.config.reset"), self -> {
            ClientConfig.resetAll();
            say();
        }).bounds(x, by, bw, BUTTON_H).build()));
        buttons.add(addWidget(Button.builder(Component.translatable("gui.botwclimb.config.done"), self -> onClose()).bounds(x + w - bw, by, bw, BUTTON_H).build()));
    }

    /** What the narrator reads for a row. */
    private static Component spoken(Toggle t) {
        return CommonComponents.optionStatus(name(t), t.value().get());
    }

    private void say() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i) instanceof Toggle t) buttons.get(i).setMessage(spoken(t));
    }

    private static Component name(Toggle t) {
        return Component.translatable("gui.botwclimb.config." + t.key());
    }

    // ---- drawing

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        //? if <1.21.6
        renderBackground(g, mx, my, pt); // from 1.21.6 the game draws the background itself first (twice blurs twice, which crashes)
        int x = left(), y = top();
        GlassUi.panel(g, x, y, W, panelH());
        Component about = Component.translatable("gui.botwclimb.config.short");
        GlassUi.text(g, font, about, x + W - PAD - GlassUi.ink(font, about), y + 10, GlassUi.MUTED);
        String help = null;
        int ry = y;
        for (int i = 0; i < rows.size(); i++) {
            switch (rows.get(i)) {
                case Heading h -> GlassUi.tab(g, font, Component.translatable("gui.botwclimb.config.section." + h.key()), x + PAD, ry + 10, GlassUi.BRIGHT, true);
                case Toggle t -> {
                    Button b = buttons.get(i);
                    boolean lit = GlassUi.lit(b, mx, my);
                    GlassUi.well(g, b.getX(), ry, b.getWidth(), ROW_H, lit, false);
                    GlassUi.text(g, font, name(t), b.getX() + 8, ry + (ROW_H - GlassUi.INK) / 2f, lit ? GlassUi.BRIGHT : GlassUi.TEXT);
                    GlassUi.toggle(g, b.getX() + b.getWidth() - 8 - 24, ry + (ROW_H - 10) / 2, t.value().get(), lit);
                    if (lit && (help == null || b.isMouseOver(mx, my))) help = t.key();
                }
            }
            ry += rowH(rows.get(i));
        }
        if (help != null) { // wrapped to the panel, in the middle of its space
            var lines = font.split(Component.translatable("gui.botwclimb.config.help." + help), W - 2 * PAD);
            int n = Math.min(2, lines.size());
            float hy = y + rowsH() + PAD + (HELP_H - (10 * n - 3)) / 2f;
            for (int i = 0; i < n; i++) GlassUi.centredAt(g, font, lines.get(i), x + W / 2f, hy + i * 10, GlassUi.MUTED);
        }
        for (int i = rows.size(); i < buttons.size(); i++) {
            Button b = buttons.get(i);
            GlassUi.button(g, font, b.getMessage(), b.getX(), b.getY(), b.getWidth(), b.getHeight(), GlassUi.lit(b, mx, my), true, i == buttons.size() - 1);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
