package dev.overlaydeck.ui;

import dev.overlaydeck.Deck;
import dev.overlaydeck.OverlayDeckClient;
import dev.overlaydeck.media.FilePicker;
import dev.overlaydeck.media.Media;
import dev.overlaydeck.media.VideoMedia;
import dev.overlaydeck.model.Overlay;
import dev.overlaydeck.render.Geo;
import dev.overlaydeck.render.OverlayRenderer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

/**
 * The Overlay Deck UI. Written in "immediate mode": every frame the widgets are drawn AND registered as
 * hit rectangles; mouse events look those rectangles up. This keeps the code compact and animation-friendly.
 * The overlays themselves are drawn by the HUD layer (OverlayRenderer); this screen only adds outlines/handles.
 */
public class DeckScreen extends Screen {
    private static final int TXT = 0xE6E8EE, DIM = 0x8A91A3, PANEL = 0x14161C, BTN = 0x2A2E38, BTN_HOT = 0x3C4254;
    private static final int[] PALETTE = {0xFFFFFF, 0x000000, 0xFF5555, 0xFFAA33, 0xFFEE55, 0x55EE77, 0x44CCFF, 0x6677FF, 0xCC66FF, 0xFF66AA};
    private static final int SIDEBAR_W = 156;
    private static final int[][] HANDLES = {{-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};

    private record Hit(int x, int y, int w, int h, int clipY1, int clipY2, String key, Runnable click, Consumer<Float> drag, boolean silent) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && my >= clipY1 && my < clipY2;
        }
    }

    private enum Mode { NONE, MOVE, RESIZE }

    private static String lastField = "";

    private final Deck deck = Deck.I;
    private EditBox field;

    // animation
    private long lastNanos = System.nanoTime();
    private float dt, anim, panelAnim = 1f, ga = 1f;
    private boolean closing, panelVisible = true;

    // layout
    private int px, py, pw, ph;

    // state
    private Overlay selected;
    private float propScroll, listScroll;
    private int propContentH, listContentH;
    private boolean shiftDown;
    private long deleteArmedAt;
    private int accent;
    private double curMx, curMy;

    // widgets
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, Float> hov = new HashMap<>();
    private Hit activeDrag;
    private String pressedKey, tip;
    private int clipY1 = Integer.MIN_VALUE, clipY2 = Integer.MAX_VALUE;
    private GuiGraphics G;

    // seek bar (applied on release so we do not spam the decoder while dragging)
    private double pendingSeek = -1;
    private VideoMedia seekTarget;

    // on-screen interaction
    private Mode mode = Mode.NONE;
    private int rhx, rhy;
    private float sCx, sCy, sW, sH, grabDx, grabDy;
    private final List<Float> guideX = new ArrayList<>(), guideY = new ArrayList<>();

    public DeckScreen() {
        super(Component.literal("Overlay Deck"));
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void init() {
        pw = Math.min(width - 16, 640);
        ph = Math.min(height - 16, 380);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        int fieldW = pw - 8 - 8 - 62 - 6 - 96 - 6;
        field = new EditBox(font, px + 8, py + 33, fieldW, 18, Component.literal("Path or URL"));
        field.setMaxLength(2048);
        field.setHint(Component.literal("File path or http(s) URL..."));
        field.setValue(lastField);
        addRenderableWidget(field);
        for (Overlay o : deck.cfg.overlays) deck.ensureLoaded(o);
        if (selected == null || !deck.cfg.overlays.contains(selected))
            selected = deck.cfg.overlays.isEmpty() ? null : deck.cfg.overlays.get(deck.cfg.overlays.size() - 1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No vanilla blur/dim: we want to see the overlays clearly while arranging them. */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {}

    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        lastField = field == null ? "" : field.getValue();
        deck.save();
    }

    @Override
    public void removed() {
        deck.dragging = false;
        deck.save();
        super.removed();
    }

    // ------------------------------------------------------------------ small drawing helpers

    private int c(int rgb, float a) {
        return ((int) (Anim.clamp01(a * ga) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    private void rr(int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            G.fill(x, y, x + w, y + h, color);
            return;
        }
        G.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = r - (int) Math.floor(Math.sqrt(r * r - dy * dy));
            G.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            G.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    private void txt(String s, int x, int y, int rgb, float a) {
        if (a * ga < 0.06f) return; // the font renderer treats near-zero alpha as opaque
        G.drawString(font, s, x, y, c(rgb, a));
    }

    private void txtRight(String s, int xRight, int y, int rgb, float a) {
        txt(s, xRight - font.width(s), y, rgb, a);
    }

    private void txtCenter(String s, int cx, int y, int rgb, float a) {
        txt(s, cx - font.width(s) / 2, y, rgb, a);
    }

    private float anim(String key, float target) {
        float v = Anim.approach(hov.getOrDefault(key, 0f), target, dt * 16f);
        hov.put(key, v);
        return v;
    }

    private boolean hover(int x, int y, int w, int h) {
        return curMx >= x && curMx < x + w && curMy >= y && curMy < y + h && curMy >= clipY1 && curMy < clipY2 && anim > 0.9f;
    }

    private void addHit(int x, int y, int w, int h, String key, Runnable click, Consumer<Float> drag, boolean silent) {
        hits.add(new Hit(x, y, w, h, clipY1, clipY2, key, click, drag, silent));
    }

    private void sound() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    // ------------------------------------------------------------------ widgets

    private void button(String key, String label, int x, int y, int w, int h, String tooltip, int base, int hot, int textRgb, Runnable click) {
        boolean hv = hover(x, y, w, h);
        float hh = anim(key, hv ? 1f : 0f);
        boolean pr = key.equals(pressedKey) && hv;
        int color = Anim.lerpRgb(base, hot, hh);
        if (pr) color = Anim.lerpRgb(color, 0x000000, 0.25f);
        rr(x, y + (pr ? 1 : 0), w, h, 5, c(color, 0.95f));
        txtCenter(label, x + w / 2, y + (h - 8) / 2 + (pr ? 1 : 0), textRgb, 1f);
        addHit(x, y, w, h, key, click, null, false);
        if (hv && tooltip != null) tip = tooltip;
    }

    private void button(String key, String label, int x, int y, int w, int h, String tooltip, Runnable click) {
        button(key, label, x, y, w, h, tooltip, BTN, BTN_HOT, TXT, click);
    }

    /** A toggle button: accent coloured while on. */
    private void chip(String key, String label, int x, int y, int w, boolean on, String tooltip, Runnable click) {
        int acc = accent & 0xFFFFFF;
        button(key, label, x, y, w, 16, tooltip, on ? Anim.lerpRgb(acc, 0x000000, 0.35f) : BTN, on ? acc : BTN_HOT, on ? 0xFFFFFF : TXT, click);
    }

    private void slider(String key, String label, int x, int y, int w, float val, float min, float max, String fmt, String tooltip, Consumer<Float> set) {
        boolean hv = hover(x, y, w, 22);
        boolean act = activeDrag != null && key.equals(activeDrag.key());
        txt(label, x, y, DIM, 1f);
        txtRight(String.format(Locale.ROOT, fmt, val), x + w, y, TXT, 1f);
        int ty = y + 13;
        rr(x, ty, w, 4, 2, c(BTN, 1f));
        int fw = (int) (w * Anim.clamp01((val - min) / (max - min)));
        rr(x, ty, Math.max(fw, 2), 4, 2, c(accent, 1f));
        float k = anim(key, hv || act ? 1f : 0f);
        int kr = 3 + Math.round(k * 2);
        rr(x + fw - kr, ty + 2 - kr, kr * 2, kr * 2, kr, c(0xFFFFFF, 1f));
        addHit(x, y + 8, w, 14, key, () -> {}, m -> set.accept(min + (max - min) * Anim.clamp01((m - x) / (float) w)), true);
        if (hv && tooltip != null) tip = tooltip;
    }

    private void swatches(String key, int x, int y, int selectedRgb, boolean enabled, Consumer<Integer> set) {
        for (int i = 0; i < PALETTE.length; i++) {
            int sx = x + i * 16, col = PALETTE[i];
            boolean sel = enabled && (col & 0xFFFFFF) == (selectedRgb & 0xFFFFFF);
            boolean hv = hover(sx, y, 13, 13);
            float hh = anim(key + i, hv ? 1f : 0f);
            if (sel) rr(sx - 2, y - 2, 17, 17, 4, c(0xFFFFFF, 1f));
            rr(sx - (int) hh, y - (int) hh, 13 + 2 * (int) hh, 13 + 2 * (int) hh, 3, c(col, enabled ? 1f : 0.4f));
            if (enabled) addHit(sx, y, 13, 13, key + i, () -> set.accept(col), null, false);
            if (hv) tip = "Pick colour";
        }
    }

    private int section(String title, int x, int y, int w) {
        txt(title, x, y + 2, accent & 0xFFFFFF, 1f);
        G.fill(x + font.width(title) + 6, y + 6, x + w, y + 7, c(0xFFFFFF, 0.08f));
        return y + 16;
    }

    // ------------------------------------------------------------------ render

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        this.G = g;
        long now = System.nanoTime();
        dt = Math.min(0.05f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        curMx = mx;
        curMy = my;
        anim = Anim.approach(anim, closing ? 0f : 1f, dt * 13f);
        if (closing && anim <= 0.01f) {
            minecraft.setScreen(null);
            return;
        }
        panelAnim = Anim.approach(panelAnim, panelVisible ? 1f : 0f, dt * 12f);
        accent = 0xFF000000 | Anim.hsv(deck.cfg.accentHue, 0.62f, 1f);
        hits.clear();
        tip = null;
        if (deck.lastAdded != null) {
            selected = deck.lastAdded;
            deck.lastAdded = null;
        }
        float e = Anim.easeOutCubic(anim);

        ga = e;
        drawChrome(mx, my);

        float pa = e * panelAnim;
        boolean showField = panelVisible && anim > 0.9f && panelAnim > 0.9f;
        field.visible = showField;
        field.active = showField;
        if (pa > 0.02f) {
            ga = pa;
            int slide = Math.round((1f - e) * 10f);
            g.pose().pushMatrix();
            g.pose().translate(0, slide);
            drawPanel();
            g.pose().popMatrix();
        }
        ga = e;
        if (!panelVisible) {
            String l = "Show panel (Tab)";
            int w = font.width(l) + 16;
            button("pill", l, (width - w) / 2, 6, w, 16, "Bring the Overlay Deck panel back", () -> panelVisible = true);
        }
        super.render(g, mx, my, pt); // draws the text field

        ga = e;
        drawToasts();
        if (tip != null && anim > 0.9f) drawTooltip(mx, my);
    }

    private void drawPanel() {
        for (int i = 1; i <= 5; i++) rr(px - i, py - i + 3, pw + 2 * i, ph + 2 * i, 8 + i, c(0x000000, 0.075f));
        rr(px, py, pw, ph, 8, c(PANEL, 0.90f));
        G.fill(px + 8, py, px + pw - 8, py + 1, c(accent, 0.9f));

        // header
        txt("Overlay Deck", px + 10, py + 9, accent & 0xFFFFFF, 1f);
        txt("Tab: hide panel   Esc: close", px + 92, py + 9, DIM, 0.8f);
        slider("accent", "Accent", px + pw - 156, py + 3, 100, deck.cfg.accentHue * 100f, 0f, 100f, "%.0f", "Change the accent colour of the UI", v -> {
            deck.cfg.accentHue = v / 100f;
            deck.markDirty();
        });
        button("close", "X", px + pw - 26, py + 5, 18, 16, "Close (Esc or the Overlay Deck key)", this::onClose);

        // toolbar
        int bx = px + 8 + (pw - 8 - 8 - 62 - 6 - 96 - 6) + 6;
        button("browse", "Browse", bx, py + 33, 62, 18, "Open a native file picker (PNG, JPG, GIF, WEBP, MP4)", () -> browse(null));
        button("add", "Add media", bx + 68, py + 32, 96, 20, "Add the path/URL typed on the left, or open the file picker if it is empty. You can also drag and drop files onto this window.",
                accent & 0xFFFFFF, Anim.lerpRgb(accent & 0xFFFFFF, 0xFFFFFF, 0.25f), 0x101216, this::addFromField);

        int by = py + 58, bh = ph - 58 - 22;
        drawSidebar(px + 8, by, SIDEBAR_W, bh);
        G.fill(px + 8 + SIDEBAR_W + 4, by, px + 8 + SIDEBAR_W + 5, by + bh, c(0xFFFFFF, 0.07f));
        drawProps(px + 8 + SIDEBAR_W + 10, by, pw - SIDEBAR_W - 26, bh);

        txt("Drag overlays on screen  |  Wheel: scale  |  Arrows: nudge (Shift = x10)  |  Shift while resizing: flip aspect lock", px + 10, py + ph - 14, DIM, 0.75f);
    }

    // ------------------------------------------------------------------ sidebar

    private void drawSidebar(int x, int y, int w, int h) {
        List<Overlay> list = deck.cfg.overlays;
        txt("OVERLAYS (" + list.size() + ")", x, y, DIM, 1f);
        int ly = y + 12, lh = h - 12 - 41;
        G.enableScissor(x, ly, x + w, ly + lh);
        clipY1 = ly;
        clipY2 = ly + lh;
        int top = ly - (int) listScroll, cy = top;
        if (list.isEmpty()) {
            txt("Nothing here yet.", x + 4, ly + 6, DIM, 1f);
            txt("Click \"Add media\".", x + 4, ly + 18, DIM, 1f);
        }
        for (int i = list.size() - 1; i >= 0; i--) { // top-most overlay first
            Overlay o = list.get(i);
            boolean sel = o == selected;
            String key = "item:" + o.id;
            boolean hv = hover(x, cy, w - 4, 34);
            float hh = anim(key, hv ? 1f : 0f);
            rr(x, cy, w - 4, 34, 5, c(sel ? (accent & 0xFFFFFF) : BTN, sel ? 0.28f : 0.35f + 0.25f * hh));
            if (sel) G.fill(x, cy + 5, x + 2, cy + 29, c(accent, 1f));
            addHit(x, cy, w - 4, 34, key, () -> selected = o, null, false);
            if (hv) tip = "Select this overlay";

            // thumbnail
            rr(x + 5, cy + 3, 28, 28, 3, c(0x0B0C10, 1f));
            Media m = o.media;
            Identifier tex = m == null ? null : m.texture();
            if (tex != null && m.width() > 0 && m.height() > 0) {
                float s = Math.min(28f / m.width(), 28f / m.height());
                int tw = Math.max(1, (int) (m.width() * s)), th = Math.max(1, (int) (m.height() * s));
                G.blit(RenderPipelines.GUI_TEXTURED, tex, x + 5 + (28 - tw) / 2, cy + 3 + (28 - th) / 2, 0f, 0f, tw, th,
                        m.width(), m.height(), m.width(), m.height(), c(0xFFFFFF, o.hidden ? 0.35f : 1f));
            }
            int tx = x + 38, tw2 = w - 4 - 38 - 18;
            txt(font.plainSubstrByWidth(o.name, tw2), tx, cy + 6, o.hidden ? DIM : TXT, 1f);
            String st;
            int stc = DIM;
            if (Overlay.MISSING.equals(o.status)) { st = "missing file"; stc = 0xFF6666; }
            else if (Overlay.ERROR.equals(o.status)) { st = "error"; stc = 0xFF6666; }
            else if (m == null || m.width() == 0) st = "loading...";
            else st = o.kind + " " + m.width() + "x" + m.height();
            txt(font.plainSubstrByWidth(st, tw2), tx, cy + 18, stc, 1f);

            // visibility toggle
            String ek = "eye:" + o.id;
            boolean ehv = hover(x + w - 20, cy + 3, 14, 14);
            float eh = anim(ek, ehv ? 1f : 0f);
            rr(x + w - 20, cy + 3, 14, 14, 3, c(o.hidden ? BTN : (accent & 0xFFFFFF), 0.5f + 0.4f * eh));
            txtCenter(o.hidden ? "-" : "o", x + w - 13, cy + 6, 0xFFFFFF, 1f);
            addHit(x + w - 20, cy + 3, 14, 14, ek, () -> { o.hidden = !o.hidden; deck.markDirty(); }, null, false);
            if (ehv) tip = o.hidden ? "Show overlay" : "Hide overlay";
            cy += 37;
        }
        G.disableScissor();
        clipY1 = Integer.MIN_VALUE;
        clipY2 = Integer.MAX_VALUE;
        listContentH = cy - top;
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, listContentH - lh)));

        // global toggles
        chip("g:muteAll", "Mute all videos", x, y + h - 36, 108, deck.cfg.muteAll, "Silence every video at once", () -> { deck.cfg.muteAll = !deck.cfg.muteAll; deck.markDirty(); });
        int gy = y + h - 17;
        chip("g:snap", "Snap", x, gy, 38, deck.cfg.snap, "Snap to screen edges, centre lines and other overlays while dragging", () -> { deck.cfg.snap = !deck.cfg.snap; deck.markDirty(); });
        chip("g:above", "Above HUD", x + 41, gy, 64, deck.cfg.aboveHud, "On: overlays draw above the vanilla HUD and chat. Off: below the HUD.", () -> { deck.cfg.aboveHud = !deck.cfg.aboveHud; deck.markDirty(); });
        chip("g:hide", "Hide all", x + 108, gy, 46, deck.cfg.globalHidden, "Hide every overlay instantly (you can also bind a key in Controls)", () -> { deck.cfg.globalHidden = !deck.cfg.globalHidden; deck.markDirty(); });
    }

    // ------------------------------------------------------------------ properties

    private void drawProps(int x, int y, int w, int h) {
        Overlay o = selected;
        if (o == null) {
            txtCenter("No overlay selected", x + w / 2, y + h / 2 - 10, DIM, 1f);
            txtCenter("Add an image, GIF or MP4 to begin.", x + w / 2, y + h / 2 + 2, DIM, 0.8f);
            return;
        }
        G.enableScissor(x, y, x + w, y + h);
        clipY1 = y;
        clipY2 = y + h;
        int top = y - (int) propScroll, cy = top;
        int fw = w - 10, half = (fw - 8) / 2;

        txt(font.plainSubstrByWidth(o.name, fw), x, cy, accent & 0xFFFFFF, 1f);
        cy += 11;
        txt(font.plainSubstrByWidth(o.path, fw), x, cy, DIM, 0.8f);
        cy += 14;

        if (Overlay.MISSING.equals(o.status) || Overlay.ERROR.equals(o.status)) {
            String msg = Overlay.MISSING.equals(o.status) ? "File not found - the slot is kept, so you can relink it." : "Failed: " + (o.error == null ? "unknown error" : o.error);
            rr(x, cy, fw, 26, 5, c(0x7A2323, 0.55f));
            txt(font.plainSubstrByWidth(msg, fw - 8), x + 5, cy + 4, 0xFFC9C9, 1f);
            button("relink", "Relink", x + 5, cy + 12, 50, 12, "Use the path in the box above, or open the file picker if it is empty", () -> {
                String t = field.getValue().trim();
                if (t.isEmpty()) browse(o); else deck.relink(o, t);
            });
            button("retry", "Retry", x + 60, cy + 12, 44, 12, "Try loading the file again", () -> deck.reload(o));
            cy += 32;
        }

        // ---- transform
        cy = section("TRANSFORM", x, cy, fw);
        slider("size", "Size (% of screen width)", x, cy, fw, o.w * 100f, 2f, 100f, "%.0f%%", "Scale the overlay. The mouse wheel over it works too.", v -> {
            float r = o.h / o.w;
            o.w = v / 100f;
            if (o.lockAspect) o.h = o.w * r;
            deck.markDirty();
        });
        cy += 25;
        slider("rot", "Rotation", x, cy, fw, o.rotation, -180f, 180f, "%.0f deg", "Free rotation", v -> { o.rotation = Math.round(v); deck.markDirty(); });
        cy += 25;
        int sx = x;
        for (int a : new int[] {0, 90, 180, -90}) {
            button("snap" + a, a + "", sx, cy, 30, 16, "Snap rotation to " + a + " degrees", () -> { o.rotation = a; deck.markDirty(); });
            sx += 33;
        }
        chip("flipH", "Flip H", sx + 4, cy, 44, o.flipH, "Mirror horizontally", () -> { o.flipH = !o.flipH; deck.markDirty(); });
        chip("flipV", "Flip V", sx + 51, cy, 44, o.flipV, "Mirror vertically", () -> { o.flipV = !o.flipV; deck.markDirty(); });
        cy += 20;
        chip("lockAsp", "Lock aspect", x, cy, 72, o.lockAspect, "Keep proportions when resizing (hold Shift to temporarily invert)", () -> { o.lockAspect = !o.lockAspect; deck.markDirty(); });
        button("ctrH", "Center H", x + 76, cy, 52, 16, "Centre horizontally", () -> { o.cx = 0.5f; deck.markDirty(); });
        button("ctrV", "Center V", x + 132, cy, 52, 16, "Centre vertically", () -> { o.cy = 0.5f; deck.markDirty(); });
        cy += 24;

        // ---- crop
        cy = section("CROP (non-destructive)", x, cy, fw);
        slider("cL", "Left", x, cy, half, o.cropL * 100f, 0f, 90f, "%.0f%%", "Crop from the left", v -> { o.cropL = Math.min(v / 100f, 0.95f - o.cropR); cropChanged(o); });
        slider("cT", "Top", x + half + 8, cy, half, o.cropT * 100f, 0f, 90f, "%.0f%%", "Crop from the top", v -> { o.cropT = Math.min(v / 100f, 0.95f - o.cropB); cropChanged(o); });
        cy += 25;
        slider("cR", "Right", x, cy, half, o.cropR * 100f, 0f, 90f, "%.0f%%", "Crop from the right", v -> { o.cropR = Math.min(v / 100f, 0.95f - o.cropL); cropChanged(o); });
        slider("cB", "Bottom", x + half + 8, cy, half, o.cropB * 100f, 0f, 90f, "%.0f%%", "Crop from the bottom", v -> { o.cropB = Math.min(v / 100f, 0.95f - o.cropT); cropChanged(o); });
        cy += 25;
        button("cReset", "Reset crop", x, cy, 70, 16, "Remove all cropping", () -> { o.cropL = o.cropT = o.cropR = o.cropB = 0; cropChanged(o); });
        cy += 24;

        // ---- appearance
        cy = section("APPEARANCE", x, cy, fw);
        slider("opa", "Opacity", x, cy, half, o.opacity * 100f, 0f, 100f, "%.0f%%", "Overlay opacity", v -> { o.opacity = v / 100f; deck.markDirty(); });
        slider("bri", "Brightness", x + half + 8, cy, half, o.brightness * 100f, 0f, 100f, "%.0f%%", "Dim the overlay (100% = original)", v -> { o.brightness = v / 100f; deck.markDirty(); });
        cy += 25;
        chip("tintOn", "Tint", x, cy, 34, o.tintOn, "Multiply the overlay with a colour", () -> { o.tintOn = !o.tintOn; deck.markDirty(); });
        swatches("tint", x + 42, cy + 1, o.tint, o.tintOn, col -> { o.tint = col; deck.markDirty(); });
        cy += 24;

        // ---- border
        cy = section("BORDER", x, cy, fw);
        chip("bNone", "None", x, cy, 36, o.borderMode == 0, "No border", () -> { o.borderMode = 0; deck.markDirty(); });
        chip("bSolid", "Solid", x + 40, cy, 38, o.borderMode == 1, "Solid border", () -> { o.borderMode = 1; deck.markDirty(); });
        chip("bGlow", "Glow", x + 82, cy, 36, o.glow, "Soft glow in the border colour", () -> { o.glow = !o.glow; deck.markDirty(); });
        swatches("bcol", x + 126, cy + 1, o.borderColor, true, col -> { o.borderColor = col; deck.markDirty(); });
        cy += 22;
        slider("bW", "Border width", x, cy, half, o.borderWidth, 1f, 16f, "%.0f px", "Border thickness", v -> { o.borderWidth = Math.round(v); deck.markDirty(); });
        cy += 28;

        // ---- video
        if (o.media instanceof VideoMedia v) {
            cy = section("VIDEO", x, cy, fw);
            chip("play", v.playing() ? "Pause" : "Play", x, cy, 44, v.playing(), "Play / pause", v::togglePlay);
            chip("loop", "Loop", x + 48, cy, 36, o.loop, "Loop playback", () -> { o.loop = !o.loop; v.setLoop(o.loop); deck.markDirty(); });
            chip("auto", "Autoplay", x + 88, cy, 52, o.autoplay, "Start playing when you join a world", () -> { o.autoplay = !o.autoplay; deck.markDirty(); });
            chip("pgp", "Pause w/ game", x + 144, cy, 76, o.pauseWithGame, "Pause the video while the game is paused", () -> { o.pauseWithGame = !o.pauseWithGame; deck.markDirty(); });
            cy += 22;
            double pos = pendingSeek >= 0 ? pendingSeek : v.position(), dur = Math.max(0.1, v.duration());
            slider("seek", "Seek  " + time(pos) + " / " + time(dur), x, cy, fw, (float) pos, 0f, (float) dur, "", "Drag to seek (applied on release)", val -> { pendingSeek = val; seekTarget = v; });
            cy += 25;
            int spx = x;
            for (float sp : new float[] {0.25f, 0.5f, 1f, 1.5f, 2f}) {
                chip("spd" + sp, (sp == 1f ? "1" : String.valueOf(sp)) + "x", spx, cy, 34, Math.abs(o.speed - sp) < 0.01f, "Playback speed " + sp + "x", () -> { o.speed = sp; v.setSpeed(sp); deck.markDirty(); });
                spx += 37;
            }
            cy += 22;
            if (v.hasAudio()) {
                chip("snd", o.muted ? "Sound OFF" : "Sound ON", x, cy, 62, !o.muted, "Turn this video's sound on or off", () -> { o.muted = !o.muted; deck.markDirty(); });
                slider("vol", "Volume", x + 68, cy - 4, fw - 68, o.volume * 100f, 0f, 100f, "%.0f%%", "Volume of this video", val -> { o.volume = val / 100f; if (val > 0) o.muted = false; deck.markDirty(); });
                cy += 24;
            } else {
                txt("This video has no audio track.", x, cy, DIM, 0.8f);
                cy += 16;
            }
            cy += 4;
        }

        // ---- arrange
        cy = section("ARRANGE", x, cy, fw);
        button("fwd", "Forward", x, cy, 50, 16, "Bring forward", () -> deck.moveZ(o, 1));
        button("back", "Backward", x + 54, cy, 54, 16, "Send backward", () -> deck.moveZ(o, -1));
        chip("lock", "Lock", x + 112, cy, 36, o.locked, "Lock position and size", () -> { o.locked = !o.locked; deck.markDirty(); });
        chip("hide", "Hidden", x + 152, cy, 46, o.hidden, "Hide this overlay", () -> { o.hidden = !o.hidden; deck.markDirty(); });
        cy += 20;
        button("dup", "Duplicate", x, cy, 56, 16, "Duplicate this overlay", () -> selected = deck.duplicate(o));
        boolean armed = System.currentTimeMillis() - deleteArmedAt < 2500;
        button("del", armed ? "Click to confirm" : "Delete", x + 60, cy, armed ? 84 : 46, 16, "Delete this overlay (asks for a second click)", 0x6B2A2A, 0xA03C3C, 0xFFFFFF, () -> {
            if (armed) {
                int i = deck.cfg.overlays.indexOf(o);
                deck.remove(o);
                selected = deck.cfg.overlays.isEmpty() ? null : deck.cfg.overlays.get(Math.max(0, Math.min(i, deck.cfg.overlays.size() - 1)));
                deleteArmedAt = 0;
            } else deleteArmedAt = System.currentTimeMillis();
        });
        button("reload", "Reload", x + (armed ? 148 : 110), cy, 46, 16, "Reload the file from disk", () -> deck.reload(o));
        cy += 24;

        G.disableScissor();
        clipY1 = Integer.MIN_VALUE;
        clipY2 = Integer.MAX_VALUE;
        propContentH = cy - top;
        propScroll = Math.max(0, Math.min(propScroll, Math.max(0, propContentH - h + 4)));
        if (propContentH > h) { // scrollbar
            int bh = Math.max(14, h * h / propContentH);
            int by = y + (int) ((h - bh) * (propScroll / Math.max(1f, propContentH - h + 4)));
            rr(x + w - 4, by, 3, bh, 1, c(0xFFFFFF, 0.25f));
        }
    }

    private void cropChanged(Overlay o) {
        if (o.lockAspect && o.media != null) o.h = o.w * o.aspect(); // keep the picture undistorted
        deck.markDirty();
    }

    private static String time(double s) {
        int t = (int) Math.max(0, s);
        return String.format(Locale.ROOT, "%d:%02d", t / 60, t % 60);
    }

    // ------------------------------------------------------------------ chrome on top of the world

    private void outline(Overlay o, int rgb, float a, boolean handles) {
        int sw = width, sh = height;
        int iw = Math.max(2, Math.round(o.w * sw)), ih = Math.max(2, Math.round(o.h * sw));
        int x0 = -iw / 2, y0 = -ih / 2;
        var pose = G.pose();
        pose.pushMatrix();
        pose.translate(o.cx * sw, o.cy * sh);
        pose.rotate((float) Math.toRadians(o.rotation));
        int col = c(rgb, a);
        G.fill(x0 - 1, y0 - 1, x0 + iw + 1, y0, col);
        G.fill(x0 - 1, y0 + ih, x0 + iw + 1, y0 + ih + 1, col);
        G.fill(x0 - 1, y0, x0, y0 + ih, col);
        G.fill(x0 + iw, y0, x0 + iw + 1, y0 + ih, col);
        if (handles && !o.locked) {
            for (int[] hd : HANDLES) {
                int hx = hd[0] * iw / 2, hy = hd[1] * ih / 2;
                G.fill(hx - 3, hy - 3, hx + 3, hy + 3, c(0x000000, 0.8f));
                G.fill(hx - 2, hy - 2, hx + 2, hy + 2, c(0xFFFFFF, 1f));
            }
        }
        pose.popMatrix();
    }

    private void drawChrome(int mx, int my) {
        boolean overPanel = panelVisible && mx >= px && mx < px + pw && my >= py && my < py + ph;
        if (!overPanel && mode == Mode.NONE) {
            Overlay h = pickOverlay(mx, my);
            if (h != null && h != selected) outline(h, 0xFFFFFF, 0.4f, false);
        }
        if (selected != null && !selected.hidden) outline(selected, accent & 0xFFFFFF, 1f, true);
        for (float gx : guideX) G.fill(Math.round(gx), 0, Math.round(gx) + 1, height, c(accent, 0.85f));
        for (float gy : guideY) G.fill(0, Math.round(gy), width, Math.round(gy) + 1, c(accent, 0.85f));
    }

    private void drawToasts() {
        int y = (panelVisible ? py + ph : height) - 34;
        for (Toasts.Toast t : Toasts.active()) {
            int w = font.width(t.msg()) + 14;
            int x = width / 2 - w / 2;
            rr(x, y, w, 14, 5, c(t.error() ? 0x7A2323 : 0x2A3D5A, 0.95f));
            txt(t.msg(), x + 7, y + 3, 0xFFFFFF, 1f);
            y -= 17;
        }
    }

    private void drawTooltip(int mx, int my) {
        String t = font.plainSubstrByWidth(tip, 260);
        if (t.length() < tip.length()) t += "...";
        int w = font.width(t) + 10, x = Math.min(mx + 10, width - w - 2), y = Math.min(my + 14, height - 16);
        ga = 1f;
        rr(x, y, w, 14, 4, c(0x0B0C10, 0.95f));
        txt(t, x + 5, y + 3, TXT, 1f);
    }

    // ------------------------------------------------------------------ actions

    private void addFromField() {
        String t = field.getValue().trim();
        if (t.isEmpty()) {
            browse(null);
            return;
        }
        deck.addMedia(t);
        field.setValue("");
        lastField = "";
    }

    /** relinkTarget == null: add as a new overlay; otherwise relink that overlay. */
    private void browse(Overlay relinkTarget) {
        Runnable job = () -> {
            String r;
            try {
                r = FilePicker.pick();
            } catch (Throwable t) {
                Toasts.push("File picker is not available here - paste the path instead.", true);
                return;
            }
            if (r == null || r.isBlank()) return;
            minecraft.execute(() -> {
                if (relinkTarget != null) deck.relink(relinkTarget, r);
                else deck.addMedia(r);
            });
        };
        if (FilePicker.mustRunOnMainThread()) job.run(); // TinyFD requires the main thread on macOS
        else {
            Thread t = new Thread(job, "OverlayDeck-Picker");
            t.setDaemon(true);
            t.start();
        }
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        for (Path p : paths) deck.addMedia(p.toString());
    }

    // ------------------------------------------------------------------ on-screen overlay interaction

    private Overlay pickOverlay(double mx, double my) {
        List<Overlay> l = deck.cfg.overlays;
        for (int i = l.size() - 1; i >= 0; i--) {
            Overlay o = l.get(i);
            if (o.hidden) continue;
            float[] p = Geo.local(o, (float) mx, (float) my, width, height);
            if (Math.abs(p[0]) <= o.w * width / 2f && Math.abs(p[1]) <= o.h * width / 2f) return o;
        }
        return null;
    }

    /** Snap the centre (c[0], c[1]) of `o` to screen edges/centre and other overlays; fills the guide lines. */
    private void snap(Overlay o, float[] c) {
        guideX.clear();
        guideY.clear();
        float[] ex = Geo.extents(o, width);
        List<Float> tx = new ArrayList<>(List.of(0f, width / 2f, (float) width));
        List<Float> ty = new ArrayList<>(List.of(0f, height / 2f, (float) height));
        for (Overlay q : deck.cfg.overlays) {
            if (q == o || q.hidden) continue;
            float[] qe = Geo.extents(q, width);
            float qx = q.cx * width, qy = q.cy * height;
            tx.add(qx - qe[0]); tx.add(qx); tx.add(qx + qe[0]);
            ty.add(qy - qe[1]); ty.add(qy); ty.add(qy + qe[1]);
        }
        final float T = 6f;
        float bestX = T + 1, gx = 0, bestY = T + 1, gy = 0;
        for (float own : new float[] {c[0] - ex[0], c[0], c[0] + ex[0]})
            for (float t : tx) if (Math.abs(t - own) < Math.abs(bestX)) { bestX = t - own; gx = t; }
        for (float own : new float[] {c[1] - ex[1], c[1], c[1] + ex[1]})
            for (float t : ty) if (Math.abs(t - own) < Math.abs(bestY)) { bestY = t - own; gy = t; }
        if (Math.abs(bestX) <= T) { c[0] += bestX; guideX.add(gx); }
        if (Math.abs(bestY) <= T) { c[1] += bestY; guideY.add(gy); }
    }

    private void doResize(Overlay o, double mx, double my) {
        float[] l = Geo.localAt(sCx, sCy, o.rotation, (float) mx, (float) my);
        float hw0 = sW / 2f, hh0 = sH / 2f, ax = -rhx * hw0, ay = -rhy * hh0;
        float nw = sW, nh = sH;
        if (rhx != 0) nw = Math.max(8f, rhx * (l[0] - ax));
        if (rhy != 0) nh = Math.max(8f, rhy * (l[1] - ay));
        if (o.lockAspect ^ shiftDown) {
            float ratio = sH / sW;
            if (rhx != 0 && rhy != 0) {
                float s = Math.max(nw / sW, nh / sH);
                nw = sW * s;
                nh = sH * s;
            } else if (rhx != 0) nh = nw * ratio;
            else nw = nh / ratio;
        }
        float lcx = rhx == 0 ? 0 : ax + rhx * nw / 2f, lcy = rhy == 0 ? 0 : ay + rhy * nh / 2f;
        double r = Math.toRadians(o.rotation), cs = Math.cos(r), sn = Math.sin(r);
        o.cx = (sCx + (float) (lcx * cs - lcy * sn)) / width;
        o.cy = (sCy + (float) (lcx * sn + lcy * cs)) / height;
        o.w = nw / width;
        o.h = nh / width;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
        if (anim < 0.95f || closing) return true;
        double mx = e.x(), my = e.y();
        if (e.button() != 0) return super.mouseClicked(e, doubled);

        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.contains(mx, my)) {
                field.setFocused(false);
                pressedKey = h.key();
                if (!h.silent()) sound();
                h.click().run();
                if (h.drag() != null) {
                    activeDrag = h;
                    h.drag().accept((float) mx);
                }
                return true;
            }
        }
        if (panelVisible && mx >= px && mx < px + pw && my >= py && my < py + ph) {
            super.mouseClicked(e, doubled); // lets the text field take focus
            return true;
        }

        field.setFocused(false);
        if (selected != null && !selected.hidden && !selected.locked) {
            float[] p = Geo.local(selected, (float) mx, (float) my, width, height);
            float hw = selected.w * width / 2f, hh = selected.h * width / 2f;
            for (int[] hd : HANDLES) {
                if (Math.abs(p[0] - hd[0] * hw) <= 6 && Math.abs(p[1] - hd[1] * hh) <= 6) {
                    mode = Mode.RESIZE;
                    rhx = hd[0];
                    rhy = hd[1];
                    sCx = selected.cx * width;
                    sCy = selected.cy * height;
                    sW = selected.w * width;
                    sH = selected.h * width;
                    deck.dragging = true;
                    return true;
                }
            }
        }
        Overlay o = pickOverlay(mx, my);
        if (o != null) {
            selected = o;
            if (!o.locked) {
                mode = Mode.MOVE;
                grabDx = (float) mx - o.cx * width;
                grabDy = (float) my - o.cy * height;
                deck.dragging = true;
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (activeDrag != null && activeDrag.drag() != null) {
            activeDrag.drag().accept((float) e.x());
            return true;
        }
        if (selected != null && mode == Mode.MOVE) {
            float[] c = {(float) e.x() - grabDx, (float) e.y() - grabDy};
            if (deck.cfg.snap && !shiftDown) snap(selected, c);
            else { guideX.clear(); guideY.clear(); }
            selected.cx = c[0] / width;
            selected.cy = c[1] / height;
            return true;
        }
        if (selected != null && mode == Mode.RESIZE) {
            doResize(selected, e.x(), e.y());
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (pendingSeek >= 0 && seekTarget != null) seekTarget.seek(pendingSeek);
        pendingSeek = -1;
        seekTarget = null;
        activeDrag = null;
        pressedKey = null;
        if (mode != Mode.NONE) deck.markDirty();
        mode = Mode.NONE;
        deck.dragging = false;
        guideX.clear();
        guideY.clear();
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (panelVisible && mx >= px && mx < px + pw && my >= py && my < py + ph) {
            if (mx < px + 8 + SIDEBAR_W + 4) listScroll -= (float) sy * 24f;
            else propScroll -= (float) sy * 24f;
            return true;
        }
        Overlay o = pickOverlay(mx, my);
        if (o != null && !o.locked) {
            selected = o;
            float f = (float) Math.pow(1.07, sy);
            o.w = Math.max(0.02f, Math.min(2f, o.w * f));
            o.h = Math.max(0.02f, Math.min(2f, o.h * f));
            deck.markDirty();
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int key = e.key();
        if (key == GLFW.GLFW_KEY_LEFT_SHIFT || key == GLFW.GLFW_KEY_RIGHT_SHIFT) shiftDown = true;
        if (field.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { field.setFocused(false); return true; }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { addFromField(); return true; }
            return super.keyPressed(e);
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || key == KeyBindingHelper.getBoundKeyOf(OverlayDeckClient.OPEN_KEY).getValue()) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) { panelVisible = !panelVisible; return true; }
        if (selected != null && !selected.locked) {
            float step = shiftDown ? 10f : 1f, dx = 0, dy = 0;
            if (key == GLFW.GLFW_KEY_LEFT) dx = -step;
            else if (key == GLFW.GLFW_KEY_RIGHT) dx = step;
            else if (key == GLFW.GLFW_KEY_UP) dy = -step;
            else if (key == GLFW.GLFW_KEY_DOWN) dy = step;
            if (dx != 0 || dy != 0) {
                selected.cx += dx / width;
                selected.cy += dy / height;
                deck.markDirty();
                return true;
            }
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean keyReleased(KeyEvent e) {
        if (e.key() == GLFW.GLFW_KEY_LEFT_SHIFT || e.key() == GLFW.GLFW_KEY_RIGHT_SHIFT) shiftDown = false;
        return super.keyReleased(e);
    }
}
