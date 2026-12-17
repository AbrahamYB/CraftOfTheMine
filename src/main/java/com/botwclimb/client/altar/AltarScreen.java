package com.botwclimb.client.altar;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.StaminaHud;
import com.botwclimb.common.altar.AltarRules;
import com.botwclimb.common.altar.AltarValues;
import com.botwclimb.common.climb.ClimbConstants;
import com.botwclimb.network.AltarOfferPayload;
import com.botwclimb.network.AltarResultPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The stamina altar screen. Nothing physically moves: you pick items from your inventory into nine offering slots (click
 * an empty slot to open a scrolling list of what you can offer), see the total against the price, and the server takes
 * the items when you confirm. Click a filled slot to take an item back out of the offer. At the last upgrade the same
 * screen lets you take leftover credit back as an item of your choice. A second page, Ascend, teaches that ability for one
 * Echo Shard. Everything on a page is spaced the same (PAD) from the tabs down to the panel's foot; switching pages slides it.
 */
public class AltarScreen extends Screen {
    // PAD is the one gap everywhere: tabs to wheel, wheel to text, text to slots, slots to button, button to the foot
    private static final int W = 190, PAD = 12, TABS_END = 21, SLOT = 22, GAP = 2;
    private static final float WHEEL_S = 0.9f;
    private static final int WHEEL_R = Math.round(StaminaHud.RINGS[2][1] * WHEEL_S), WHEEL_Y = TABS_END + PAD + WHEEL_R;
    private static final int SUMMARY_Y = WHEEL_Y + WHEEL_R + PAD, GRID_Y = SUMMARY_Y + 28 + PAD, BUTTON_H = 18;
    private static final int H = GRID_Y + 3 * SLOT + 2 * GAP + PAD + BUTTON_H + PAD; // while upgrades are left; a finished altar needs far less
    private static final int MAXED_TEXT_Y = SUMMARY_Y, MAXED_LINE2 = MAXED_TEXT_Y + 15, CREDIT_Y = MAXED_LINE2 + 14, REFUND_Y = CREDIT_Y + 25;
    private static final int RING_R = 28, RING_Y = TABS_END + PAD + RING_R, NAME_Y = RING_Y + RING_R + PAD;
    private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "textures/gui/ascend_icon.png"),
            ICON_DIM = ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "textures/gui/ascend_icon_dim.png");
    // a darker tone than before; the vignette at the panel's edges is drawn in vignette()
    private static final int TEXT = 0xFFD2D8E0, MUTED = 0xFF7D8694, BRIGHT = 0xFFEDF1F6, GREEN = 0xFF00F25A, GREY = com.botwclimb.client.GlassUi.QUIET, AMBER = 0xFFFFD34D, DANGER = 0xFFFF6B5B;
    private static final int ROW_H = 16, ROWS = 5, PW = 170, PH = 16 + ROWS * ROW_H + 4;

    private final BlockPos pos;
    private final AltarOffer[] offer = new AltarOffer[9];
    private int pickerFor = -1;     // the offering slot the list is open for
    private long pickerOpenAt;      // when it opened, for the pop-in
    private int pickerScroll;       // where the list is heading, in rows
    private float pickerPos;        // where it is now, so scrolling glides
    private long pickerLastFrame;
    private float pickerPivotX, pickerPivotY; // the slot it grew out of
    private int refundScroll;
    private String message = "";
    private boolean ascendPage;
    private long learnedAt = -1;    // when it was learned just now, for the rings closing and the lesson that follows
    private long switchedAt = -1;   // when the page last changed, for the slide
    private float fromH;            // the panel's height then, which it grows or shrinks from
    private long resizedAt = -1;    // when the panel last began growing or shrinking (a page change, or Ascend just learned)

    /** One offering slot: which inventory slot, how many, what one is worth. */
    private record AltarOffer(int invSlot, int count, float unit, ItemStack icon) {}

    /** One row in the picker: an inventory stack that can still be offered. */
    private record Row(int invSlot, ItemStack stack, int available, float unit) {}

    public AltarScreen(BlockPos pos) {
        super(Component.translatable("gui.botwclimb.altar.title"));
        this.pos = pos;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public void onResult(AltarResultPayload r) {
        if (r.ok() && r.reason().equals("ascend")) {
            message = "";
            fromH = ascendHeight(false); // the button goes: the panel shrinks from the page as it was (learned is already set by now)
            learnedAt = net.minecraft.Util.getMillis();
            resizedAt = learnedAt + 600; // once the new words are in
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(BotwClimb.SOUND_RIDE_ARRIVE_RIDER.get(), 1f));
        } else if (r.ok()) {
            java.util.Arrays.fill(offer, null);
            pickerFor = -1;
            message = "";
        } else {
            message = Component.translatable("gui.botwclimb.altar.err." + r.reason()).getString();
        }
    }

    // ------------------------------------------------------------------ state

    private LocalPlayer me() {
        return Minecraft.getInstance().player;
    }

    private int upgrades() {
        return AltarFx.upgrades(me());
    }

    private float credit() {
        return Math.max(0f, me().getData(BotwClimb.ALTAR_CREDIT));
    }

    private boolean maxed() {
        return upgrades() >= ClimbConstants.STAMINA_MAX_UPGRADES;
    }

    private double offeredTotal() {
        double sum = 0;
        for (AltarOffer o : offer) if (o != null) sum += (double) o.count() * o.unit();
        return sum;
    }

    private int offeredFrom(int invSlot) {
        for (AltarOffer o : offer) if (o != null && o.invSlot() == invSlot) return o.count();
        return 0;
    }

    private List<Row> pickerRows() {
        List<Row> rows = new ArrayList<>();
        var items = com.botwclimb.common.Compat.items(me().getInventory());
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            float unit = AltarValues.unitValue(s);
            int available = s.getCount() - offeredFrom(i);
            if (unit > 0f && available > 0) rows.add(new Row(i, s, available, unit));
        }
        rows.sort(Comparator.<Row>comparingDouble(r -> -r.unit()).thenComparingInt(Row::invSlot));
        return rows;
    }

    // ------------------------------------------------------------------ layout

    private int left() {
        return (width - W) / 2;
    }

    /** The whole panel: while upgrades are left it holds the nine slots; when everything is bought it shrinks to what is left to show. */
    private int panelHeight() {
        return ascendPage ? ascendHeight() : staminaHeight();
    }

    private int staminaHeight() {
        if (!maxed()) return H;
        return credit() > 0.01f ? REFUND_Y + 2 * ROW_H + PAD : MAXED_LINE2 + 9 + PAD; // with leftover credit the refund list is shown too
    }

    private int ascendHeight() {
        return ascendHeight(learned());
    }

    private int ascendHeight(boolean known) {
        int end = textY() + 10 * ascendText(known).size() - 1 + PAD;
        return known ? end : end + BUTTON_H + PAD;
    }

    /** The panel as drawn: while the page changes it grows or shrinks to the new one. */
    private float shownHeight() {
        float p = resizeProgress();
        return fromH + (panelHeight() - fromH) * p;
    }

    private float resizeProgress() {
        if (resizedAt < 0) return 1f;
        float p = Mth.clamp((net.minecraft.Util.getMillis() - resizedAt) / 320f, 0f, 1f);
        return 1f - (1f - p) * (1f - p) * (1f - p);
    }

    private float switchProgress() {
        if (switchedAt < 0) return 1f;
        float p = Mth.clamp((net.minecraft.Util.getMillis() - switchedAt) / 260f, 0f, 1f);
        return 1f - (1f - p) * (1f - p) * (1f - p); // eased out
    }

    private int top() {
        return (height - Math.max(staminaHeight(), ascendHeight())) / 2; // the same for both pages, so the tabs stay put
    }

    private int slotX(int i) {
        return left() + (W - 3 * SLOT - 2 * GAP) / 2 + (i % 3) * (SLOT + GAP);
    }

    private int slotY(int i) {
        return top() + GRID_Y + (i / 3) * (SLOT + GAP);
    }

    private int buttonX() {
        return left() + 12;
    }

    private int buttonY() {
        return top() + panelHeight() - PAD - BUTTON_H;
    }

    private int buttonW() {
        return W - 24;
    }

    private boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt); // the game's own blur behind the glass
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        //? if <1.21.6
        renderBackground(g, mx, my, pt); // from 1.21.6 the game draws the background itself first (twice blurs twice, which crashes)
        int x = left(), y = top();
        float p = switchProgress();
        int ph = Math.round(shownHeight());
        com.botwclimb.client.GlassUi.panel(g, x, y, W, ph);
        int u = upgrades();
        drawTabs(g, mx, my, p);
        boolean sliding = p < 1f; // the new page slides in from the side of its tab, clipped to the panel
        if (sliding) {
            g.enableScissor(x + 1, y + TABS_END, x + W - 1, y + ph - 1);
            com.botwclimb.client.ClientCompat.pushPose(g);
            com.botwclimb.client.ClientCompat.translate(g, (ascendPage ? 1 : -1) * 24f * (1f - p), 0, 0);
        }
        if (ascendPage) drawAscend(g, mx, my);
        else drawStamina(g, mx, my, u);
        if (sliding) {
            com.botwclimb.client.ClientCompat.popPose(g);
            g.disableScissor();
        }
    }

    private void drawStamina(GuiGraphics g, int mx, int my, int u) {
        int x = left(), y = top();
        if (!maxed()) {
            String right = Component.translatable("gui.botwclimb.altar.upgrade", u + 1, ClimbConstants.STAMINA_MAX_UPGRADES).getString();
            g.drawString(font, right, x + W - 32 - font.width(right), y + 10, MUTED, false);
        }

        drawSlots(g, mx, my);
        drawSummary(g);
        drawWheel(g, u);
        if (!maxed()) drawButton(g, mx, my); // nothing left to press once everything is bought
        if (!message.isEmpty()) g.drawString(font, trim(message, W - 24), x + 12, y + SUMMARY_Y + 19, DANGER, false);
        if (pickerFor >= 0) drawPicker(g, mx, my);
        else if (maxed() && credit() > 0.01f) drawRefund(g, mx, my);
        drawSlotTooltip(g, mx, my);
    }

    // ------------------------------------------------------------------ the pages and the Ascend page

    private boolean learned() {
        return me().getData(BotwClimb.ASCEND_LEARNED);
    }

    private Component tab(int i) {
        return Component.translatable(i == 0 ? "gui.botwclimb.altar.tab.stamina" : "gui.botwclimb.altar.tab.ascend");
    }

    private int tabX(int i) {
        return left() + 12 + (i == 0 ? 0 : font.width(tab(0)) + 9);
    }

    private boolean overTab(double mx, double my, int i) {
        return over(mx, my, tabX(i) - 4, top() + 6, font.width(tab(i)) + 8, 17);
    }

    private void drawTabs(GuiGraphics g, int mx, int my, float p) {
        for (int i = 0; i < 2; i++) {
            boolean on = (i == 1) == ascendPage;
            g.drawString(font, tab(i), tabX(i), top() + 10, on ? BRIGHT : overTab(mx, my, i) ? TEXT : MUTED, false);
        }
        int to = ascendPage ? 1 : 0, from = 1 - to; // the underline glides to the page picked
        float ux = tabX(from) + (tabX(to) - tabX(from)) * p, uw = font.width(tab(from)) + (font.width(tab(to)) - font.width(tab(from))) * p;
        if (switchedAt < 0) { ux = tabX(to); uw = font.width(tab(to)); }
        g.fill(Math.round(ux), top() + 20, Math.round(ux + uw), top() + 21, GREEN);
        boolean help = overHelp(mx, my); // on both pages: the page's own lesson in the guide
        com.botwclimb.client.GlassUi.well(g, left() + W - 26, top() + 7, 14, 14, help, false);
        g.drawString(font, "?", left() + W - 21, top() + 10, help ? BRIGHT : MUTED, false);
    }

    private int textY() {
        return NAME_Y + 13;
    }

    private List<net.minecraft.util.FormattedCharSequence> ascendText() {
        return ascendText(learned());
    }

    private List<net.minecraft.util.FormattedCharSequence> ascendText(boolean known) {
        Component text = known ? Component.translatable("gui.botwclimb.altar.ascend.use", com.botwclimb.client.ClimbKeys.ASCEND.getTranslatedKeyMessage())
                : Component.translatable("gui.botwclimb.altar.ascend.about");
        return font.split(text, W - 28);
    }

    private boolean overHelp(double mx, double my) {
        return over(mx, my, left() + W - 26, top() + 7, 14, 14);
    }

    private boolean hasShard() {
        for (ItemStack s : com.botwclimb.common.Compat.items(me().getInventory())) if (s.is(com.botwclimb.common.altar.AltarServer.ASCEND_OFFERING)) return true;
        return false;
    }

    /** The Ascend icon, dim until learned; then it says how to use it. The button is grey without an Echo Shard. */
    private void drawAscend(GuiGraphics g, int mx, int my) {
        boolean known = learned(), can = !known && hasShard();
        int cx = left() + W / 2, cy = top() + RING_Y, x = left();
        float since = learnedAt < 0 ? 10f : (net.minecraft.Util.getMillis() - learnedAt) / 1000f;
        // the icon alone, filling the space (the rings are the stamina wheel's, not this page's); just learned, it pops once
        float pop = since < 0.9f ? 1f + 0.15f * (float) Math.sin(since / 0.9f * Math.PI) : 1f;
        int size = Math.round(2 * RING_R * pop);
        com.botwclimb.client.ClientCompat.blit(g, known ? ICON : ICON_DIM, cx - size / 2, cy - size / 2, size, size, 0, 0, 256, 256, 256, 256);

        // just learned: the old words lift away and fade as "Ascend learned" and how to use it rise into their place
        float out = learnedAt < 0 ? 1f : Mth.clamp((since - 0.15f) / 0.25f, 0f, 1f), in = learnedAt < 0 ? 1f : Mth.clamp((since - 0.4f) / 0.3f, 0f, 1f);
        out = out * out * (3 - 2 * out);
        in = in * in * (3 - 2 * in);
        if (known && out < 1f) words(g, cx, false, 1f - out, -6f * out); // first the old ones go
        words(g, cx, known, known ? in : 1f, known ? 6f * (1f - in) : 0f); // then the new ones come
        if (!known) {
            boolean hover = over(mx, my, buttonX(), buttonY(), buttonW(), BUTTON_H);
            com.botwclimb.client.GlassUi.button(g, buttonX(), buttonY(), buttonW(), BUTTON_H, hover, can);
            Component label = Component.translatable("gui.botwclimb.altar.ascend.button");
            int lw = font.width(label) + 14, lx = cx - lw / 2; // the words, then the shard it costs
            ItemStack shard = new ItemStack(com.botwclimb.common.altar.AltarServer.ASCEND_OFFERING);
            com.botwclimb.client.ClientCompat.pushPose(g);
            com.botwclimb.client.ClientCompat.translate(g, lx + lw - 10, buttonY() + 4, 0);
            com.botwclimb.client.ClientCompat.scale(g, 0.625f, 0.625f);
            g.renderItem(shard, 0, 0);
            com.botwclimb.client.ClientCompat.popPose(g);
            g.drawString(font, label, lx, buttonY() + 5, can ? 0xFFFFFFFF : 0xFF7F8998, false);
            if (hover && !can) g.renderTooltip(font, List.of(Component.translatable("gui.botwclimb.altar.ascend.none"),
                    Component.translatable("gui.botwclimb.altar.ascend.where").withStyle(net.minecraft.ChatFormatting.GRAY)), java.util.Optional.empty(), mx, my);
        }
        if (learnedAt >= 0 && since > 1.9f) { // just learned: the lesson, once
            learnedAt = -1;
            lesson();
        }
    }

    /** The page's name and its words, faded by {@code a} and moved down by {@code dy} pixels. */
    private void words(GuiGraphics g, int cx, boolean known, float a, float dy) {
        if (a < 0.03f) return; // the font draws a colour this see-through as solid
        com.botwclimb.client.ClientCompat.pushPose(g);
        com.botwclimb.client.ClientCompat.translate(g, 0, dy, 0);
        g.drawCenteredString(font, Component.translatable(known ? "gui.botwclimb.altar.ascend.learned" : "gui.botwclimb.altar.tab.ascend"), cx, top() + NAME_Y, fade(known ? GREEN : BRIGHT, a));
        int ly = top() + textY();
        for (var line : ascendText(known)) {
            g.drawString(font, line, cx - font.width(line) / 2, ly, fade(MUTED, a), false);
            ly += 10;
        }
        com.botwclimb.client.ClientCompat.popPose(g);
    }

    /** The lesson of the page that is open: the altar's on Stamina, the Ascend one on Ascend. */
    private void lesson() {
        Minecraft.getInstance().setScreen(new com.botwclimb.client.guide.GuideScreen(com.botwclimb.client.guide.GuideScenes.all(), ascendPage ? com.botwclimb.client.guide.GuideScenes.ASCEND_INDEX : 0, this));
    }

    /** A click on the tabs or the Ascend page; false when it is the stamina page's. */
    private boolean clickPages(double mx, double my, int button) {
        if (button == 0) for (int i = 0; i < 2; i++) if (overTab(mx, my, i)) {
            if ((i == 1) == ascendPage) return true;
            fromH = shownHeight();
            switchedAt = resizedAt = net.minecraft.Util.getMillis();
            ascendPage = i == 1;
            pickerFor = -1;
            message = "";
            return true;
        }
        if (button == 0 && overHelp(mx, my)) {
            lesson();
            return true;
        }
        if (!ascendPage) return false;
        if (button == 0 && !learned() && learnedAt < 0 && hasShard() && over(mx, my, buttonX(), buttonY(), buttonW(), BUTTON_H))
            com.botwclimb.client.ClientCompat.sendToServer(new com.botwclimb.network.AltarLearnPayload(pos));
        return true;
    }

    /** Where the Ascend page's button is (dev tooling). */
    public double[] learnButtonCentre() {
        return new double[] {buttonX() + buttonW() / 2.0, buttonY() + BUTTON_H / 2.0};
    }

    /** Where the "?" is (dev tooling). */
    public double[] helpCentre() {
        return new double[] {left() + W - 19, top() + 14};
    }

    /** Opens on the Ascend page (dev tooling). */
    public AltarScreen showAscend() {
        ascendPage = true;
        return this;
    }

    /** Darkens the panel towards its edges and corners, drawn into the panel itself (no screen effect). */
    public static void vignette(GuiGraphics g, int x, int y, int w, int h) {
        int layers = 14;
        for (int i = 0; i < layers; i++) {
            float t = 1f - (float) i / layers;
            int a = (int) (0xB0 * t * t * t);
            if (a < 2) continue;
            int c = a << 24;
            g.fill(x + i, y + i, x + w - i, y + i + 1, c);
            g.fill(x + i, y + h - i - 1, x + w - i, y + h - i, c);
            g.fill(x + i, y + i + 1, x + i + 1, y + h - i - 1, c);
            g.fill(x + w - i - 1, y + i + 1, x + w - i, y + h - i - 1, c);
        }
    }

    private void drawSlots(GuiGraphics g, int mx, int my) {
        boolean locked = maxed();
        if (locked) return; // the refund list takes this place
        for (int i = 0; i < 9; i++) {
            int sx = slotX(i), sy = slotY(i);
            AltarOffer o = offer[i];
            com.botwclimb.client.GlassUi.well(g, sx, sy, SLOT, SLOT, o != null, i == pickerFor);
            if (o != null) {
                g.renderItem(o.icon(), sx + 3, sy + 3);
                g.renderItemDecorations(font, new ItemStack(o.icon().getItem(), o.count()), sx + 3, sy + 3);
            } else if (!locked) {
                g.fill(sx + SLOT / 2 - 4, sy + SLOT / 2 - 1, sx + SLOT / 2 + 4, sy + SLOT / 2 + 1, i == pickerFor ? GREEN : GREY);
                g.fill(sx + SLOT / 2 - 1, sy + SLOT / 2 - 4, sx + SLOT / 2 + 1, sy + SLOT / 2 + 4, i == pickerFor ? GREEN : GREY);
            }
            if (locked) g.fill(sx, sy, sx + SLOT, sy + SLOT, 0x88000000);
        }
    }

    private void drawSummary(GuiGraphics g) {
        int x = left() + 12, w = W - 24, y = top() + SUMMARY_Y;
        if (maxed()) {
            int cx = left() + W / 2, top = top();
            // "2,250 Stamina capacity" on one line, both the same size and on the same baseline, the pair centred as one
            Component label = Component.translatable("gui.botwclimb.altar.capacity");
            float k = 1.25f, gap = 5f;
            float total = (font.width("2,250") + gap + font.width(label)) * k;
            com.botwclimb.client.ClientCompat.pushPose(g);
            com.botwclimb.client.ClientCompat.translate(g, cx - total / 2f, top + MAXED_TEXT_Y, 0);
            com.botwclimb.client.ClientCompat.scale(g, k, k);
            g.drawString(font, "2,250", 0, 0, BRIGHT, false);
            g.drawString(font, label, (int) (font.width("2,250") + gap), 0, MUTED, false);
            com.botwclimb.client.ClientCompat.popPose(g);
            g.drawCenteredString(font, Component.translatable("gui.botwclimb.altar.maxed"), cx, top + MAXED_LINE2, GREEN);
            if (credit() > 0.01f) g.drawCenteredString(font, Component.translatable("gui.botwclimb.altar.credit", fmt(credit())), cx, top + CREDIT_Y, MUTED);
            return;
        }
        double price = AltarRules.price(upgrades()), offered = offeredTotal(), cr = credit();
        g.drawString(font, Component.translatable("gui.botwclimb.altar.offered", fmt(offered)), x, y, BRIGHT, false);
        String pr = Component.translatable("gui.botwclimb.altar.price", fmt(price)).getString();
        g.drawString(font, pr, x + w - font.width(pr), y, MUTED, false);
        g.fill(x, y + 11, x + w, y + 15, GREY);
        float frac = (float) Mth.clamp((offered + cr) / price, 0, 1);
        g.fill(x, y + 11, x + (int) (w * frac), y + 15, GREEN);
        double need = price - cr - offered;
        if (need > 0.0001 && message.isEmpty()) g.drawString(font, Component.translatable("gui.botwclimb.altar.needed", fmt(need)), x, y + 19, MUTED, false);
        if (cr > 0.001) { // on the same line, at the right, so the slots keep their place
            String c = Component.translatable("gui.botwclimb.altar.credit_short", fmt(cr)).getString();
            g.drawString(font, c, x + w - font.width(c), y + 19, MUTED, false);
        }
    }

    private void drawWheel(GuiGraphics g, int u) {
        Minecraft mc = Minecraft.getInstance();
        float cx = left() + W / 2f, cy = top() + WHEEL_Y, s = WHEEL_S;
        Matrix4f m = com.botwclimb.client.GuiShapes.pose(g);
        StaminaHud.beginDraw(mc, g);
        float[][] radii = StaminaHud.RINGS; // the same rings as in the game
        StaminaHud.ring(m, cx, cy, radii[0][0] * s, radii[0][1] * s, 0f, 1f, GREY & 0xFFFFFF, 1f);
        StaminaHud.ring(m, cx, cy, radii[0][0] * s, radii[0][1] * s, 0f, 1f, 0x00F25A, 1f);
        for (int wheel = 0; wheel < 2; wheel++) {
            float r0 = radii[wheel + 1][0] * s, r1 = radii[wheel + 1][1] * s;
            for (int q = 0; q < 4; q++) {
                int idx = wheel * 4 + q; // the upgrade this quarter belongs to
                boolean have = u > idx, next = !maxed() && u == idx;
                int rgb = have ? 0x00F25A : next ? 0xFFD34D : 0x262B33;
                StaminaHud.ring(m, cx, cy, r0, r1, q * 0.25f + 0.004f, (q + 1) * 0.25f - 0.004f, rgb, 1f);
            }
        }
        StaminaHud.endDraw();
        if (maxed()) return; // the wheel stands alone: the capacity is written under it
        String cap = String.valueOf((int) (ClimbConstants.STAMINA_WHEEL + ClimbConstants.STAMINA_PER_UPGRADE * u));
        g.drawString(font, cap, (int) cx - 32 - font.width(cap), (int) cy - 4, MUTED, false);
        if (!maxed()) g.drawString(font, "+" + (int) ClimbConstants.STAMINA_PER_UPGRADE, (int) cx + 32, (int) cy - 4, AMBER, false);
    }

    private void drawButton(GuiGraphics g, int mx, int my) {
        int bx = buttonX(), by = buttonY(), bw = buttonW();
        boolean can = canOffer();
        boolean hover = over(mx, my, bx, by, bw, 18);
        // a deep green with white text (about 5:1), brighter on hover, instead of dark text on the bright green
        com.botwclimb.client.GlassUi.button(g, bx, by, bw, 18, hover, can);
        Component label = maxed() ? Component.translatable("gui.botwclimb.altar.maxed") : Component.translatable("gui.botwclimb.altar.button");
        g.drawCenteredString(font, label, bx + bw / 2, by + 5, can ? 0xFFFFFFFF : 0xFF7F8998);
    }

    private boolean canOffer() {
        if (maxed()) return false;
        return offeredTotal() + credit() + 0.0001 >= AltarRules.price(upgrades());
    }

    private int pickerX() {
        return left() + (W - PW) / 2;
    }

    private int pickerY() {
        return top() + GRID_Y - PH - 3; // sits just above the slots, so they stay clickable
    }

    private void drawPicker(GuiGraphics g, int mx, int my) {
        List<Row> rows = pickerRows();
        int x = pickerX(), y = pickerY(), w = PW, h = PH, ly = y + 16;
        pickerScroll = Mth.clamp(pickerScroll, 0, Math.max(0, rows.size() - ROWS));
        long now = net.minecraft.Util.getMillis();
        float diff = pickerScroll - pickerPos;
        pickerPos = Math.abs(diff) < 0.004f ? pickerScroll : pickerPos + diff * Math.min(1f, (now - pickerLastFrame) / 70f);
        pickerLastFrame = now;
        float p = Mth.clamp((now - pickerOpenAt) / 160f, 0f, 1f);
        p = 1f - (1f - p) * (1f - p) * (1f - p); // eased out: fast at first, settling
        float scale = 0.25f + 0.75f * p;
        com.botwclimb.client.ClientCompat.pushPose(g);
        com.botwclimb.client.ClientCompat.translate(g, 0, 0, 300);
        com.botwclimb.client.ClientCompat.translate(g, pickerPivotX, pickerPivotY, 0); // grows out of the slot that was clicked
        com.botwclimb.client.ClientCompat.scale(g, scale, scale);
        com.botwclimb.client.ClientCompat.translate(g, -pickerPivotX, -pickerPivotY, 0);
        g.fill(x, y, x + w, y + h, fade(0xB0000000, p)); // darker under the glass: it lies over the slots
        com.botwclimb.client.GlassUi.panel(g, x, y, w, h, p);
        boolean text = p > 0.5f;
        if (text) {
            g.drawString(font, Component.translatable("gui.botwclimb.altar.pick"), x + 8, y + 4, fade(MUTED, p), true);
        }
        if (rows.isEmpty() && text) g.drawString(font, "-", x + 8, ly + 4, MUTED, true);
        boolean clip = p >= 1f;
        if (clip) g.enableScissor(x, ly, x + w, ly + ROWS * ROW_H);
        int first = (int) Math.floor(pickerPos);
        for (int i = first; i <= first + ROWS && i < rows.size(); i++) {
            int ry = ly + Math.round((i - pickerPos) * ROW_H);
            if (!clip && (ry < ly || ry + ROW_H > ly + ROWS * ROW_H)) continue;
            Row r = rows.get(i);
            boolean hover = over(mx, my, x + 3, Math.max(ry, ly), w - 6, ROW_H) && my >= ly && my < ly + ROWS * ROW_H;
            if (hover) g.fill(x + 3, ry, x + w - 3, ry + ROW_H, fade(0x22FFFFFF, p));
            g.renderItem(r.stack(), x + 5, ry);
            if (!text) continue;
            String val = AltarValues.isGear(r.stack()) || r.available() == 1 ? fmt(r.unit()) : Component.translatable("gui.botwclimb.altar.each", fmt(r.unit())).getString();
            g.drawString(font, trim(r.stack().getHoverName().getString() + " x" + r.available(), w - 40 - font.width(val)), x + 25, ry + 4, fade(TEXT, p), true);
            g.drawString(font, val, x + w - 8 - font.width(val), ry + 4, fade(MUTED, p), true);
        }
        if (clip) g.disableScissor();
        if (rows.size() > ROWS) { // scroll bar
            int trackH = ROWS * ROW_H, barH = Math.max(10, trackH * ROWS / rows.size());
            int barY = ly + Math.round((trackH - barH) * pickerPos / (rows.size() - ROWS));
            g.fill(x + w - 3, ly, x + w - 1, ly + trackH, GREY);
            g.fill(x + w - 3, barY, x + w - 1, barY + barH, MUTED);
        }
        com.botwclimb.client.ClientCompat.popPose(g);
    }

    /** The items the credit left after the last upgrade can be taken as, best fit first. */
    private static int fade(int argb, float p) {
        return ((int) ((argb >>> 24) * p) << 24) | (argb & 0xFFFFFF);
    }

    private List<Item> refundItems() {
        List<Item> out = new ArrayList<>();
        float credit = credit();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack sample = new ItemStack(item);
            if (AltarValues.isGear(sample)) continue;
            float unit = AltarValues.looseValue(item);
            if (unit > 0f && AltarRules.refundCount(credit, unit) >= 1) out.add(item);
        }
        out.sort(Comparator.comparingDouble(i -> -AltarValues.looseValue(i)));
        return out;
    }

    private void drawRefund(GuiGraphics g, int mx, int my) {
        List<Item> items = refundItems();
        int x = left() + 12, y = top() + REFUND_Y, w = W - 24;
        g.drawString(font, Component.translatable("gui.botwclimb.altar.refund_title"), x, y - 11, MUTED, false);
        refundScroll = Mth.clamp(refundScroll, 0, Math.max(0, items.size() - 2));
        for (int i = 0; i < 2 && refundScroll + i < items.size(); i++) {
            Item item = items.get(refundScroll + i);
            int count = AltarRules.refundCount(credit(), AltarValues.looseValue(item));
            int ry = y + i * ROW_H;
            if (over(mx, my, x, ry, w, ROW_H)) g.fill(x, ry, x + w, ry + ROW_H, 0x22FFFFFF);
            g.renderItem(new ItemStack(item), x + 2, ry + 1);
            g.drawString(font, trim(new ItemStack(item).getHoverName().getString() + " x" + count, w - 28), x + 24, ry + 5, TEXT, false);
        }
    }

    private void drawSlotTooltip(GuiGraphics g, int mx, int my) {
        if (pickerFor >= 0) return;
        for (int i = 0; i < 9; i++) {
            AltarOffer o = offer[i];
            if (o != null && over(mx, my, slotX(i), slotY(i), SLOT, SLOT)) {
                g.renderTooltip(font, List.of(o.icon().getHoverName(),
                        Component.translatable("gui.botwclimb.altar.points", fmt(o.count() * o.unit())),
                        Component.translatable("gui.botwclimb.altar.take_back").withStyle(net.minecraft.ChatFormatting.GRAY)), java.util.Optional.empty(), mx, my);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ input

    //? if >=1.21.9 {
    /*@Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        return mouseClicked(event.x(), event.y(), event.button());
    }
    *///?}

    //? if <1.21.9
    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (pickerFor >= 0) {
            List<Row> rows = pickerRows();
            int x = pickerX(), y = pickerY(), w = PW, h = PH, ly = y + 16;
            if (over(mx, my, x, y, w, h)) {
                if (button != 0) return true;
                int i = (int) Math.floor((my - ly) / ROW_H + pickerPos);
                if (my >= ly && my < ly + ROWS * ROW_H && i >= 0 && i < rows.size()) {
                    Row r = rows.get(i);
                    boolean whole = com.botwclimb.client.ClientCompat.shiftDown() || AltarValues.isGear(r.stack());
                    int add = whole ? r.available() : 1; // click: one more; shift-click: the whole stack
                    AltarOffer cur = offer[pickerFor];
                    int count = cur != null && cur.invSlot() == r.invSlot() ? cur.count() + add : add;
                    offer[pickerFor] = new AltarOffer(r.invSlot(), count, r.unit(), r.stack().copyWithCount(1));
                    message = "";
                    pickerFor = -1; // always closes once the item is in its box
                }
                return true;
            }
            pickerFor = -1; // clicked outside: close the list (and treat the click normally below)
        }
        if (clickPages(mx, my, button)) return true;
        if (maxed() && credit() > 0.01f && pickerFor < 0) {
            List<Item> items = refundItems();
            int x = left() + 12, y = top() + REFUND_Y, w = W - 24;
            for (int i = 0; i < 2 && refundScroll + i < items.size(); i++) {
                if (over(mx, my, x, y + i * ROW_H, w, ROW_H)) {
                    com.botwclimb.client.ClientCompat.sendToServer(new AltarOfferPayload(pos, List.of(), BuiltInRegistries.ITEM.getKey(items.get(refundScroll + i))));
                    return true;
                }
            }
        }
        for (int i = 0; i < 9; i++) {
            if (over(mx, my, slotX(i), slotY(i), SLOT, SLOT)) {
                if (maxed()) return true;
                if (button == 1) { // right-click: take one back out
                    AltarOffer o = offer[i];
                    if (o != null) offer[i] = o.count() <= 1 ? null : new AltarOffer(o.invSlot(), o.count() - 1, o.unit(), o.icon());
                    return true;
                }
                if (button == 0) { // left-click: open the list to add to this slot
                    pickerFor = i;
                    pickerScroll = 0;
                    pickerPos = 0f;
                    pickerOpenAt = pickerLastFrame = net.minecraft.Util.getMillis();
                    pickerPivotX = slotX(i) + SLOT / 2f;
                    pickerPivotY = slotY(i) + SLOT / 2f;
                }
                return true;
            }
        }
        if (canOffer() && over(mx, my, buttonX(), buttonY(), buttonW(), 18)) {
            List<AltarOfferPayload.Entry> entries = new ArrayList<>();
            for (AltarOffer o : offer) if (o != null) entries.add(new AltarOfferPayload.Entry(o.invSlot(), o.count()));
            com.botwclimb.client.ClientCompat.sendToServer(new AltarOfferPayload(pos, entries, AltarOfferPayload.NO_REFUND));
            return true;
        }
        //? if >=1.21.9 {
        /*return super.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(mx, my, new net.minecraft.client.input.MouseButtonInfo(button, 0)), false);
        *///?} else {
        return super.mouseClicked(mx, my, button);
        //?}
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = (int) -Math.signum(sy);
        if (ascendPage) return true;
        if (pickerFor >= 0) {
            pickerScroll += d;
            return true;
        }
        if (maxed()) {
            refundScroll += d;
            return true;
        }
        for (int i = 0; i < 9; i++) { // over a filled slot: scroll up offers one more of it, down one fewer (none left empties the slot)
            AltarOffer o = offer[i];
            if (o == null || !over(mx, my, slotX(i), slotY(i), SLOT, SLOT)) continue;
            var items = com.botwclimb.common.Compat.items(me().getInventory());
            ItemStack have = o.invSlot() < items.size() ? items.get(o.invSlot()) : ItemStack.EMPTY;
            int max = have.getItem() == o.icon().getItem() ? have.getCount() : 0;
            int count = Mth.clamp(o.count() - d, 0, max); // d is -1 when scrolling up
            offer[i] = count < 1 ? null : new AltarOffer(o.invSlot(), count, o.unit(), o.icon());
            message = "";
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    // ------------------------------------------------------------------ small helpers

    private String trim(String s, int maxWidth) {
        if (font.width(s) <= maxWidth) return s;
        while (s.length() > 1 && font.width(s + "...") > maxWidth) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, v < 10 && Math.abs(v - Math.round(v)) > 0.001 ? "%.2f" : "%.1f", v);
    }
}
