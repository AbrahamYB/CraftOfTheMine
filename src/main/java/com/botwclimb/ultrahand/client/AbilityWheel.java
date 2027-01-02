package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.AscendClient;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.client.GuiShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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

    /** What was taken, and in how many ticks it begins: the choice is gone sooner than the ability is there. */
    private static Ability next;
    private static int nextIn;

    static void tick(Minecraft mc) {
        if (next != null && --nextIn <= 0) {
            Ability now = next;
            next = null;
            now.use();
        }
        boolean pressed = false;
        while (UltraClient.KEY.consumeClick()) pressed = true;
        if (pressed && mc.screen == null) {
            UltraSounds.ui("opened", 0.2f);
            boolean held = UltraClient.KEY.isDown(); // asked before: a screen lets go of every key
            AbilityWheel wheel = new AbilityWheel(Ability.values());
            mc.setScreen(wheel);
            if (!held) wheel.take(); // a tap shorter than a tick: its release has already been
        }
    }

    // ------------------------------------------------------------------------------------------------ the screen

    // Every length here is a pixel of the original at 1080 lines, measured in it, whatever the screen and the GUI scale are.
    private static final int PANEL = 0xB8000000, RIM = 0x21FFFFFF, CURRENT = 0xD90A4A66, PICKED = 0xFF00C5FF, TAKEN = 0xFFC2E5EB, EDGE = 0xFFFDDC3C, EDGE_PALE = 0xFFFDFC91, CREAM = 0xFFFFFFF0;
    /** Nearer to the middle than this the pointer rests. */
    private static final float REST = 36f;
    private static final float IN = 110f, OUT = 246f, GAP = 6.3f, ICON = 181f, REACH = 162f;

    /** What was used last: the choice opens on it, so letting go at once is it again, and nothing is heard until another one is pointed at. */
    private static Ability last = Ability.ULTRAHAND;

    private final Ability[] all;
    private Ability picked;
    private float px, py; // the pointer, from the middle
    private double lastX = Double.NaN, lastY;
    private final long opened = net.minecraft.Util.getMillis();
    private long takenAt, pickedAt = opened;
    private int taken = -1;

    AbilityWheel(Ability[] all) {
        super(Component.translatable("gui.botwclimb.ability"));
        this.all = all;
        picked = last;
    }

    @Override
    protected void init() {
        GLFW.glfwSetInputMode(ClientCompat.windowHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED); // the yellow pointer stands for it; held like this it never runs into the edge of the window
        lastX = Double.NaN;
    }

    @Override
    public void removed() {
        GLFW.glfwSetInputMode(ClientCompat.windowHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Pixels of the original to one of the GUI's. From the window itself: the GUI's own size is rounded up when the window does not divide by its scale. */
    private float unit() {
        return minecraft.getWindow().getHeight() / (float) minecraft.getWindow().getGuiScale() / 1080f;
    }

    /** The middle of the window: that of the wheel, and where the pointer starts. */
    private float middleX() {
        return minecraft.getWindow().getWidth() / (float) minecraft.getWindow().getGuiScale() / 2f;
    }

    private float middleY() {
        return minecraft.getWindow().getHeight() / (float) minecraft.getWindow().getGuiScale() / 2f;
    }

    /** How far from the middle the panels begin: three or four straight sides would sit too far out where eight short ones do. */
    private float inner() {
        return all.length == 3 ? 76f : all.length == 4 ? 96f : IN;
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

    /**
     * The line round a panel, so far outside its edge on the side of the middle, on the far side and on the two flanks: first along the inside,
     * then back along the outside. Two panels (and five or more) are pieces of a ring, three and four have straight sides.
     */
    private float[] outline(int i, float near, float far, float by) {
        boolean ring = all.length <= 2 || all.length > 4;
        float a = angle(i), half = Mth.PI / (all.length <= 2 ? 8 : all.length), in = inner() - near, out = inner() + OUT - IN + far, gap = GAP - by;
        int n = ring ? 12 : 1;
        float[] p = new float[4 * (n + 1)];
        for (int k = 0; k <= n; k++) {
            float t = 2f * k / n - 1f;
            for (int side = 0; side < 2; side++) {
                float r = side == 0 ? in : out - (far > 8f && ring && (k == 0 || k == n) ? 4f : 0f), x, y; // the picked one's corners are round
                if (ring) {
                    float w = t * (half - (float) Math.asin(gap / r));
                    x = r * Mth.cos(w);
                    y = r * Mth.sin(w);
                } else {
                    x = r;
                    y = t * (r * (float) Math.tan(half) - gap / Mth.cos(half));
                }
                int at = side == 0 ? k * 2 : p.length - 2 - k * 2;
                p[at] = x * Mth.cos(a) - y * Mth.sin(a);
                p[at + 1] = x * Mth.sin(a) + y * Mth.cos(a);
            }
        }
        return p;
    }

    /** Only how far the mouse has moved counts: where the system lets the cursor out when a screen opens is not always the middle. */
    @Override
    public void mouseMoved(double x, double y) {
        if (!Double.isNaN(lastX)) point(px + (float) (x - lastX) / unit(), py + (float) (y - lastY) / unit());
        lastX = x;
        lastY = y;
    }

    /** Puts the pointer so far from the middle. */
    void point(float x, float y) {
        if (taken >= 0) return;
        px = x;
        py = y;
        float far = Mth.sqrt(px * px + py * py), most = inner() + REACH - IN;
        if (far > most) {
            px *= most / far;
            py *= most / far;
        }
        if (far < REST) return; // back in the middle: what was picked stays picked
        Ability to = null;
        float best = -2f;
        for (int i = 0; i < all.length; i++) {
            float same = (px * Mth.cos(angle(i)) + py * Mth.sin(angle(i)));
            if (same > best) {
                best = same;
                to = all[i];
            }
        }
        if (to != picked) {
            UltraSounds.ui("hover", 0.3f);
            pickedAt = net.minecraft.Util.getMillis();
        }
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
        last = picked;
        takenAt = net.minecraft.Util.getMillis();
        UltraSounds.ui("choose", 0.5f);
    }

    @Override
    public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()) onClose();
        else if (taken >= 0 && ++taken > 1) { // it shines for a moment first
            onClose();
            next = picked;
            nextIn = 3;
        }
    }

    /** Only a light blur, which comes on in an eighth of a second: the world stays as bright as it was. */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        var how = minecraft.options.menuBackgroundBlurriness();
        int theirs = how.get(), ours = Math.min(theirs, Mth.clamp(Math.round(BLUR * minecraft.getWindow().getHeight() / 1080f * Math.min(1f, 0.4f + 0.6f * (net.minecraft.Util.getMillis() - opened) / 130f)), 1, 10));
        if (theirs < 1) return;
        how.set(ours);
        renderBlurredBackground(pt);
        how.set(theirs);
    }

    private static final float BLUR = 2f;

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g, mx, my, pt);
        long now = net.minecraft.Util.getMillis();
        float beat = 0.5f + 0.5f * Mth.cos((now - pickedAt) * Mth.TWO_PI / 1333f); // pale as it is picked
        int edge = net.minecraft.util.FastColor.ARGB32.lerp(beat, EDGE, EDGE_PALE);
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, middleX(), middleY(), 0f);
        ClientCompat.scale(g, unit(), unit());
        float low = 0f;
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < all.length; i++) { // the picked one over the others
            boolean on = all[i] == picked && all[i].known();
            if (on != (pass == 1)) continue;
            float[] whole = outline(i, 0f, 0f, 0f);
            for (int k = 1; k < whole.length; k += 2) low = Math.max(low, whole[k]);
            if (!on) {
                fill(whole, all[i] == last && all[i].known() && all.length > 1 ? CURRENT : PANEL);
                band(outline(i, -2.5f, -2.5f, -2.5f), outline(i, -4.5f, -4.5f, -4.5f), RIM, RIM);
                soft(whole, outline(i, 0.8f, 0.8f, 0.8f), PANEL);
                continue;
            }
            int blue = taken < 0 ? PICKED : net.minecraft.util.FastColor.ARGB32.lerp(Mth.clamp((now - takenAt) / 130f, 0f, 1f), TAKEN, PICKED);
            float[] in = outline(i, -8f, 6f, -2.5f), out = outline(i, 0f, 15f, 6.5f);
            band(out, outline(i, 11f, 26f, 17f), edge & 0xFFFFFF | 0x60000000, edge & 0xFFFFFF); // it glows
            fill(in, blue);
            band(in, outline(i, -16f, -2f, -10f), edge & 0xFFFFFF | 0x60000000, edge & 0xFFFFFF);
            band(in, out, edge, edge);
            soft(out, outline(i, 0.8f, 15.8f, 7.3f), edge);
        }
        draw(g);
        ClientCompat.popPose(g);

        // the icons and the words, on whole pixels of the screen
        float gui = (float) minecraft.getWindow().getGuiScale(), k = minecraft.getWindow().getHeight() / 1080f;
        int mid = Math.round(minecraft.getWindow().getHeight() / 2f), centre = Math.round(minecraft.getWindow().getWidth() / 2f), dot = Math.max(1, Math.round(4f * k));
        ClientCompat.pushPose(g);
        ClientCompat.scale(g, 1f / gui, 1f / gui);
        for (int i = 0; i < all.length; i++) {
            Ability a = all[i];
            float at = (inner() + ICON - IN) * k;
            ClientCompat.pushPose(g);
            ClientCompat.translate(g, Math.round(centre + Mth.cos(angle(i)) * at - a.w * dot / 2f), Math.round(mid + Mth.sin(angle(i)) * at - a.h * dot / 2f), 0f);
            ClientCompat.scale(g, dot, dot);
            if (!a.known()) g.setColor(0.45f, 0.45f, 0.45f, 1f);
            ClientCompat.blit(g, a.icon, 0, 0, a.w, a.h, 0, 0, a.w, a.h, a.w, a.h);
            g.setColor(1f, 1f, 1f, 1f);
            ClientCompat.popPose(g);
        }
        words(g, centre, mid + Math.round((low + 42f) * k), k);
        ClientCompat.popPose(g);
        g.flush();
        ClientCompat.pushPose(g);
        ClientCompat.translate(g, middleX(), middleY(), 0f);
        ClientCompat.scale(g, unit(), unit());
        pointer(edge);
        draw(g);
        ClientCompat.popPose(g);
    }

    private static void draw(GuiGraphics g) {
        GuiShapes.begin(g);
        GuiShapes.quads(GuiShapes.pose(g), QUADS, COLOURS);
        GuiShapes.end();
        QUADS.clear();
        COLOURS.clear();
    }

    /** The name, and under it the two controls. */
    private void words(GuiGraphics g, int x, int y, float k) {
        if (picked != null) {
            int big = UltraHud.text(26f);
            UltraHud.say(g, picked.label, x - UltraHud.wide(picked.label, big) / 2, y, big, CREAM, true);
        }
        y += Math.round(69f * k);
        int small = UltraHud.text(17f);
        if (picked != null && !picked.known()) {
            Component how = Component.translatable("gui.botwclimb.ability.unknown");
            UltraHud.say(g, how, x - UltraHud.wide(how, small) / 2, y, small, CREAM, true);
            return;
        }
        Component select = Component.translatable("gui.botwclimb.ability.select"), back = Component.translatable("gui.botwclimb.ability.back"), key = UltraClient.KEY.getTranslatedKeyMessage();
        int gap = Math.round(10f * k), apart = Math.round(72f * k), a = UltraHud.wide(select, small), b = UltraHud.wide(back, small), c = UltraHud.keyWide(UltraClient.KEY), d = UltraHud.keyWide(null);
        x -= (a + b + c + d + 2 * gap + apart) / 2;
        UltraHud.say(g, select, x, y, small, CREAM, true);
        x += a + gap;
        UltraHud.key(g, UltraClient.KEY, x, y);
        x += c + apart;
        UltraHud.say(g, back, x, y, small, CREAM, true);
        UltraHud.button(g, x + b + gap + d / 2f, y, 14.3f * k, Math.max(1, Math.round(2f * k)), true, 0xFF000000);
    }

    private static final java.util.List<float[]> QUADS = new java.util.ArrayList<>();
    private static final java.util.List<int[]> COLOURS = new java.util.ArrayList<>();

    private static void quad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int c0, int c1, int c2, int c3) {
        QUADS.add(new float[] {x0, y0, x1, y1, x2, y2, x3, y3});
        COLOURS.add(new int[] {c0, c1, c2, c3});
    }

    private static void fill(float[] p, int rgb) {
        int n = p.length;
        for (int k = 0; k + 3 < n / 2; k += 2) quad(p[k], p[k + 1], p[k + 2], p[k + 3], p[n - 4 - k], p[n - 3 - k], p[n - 2 - k], p[n - 1 - k], rgb, rgb, rgb, rgb);
    }

    /** Between two lines round, from one colour to the other. */
    private static void band(float[] a, float[] b, int ca, int cb) {
        int n = a.length;
        for (int k = 0; k < n; k += 2) quad(a[k], a[k + 1], a[(k + 2) % n], a[(k + 3) % n], b[(k + 2) % n], b[(k + 3) % n], b[k], b[k + 1], ca, ca, cb, cb);
    }

    /** A smooth edge. */
    private static void soft(float[] a, float[] b, int rgb) {
        band(a, b, rgb, rgb & 0xFFFFFF);
    }

    private static void line(float x0, float y0, float x1, float y1, float half, int rgb) {
        float dx = x1 - x0, dy = y1 - y0, len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) return;
        dx *= half / len;
        dy *= half / len;
        quad(x0 + dy, y0 - dx, x0 - dy, y0 + dx, x1 - dy, y1 + dx, x1 + dy, y1 - dx, rgb, rgb, rgb, rgb);
        float e = 0.8f / half;
        for (int s = -1; s <= 1; s += 2)
            quad(x0 + s * dy, y0 - s * dx, x1 + s * dy, y1 - s * dx, x1 + s * dy * (1 + e), y1 - s * dx * (1 + e), x0 + s * dy * (1 + e), y0 - s * dx * (1 + e), rgb, rgb, rgb & 0xFFFFFF, rgb & 0xFFFFFF);
    }

    /** At rest a dot in a ring; pushed toward something an arrow head on a line from the middle. */
    private void pointer(int rgb) {
        float far = Mth.sqrt(px * px + py * py);
        if (far < REST) {
            float[] hole = round(px, py, 8f), in = round(px, py, 10f), out = round(px, py, 13.6f);
            band(hole, in, 0x90201800, 0x90201800);
            band(round(px, py, 0.01f), hole, rgb, rgb);
            band(in, out, rgb, rgb);
            soft(out, round(px, py, 14.4f), rgb);
            return;
        }
        float x = px / far, y = py / far, tip = far + 18f, base = far - 10f;
        line(0f, 0f, x * (base - 6f), y * (base - 6f), 0.9f, rgb);
        float[] whole = head(x, y, tip, base, 18f), hole = head(x, y, tip - 8.5f, base + 4f, 11f), core = head(x, y, tip - 12.5f, base + 6.5f, 7f);
        band(whole, hole, rgb, rgb);
        soft(whole, head(x, y, tip + 1.6f, base - 0.8f, 19.2f), rgb);
        band(hole, core, 0x90201800, 0x90201800);
        quad(core[0], core[1], core[2], core[3], core[4], core[5], core[4], core[5], rgb, rgb, rgb, rgb);
    }

    private static float[] head(float x, float y, float tip, float base, float half) {
        return new float[] {x * tip, y * tip, x * base - y * half, y * base + x * half, x * base + y * half, y * base - x * half};
    }

    private static float[] round(float x, float y, float r) {
        float[] p = new float[64];
        for (int k = 0; k < 32; k++) {
            p[k * 2] = x + r * Mth.cos(k * Mth.TWO_PI / 32);
            p[k * 2 + 1] = y + r * Mth.sin(k * Mth.TWO_PI / 32);
        }
        return p;
    }

    /** For the test client: where the pointer is. */
    String where() {
        return px + " " + py + " " + picked;
    }

    /** The test client's scene: another number of sides (the abilities there are, repeated). */
    static void show(int sides, int point) {
        Minecraft mc = Minecraft.getInstance();
        Ability[] all = new Ability[sides];
        for (int i = 0; i < sides; i++) all[i] = Ability.values()[i % Ability.values().length];
        var s = new AbilityWheel(all);
        mc.setScreen(s);
        if (point >= 0) s.point(999f * Mth.cos(s.angle(point)), 999f * Mth.sin(s.angle(point)));
    }
}
