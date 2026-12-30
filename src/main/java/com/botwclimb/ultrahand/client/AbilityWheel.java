package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.AscendClient;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.client.GuiShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * The abilities to choose from: hold the ability key, move the mouse toward one, let go.
 * <p>
 * It has one side for each ability: two face each other, three make a triangle, four a square. A new ability is one more {@link Ability}.
 */
public final class AbilityWheel extends Screen {
    enum Ability {
        ASCEND("ascend", "ability_ascend", 16, 21) {
            @Override
            void use() {
                AscendClient.use();
            }

            @Override
            boolean known() {
                var p = Minecraft.getInstance().player;
                return p != null && (p.isCreative() || p.getData(BotwClimb.ASCEND_LEARNED));
            }
        },
        ULTRAHAND("ultrahand", "ability_hand", 15, 24) {
            @Override
            void use() {
                UltraClient.toggle();
            }
        };

        final Component label;
        final ResourceLocation icon;
        final int w, h;

        Ability(String name, String icon, int w, int h) {
            label = Component.translatable("gui.botwclimb.ability." + name);
            this.icon = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "textures/gui/" + icon + ".png");
            this.w = w;
            this.h = h;
        }

        abstract void use();

        boolean known() {
            return true;
        }
    }

    static void tick(Minecraft mc) {
        boolean pressed = false;
        while (UltraClient.KEY.consumeClick()) pressed = true;
        if (pressed && mc.screen == null) mc.setScreen(new AbilityWheel(Ability.values()));
    }

    // ------------------------------------------------------------------------------------------------ the screen

    private static final int PANEL = 0xE61C1E1B, PICKED = 0xFF00BFFF, TAKEN = 0xFFDDEFEE, EDGE = 0xFFFFF29A, POINTER = 0xFFFFEB6E;
    private static final float DEEP = 31f, GAP = 1.3f;

    private final Ability[] all;
    private Ability picked;
    private float px, py, opened;
    private int taken = -1;

    AbilityWheel(Ability[] all) {
        super(Component.translatable("gui.botwclimb.ability"));
        this.all = all;
    }

    @Override
    protected void init() {
        GLFW.glfwSetInputMode(ClientCompat.windowHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN); // the yellow pointer stands for it
    }

    @Override
    public void removed() {
        GLFW.glfwSetInputMode(ClientCompat.windowHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int middleY() {
        return height / 2 - 11;
    }

    /** How far from the middle the panels begin: three or four long sides would sit too far out where eight short ones do. */
    private float inner() {
        return all.length == 3 ? 19f : all.length == 4 ? 27f : 33f;
    }

    /** The way to a panel. The first two stay left and right whatever comes with them: a third goes under them (a triangle on its base), a fourth over them. */
    private float angle(int i) {
        return switch (all.length) {
            case 1, 2 -> i == 0 ? Mth.PI : 0f;
            case 3 -> (i == 0 ? -5f : i == 1 ? -1f : 3f) * Mth.PI / 6f;
            case 4 -> i == 0 ? Mth.PI : (i - 1) * Mth.HALF_PI * (i == 3 ? -0.5f : 1f);
            default -> -Mth.HALF_PI + i * Mth.TWO_PI / all.length;
        };
    }

    /** A panel's corners, from the middle of the choice: inner, inner, outer, outer (x, y each). */
    private float[] corners(int i) {
        float a = angle(i), cos = Mth.cos(a), sin = Mth.sin(a), half = Mth.PI / (all.length <= 2 ? 8 : all.length), in = inner(), out = in + DEEP, cut = GAP / Mth.cos(half);
        float hi = in * (float) Math.tan(half) - cut, ho = out * (float) Math.tan(half) - cut;
        return new float[] {cos * in + sin * hi, sin * in - cos * hi, cos * in - sin * hi, sin * in + cos * hi, cos * out - sin * ho, sin * out + cos * ho, cos * out + sin * ho, sin * out - cos * ho};
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (taken >= 0) return;
        px = (float) x - width / 2f;
        py = (float) y - middleY();
        float far = Mth.sqrt(px * px + py * py), most = inner() + 9f;
        if (far > most) {
            px *= most / far;
            py *= most / far;
        }
        if (far < 9f) return; // back in the middle: what was picked stays picked
        Ability to = null;
        float best = -2f;
        for (int i = 0; i < all.length; i++) {
            float same = (px * Mth.cos(angle(i)) + py * Mth.sin(angle(i)));
            if (same > best) {
                best = same;
                to = all[i];
            }
        }
        if (to != picked) sound(1.7f, 0.12f);
        picked = to;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        mouseMoved(x, y);
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 1) onClose();
        else if (button == 0) take();
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (UltraClient.KEY.matchesMouse(button)) take();
        return true;
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        if (UltraClient.KEY.matches(key, scan)) take();
        return true;
    }

    /** Takes what is picked; with nothing picked (or something not learned yet) it only closes. */
    private void take() {
        if (taken >= 0) return;
        if (picked == null || !picked.known()) {
            onClose();
            return;
        }
        taken = 0;
        sound(1.2f, 0.25f);
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()) onClose();
        else if (taken >= 0 && ++taken > 2) { // it shines for a moment first
            onClose();
            picked.use();
        }
    }

    private void sound(float pitch, float volume) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, volume));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        renderBlurredBackground(pt); // only the blur: the world stays bright
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g, mx, my, pt);
        opened = Math.min(1f, opened + minecraft.getTimer().getRealtimeDeltaTicks() / 2f);
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, width / 2f, middleY(), 0f);
        float grow = 0.88f + 0.12f * opened;
        ClientCompat.scale(g, grow, grow);
        GuiShapes.begin(g);
        var m = GuiShapes.pose(g);
        float low = 0f;
        for (int i = 0; i < all.length; i++) {
            float[] c = corners(i);
            boolean on = all[i] == picked && all[i].known();
            int fill = on ? taken >= 0 ? TAKEN : PICKED : PANEL;
            GuiShapes.quad(m, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], fill);
            if (on) edge(m, c);
            low = Math.max(low, Math.max(Math.max(c[1], c[3]), Math.max(c[5], c[7])));
        }
        pointer(m);
        GuiShapes.end();
        float px = Math.max(1, Math.round(1.2f * (float) minecraft.getWindow().getGuiScale())) / (float) minecraft.getWindow().getGuiScale(); // an icon's pixel, whole on the screen
        for (int i = 0; i < all.length; i++) {
            Ability a = all[i];
            float at = inner() + DEEP / 2f, size = a == Ability.ULTRAHAND ? Math.min(px, 1f) : px;
            ClientCompat.pushPose(g);
            ClientCompat.translate(g, Mth.cos(angle(i)) * at - a.w * size / 2f, Mth.sin(angle(i)) * at - a.h * size / 2f, 0f);
            ClientCompat.scale(g, size, size);
            if (!a.known()) g.setColor(0.45f, 0.45f, 0.45f, 1f);
            ClientCompat.blit(g, a.icon, 0, 0, a.w, a.h, 0, 0, a.w, a.h, a.w, a.h);
            g.setColor(1f, 1f, 1f, 1f);
            ClientCompat.popPose(g);
        }
        words(g, (int) low);
        ClientCompat.popPose(g);
    }

    private void words(GuiGraphics g, int low) {
        if (picked != null) {
            String name = picked.label.getString().toUpperCase(java.util.Locale.ROOT);
            ClientCompat.pushPose(g);
            ClientCompat.translate(g, 0f, low + 9f, 0f);
            ClientCompat.scale(g, 1.5f, 1.5f);
            g.drawString(font, name, -font.width(name) / 2, 0, 0xFFFFFFFF, true);
            ClientCompat.popPose(g);
        }
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, 0f, low + 28f, 0f);
        ClientCompat.scale(g, 0.75f, 0.75f);
        if (picked != null && !picked.known()) {
            g.drawCenteredString(font, Component.translatable("gui.botwclimb.ability.unknown"), 0, 0, 0xFFE0E0E0);
        } else {
            Component select = Component.translatable("gui.botwclimb.ability.select"), back = Component.translatable("gui.botwclimb.ability.back"), key = UltraClient.KEY.getTranslatedKeyMessage();
            int box = Math.max(12, font.width(key) + 6), x = -(font.width(select) + 3 + box + 20 + font.width(back) + 3 + 12) / 2;
            g.drawString(font, select, x, 0, 0xFFFFFFFF, true);
            x += font.width(select) + 3;
            g.fill(x, -2, x + box, 10, 0xFFF5F5F5);
            g.drawString(font, key, x + (box - font.width(key) + 1) / 2, 0, 0xFF1E1E1E, false);
            x += box + 20;
            g.drawString(font, back, x, 0, 0xFFFFFFFF, true);
            x += font.width(back) + 3;
            g.fill(x, -2, x + 12, 10, 0xFFF5F5F5);
            UltraHud.mouse(g, x + 3, -1, true, 0xFF000000);
        }
        ClientCompat.popPose(g);
    }

    private static void edge(org.joml.Matrix4f m, float[] c) {
        for (int k = 0; k < 4; k++) line(m, c[k * 2], c[k * 2 + 1], c[(k * 2 + 2) % 8], c[(k * 2 + 3) % 8], 0.55f, EDGE);
    }

    private static void line(org.joml.Matrix4f m, float x0, float y0, float x1, float y1, float half, int rgb) {
        float dx = x1 - x0, dy = y1 - y0, len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) return;
        dx *= half / len;
        dy *= half / len;
        GuiShapes.quad(m, x0 - dx + dy, y0 - dy - dx, x0 - dx - dy, y0 - dy + dx, x1 + dx - dy, y1 + dy + dx, x1 + dx + dy, y1 + dy - dx, rgb);
    }

    /** A yellow square: in the middle, or at the end of a line that points at what is picked. */
    private void pointer(org.joml.Matrix4f m) {
        float s = 3.2f;
        line(m, 0f, 0f, px, py, 0.6f, POINTER);
        GuiShapes.quad(m, px - s, py - s, px - s, py + s, px + s, py + s, px + s, py - s, POINTER);
    }

    /** The test client's scene: another number of sides (the abilities there are, repeated). */
    static void show(int sides, int point) {
        Minecraft mc = Minecraft.getInstance();
        Ability[] all = new Ability[sides];
        for (int i = 0; i < sides; i++) all[i] = Ability.values()[i % Ability.values().length];
        var s = new AbilityWheel(all);
        mc.setScreen(s);
        if (point >= 0) s.mouseMoved(s.width / 2f + 60 * Mth.cos(s.angle(point)), s.middleY() + 60 * Mth.sin(s.angle(point)));
    }
}
