package com.botwclimb.client;

import com.botwclimb.BotwClimb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Matrix4f;

/**
 * The mod's own menu, reached from a small stamina-wheel button to the right of a row of the pause menu and the title screen, so
 * the settings are one click away without another mod's mod list. The idea of a button beside the vanilla menu rows comes from
 * the Create mod (by the Create Team); this is our own code and our own look, the glass of the altar screen.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class ModMenu {
    private static final String ISSUES = "https://github.com/AbrahamYB/CraftOfTheMine/issues";
    /** The button on the screen now (null when the screen has none), so its wheel can be drawn on top of it. */
    private static Button button;

    private ModMenu() {}

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        button = null;
        Screen screen = event.getScreen();
        String row = screen instanceof PauseScreen ? "menu.reportBugs" : screen instanceof TitleScreen ? "menu.multiplayer" : null;
        if (row == null) return;
        String label = Component.translatable(row).getString();
        for (var l : event.getListenersList()) {
            if (l instanceof AbstractWidget w && w.getMessage().getString().equals(label)) {
                int right = w.getX() + w.getWidth(); // after the last button on that row: from 26.1 Report Bugs is one of a row of icons
                for (var o : event.getListenersList())
                    if (o instanceof AbstractWidget ow && ow.getY() == w.getY() && ow.getX() >= w.getX()) right = Math.max(right, ow.getX() + ow.getWidth());
                button = Button.builder(Component.empty(), b -> Minecraft.getInstance().setScreen(new Menu(screen)))
                        .bounds(right + 4, w.getY(), 20, 20)
                        .tooltip(Tooltip.create(Component.translatable("gui.botwclimb.menu.title")))
                        .build();
                event.addListener(button);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (button == null || !event.getScreen().children().contains(button)) return;
        //? if >=1.21.2 && <1.21.5 {
        /*ClientCompat.gui(event).flush(); // the buttons are batched until the end of the frame here: draw them now, or ours covers its icon
        *///?}
        wheel(ClientCompat.gui(event), button.getX() + 10f, button.getY() + 10f, 0.36f);
    }

    /** The stamina wheel, full, as the mod's emblem. */
    static void wheel(GuiGraphics g, float cx, float cy, float s) {
        Matrix4f m = GuiShapes.pose(g);
        StaminaHud.beginDraw(Minecraft.getInstance(), g);
        float[][] r = StaminaHud.RINGS;
        StaminaHud.ring(m, cx, cy, r[0][0] * s, r[0][1] * s, 0f, 1f, 0x00F25A, 1f);
        for (int q = 0; q < 4; q++) StaminaHud.ring(m, cx, cy, r[1][0] * s, r[1][1] * s, q * 0.25f + 0.01f, (q + 1) * 0.25f - 0.01f, 0x00F25A, 1f);
        StaminaHud.endDraw();
    }

    /** The menu itself, in the glass of the altar screen: the emblem, the name and version, then the buttons (the game's own, so the keyboard works; only the look is ours). */
    public static final class Menu extends Screen {
        private static final int W = 190, PAD = 12, BUTTON_H = 18, GAP = 4;
        private static final float WHEEL_S = 1.1f;
        private static final int WHEEL_R = Math.round(StaminaHud.RINGS[2][1] * WHEEL_S), NAME_Y = PAD + 2 * WHEEL_R + PAD, FIRST_Y = NAME_Y + GlassUi.INK + PAD;
        private static final int H = FIRST_Y + 4 * BUTTON_H + 2 * GAP + PAD + PAD;
        private final Screen parent;
        private final java.util.List<Button> buttons = new java.util.ArrayList<>();
        private final String version = ModList.get().getModContainerById(BotwClimb.MOD_ID).map(c -> c.getModInfo().getVersion().toString()).orElse("");

        public Menu(Screen parent) {
            super(Component.translatable("gui.botwclimb.menu.title"));
            this.parent = parent;
        }

        private int left() {
            return (width - W) / 2;
        }

        private int top() {
            return Math.max(4, (height - H) / 2);
        }

        @Override
        protected void init() {
            buttons.clear();
            add("configure", b -> minecraft.setScreen(new BotwConfigScreen(this)));
            add("guide", b -> minecraft.setScreen(new com.botwclimb.client.guide.GuideScreen(com.botwclimb.client.guide.GuideScenes.all(), 0, this)));
            add("issues", b -> ConfirmLinkScreen.confirmLinkNow(this, /*? if >=26.3 {*//*java.net.URI.create(ISSUES)*//*?} else {*/ISSUES/*?}*/));
            add("back", b -> onClose());
        }

        private void add(String key, Button.OnPress press) {
            int n = buttons.size(), y = top() + FIRST_Y + n * (BUTTON_H + GAP) + (n == 3 ? PAD - GAP : 0); // the way back stands apart
            buttons.add(addWidget(Button.builder(Component.translatable("gui.botwclimb.menu." + key), press).bounds(left() + PAD, y, W - 2 * PAD, BUTTON_H).build()));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            //? if <1.21.6
            renderBackground(g, mx, my, pt); // from 1.21.6 the game draws the background itself first (twice blurs twice, which crashes)
            int x = left(), y = top();
            GlassUi.panel(g, x, y, W, H);
            wheel(g, x + W / 2f, y + PAD + WHEEL_R, WHEEL_S);
            Component name = title.copy().withStyle(st -> st.withColor(GlassUi.GREEN & 0xFFFFFF)).append(Component.literal(" v" + version).withStyle(st -> st.withColor(GlassUi.MUTED & 0xFFFFFF)));
            GlassUi.centredAt(g, font, name, x + W / 2f, y + NAME_Y, 0xFFFFFFFF);
            for (Button b : buttons) GlassUi.button(g, font, b.getMessage(), b.getX(), b.getY(), b.getWidth(), b.getHeight(), GlassUi.lit(b, mx, my), true, false);
            GlassUi.centredAt(g, font, Component.translatable("gui.botwclimb.menu.credit"), width / 2f, height - 12, 0xFFA0A0A0);
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }
}
