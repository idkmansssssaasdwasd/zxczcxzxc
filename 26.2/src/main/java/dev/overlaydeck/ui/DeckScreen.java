package dev.overlaydeck.ui;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import dev.overlaydeck.Deck;
import dev.overlaydeck.OverlayDeckClient;
import dev.overlaydeck.media.FilePicker;
import dev.overlaydeck.media.Media;
import dev.overlaydeck.media.VideoMedia;
import dev.overlaydeck.model.Overlay;
import dev.overlaydeck.render.Geo;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.joml.Matrix3x2fStack;

public class DeckScreen extends Screen {
   private static final int TXT = 15132910;
   private static final int DIM = 9081251;
   private static final int PANEL = 1316380;
   private static final int BTN = 2764344;
   private static final int BTN_HOT = 3949140;
   private static final int[] PALETTE = new int[]{16777215, 0, 16733525, 16755251, 16772693, 5631607, 4508927, 6715391, 13395711, 16737962};
   private static final int SIDEBAR_W = 156;
   private static final int[][] HANDLES = new int[][]{{-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};
   private static String lastField = "";
   private final Deck deck = Deck.I;
   private EditBox field;
   private long lastNanos = System.nanoTime();
   private float dt;
   private float anim;
   private float panelAnim = 1.0F;
   private float ga = 1.0F;
   private boolean closing;
   private boolean panelVisible = true;
   private int px;
   private int py;
   private int pw;
   private int ph;
   private Overlay selected;
   private float propScroll;
   private float listScroll;
   private int propContentH;
   private int listContentH;
   private boolean shiftDown;
   private long deleteArmedAt;
   private int accent;
   private double curMx;
   private double curMy;
   private final List<DeckScreen.Hit> hits = new ArrayList<>();
   private final Map<String, Float> hov = new HashMap<>();
   private DeckScreen.Hit activeDrag;
   private String pressedKey;
   private String tip;
   private int clipY1 = Integer.MIN_VALUE;
   private int clipY2 = Integer.MAX_VALUE;
   private GuiGraphicsExtractor G;
   private double pendingSeek = -1.0;
   private VideoMedia seekTarget;
   private DeckScreen.Mode mode = DeckScreen.Mode.NONE;
   private int rhx;
   private int rhy;
   private float sCx;
   private float sCy;
   private float sW;
   private float sH;
   private float grabDx;
   private float grabDy;
   private final List<Float> guideX = new ArrayList<>();
   private final List<Float> guideY = new ArrayList<>();

   public DeckScreen() {
      super(Component.literal("Overlay Deck"));
   }

   @Override
   protected void init() {
      this.pw = Math.min(this.width - 16, 640);
      this.ph = Math.min(this.height - 16, 380);
      this.px = (this.width - this.pw) / 2;
      this.py = (this.height - this.ph) / 2;
      int fieldW = this.pw - 8 - 8 - 62 - 6 - 96 - 6;
      this.field = new EditBox(this.font, this.px + 8, this.py + 33, fieldW, 18, Component.literal("Path or URL"));
      this.field.setMaxLength(2048);
      this.field.setHint(Component.literal("File path or http(s) URL..."));
      this.field.setValue(lastField);
      this.addRenderableWidget(this.field);

      for (Overlay o : this.deck.cfg.overlays) {
         this.deck.ensureLoaded(o);
      }

      if (this.selected == null || !this.deck.cfg.overlays.contains(this.selected)) {
         this.selected = this.deck.cfg.overlays.isEmpty() ? null : this.deck.cfg.overlays.get(this.deck.cfg.overlays.size() - 1);
      }
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
   }

   @Override
   public void onClose() {
      if (!this.closing) {
         this.closing = true;
         lastField = this.field == null ? "" : this.field.getValue();
         this.deck.save();
      }
   }

   @Override
   public void removed() {
      this.deck.dragging = false;
      this.deck.save();
      super.removed();
   }

   private int c(int rgb, float a) {
      return (int)(Anim.clamp01(a * this.ga) * 255.0F) << 24 | rgb & 16777215;
   }

   private void rr(int x, int y, int w, int h, int r, int color) {
      r = Math.min(r, Math.min(w, h) / 2);
      if (r <= 0) {
         this.G.fill(x, y, x + w, y + h, color);
      } else {
         this.G.fill(x, y + r, x + w, y + h - r, color);

         for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = r - (int)Math.floor(Math.sqrt(r * r - dy * dy));
            this.G.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            this.G.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
         }
      }
   }

   private void txt(String s, int x, int y, int rgb, float a) {
      if (!(a * this.ga < 0.06F)) {
         this.G.text(this.font, s, x, y, this.c(rgb, a), true);
      }
   }

   private void txtRight(String s, int xRight, int y, int rgb, float a) {
      this.txt(s, xRight - this.font.width(s), y, rgb, a);
   }

   private void txtCenter(String s, int cx, int y, int rgb, float a) {
      this.txt(s, cx - this.font.width(s) / 2, y, rgb, a);
   }

   private float anim(String key, float target) {
      float v = Anim.approach(this.hov.getOrDefault(key, 0.0F), target, this.dt * 16.0F);
      this.hov.put(key, v);
      return v;
   }

   private boolean hover(int x, int y, int w, int h) {
      return this.curMx >= x
         && this.curMx < x + w
         && this.curMy >= y
         && this.curMy < y + h
         && this.curMy >= this.clipY1
         && this.curMy < this.clipY2
         && this.anim > 0.9F;
   }

   private void addHit(int x, int y, int w, int h, String key, Runnable click, Consumer<Float> drag, boolean silent) {
      this.hits.add(new DeckScreen.Hit(x, y, w, h, this.clipY1, this.clipY2, key, click, drag, silent));
   }

   private void sound() {
      this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 1.0F));
   }

   private void button(String key, String label, int x, int y, int w, int h, String tooltip, int base, int hot, int textRgb, Runnable click) {
      boolean hv = this.hover(x, y, w, h);
      float hh = this.anim(key, hv ? 1.0F : 0.0F);
      boolean pr = key.equals(this.pressedKey) && hv;
      int color = Anim.lerpRgb(base, hot, hh);
      if (pr) {
         color = Anim.lerpRgb(color, 0, 0.25F);
      }

      this.rr(x, y + (pr ? 1 : 0), w, h, 5, this.c(color, 0.95F));
      this.txtCenter(label, x + w / 2, y + (h - 8) / 2 + (pr ? 1 : 0), textRgb, 1.0F);
      this.addHit(x, y, w, h, key, click, null, false);
      if (hv && tooltip != null) {
         this.tip = tooltip;
      }
   }

   private void button(String key, String label, int x, int y, int w, int h, String tooltip, Runnable click) {
      this.button(key, label, x, y, w, h, tooltip, 2764344, 3949140, 15132910, click);
   }

   private void chip(String key, String label, int x, int y, int w, boolean on, String tooltip, Runnable click) {
      int acc = this.accent & 16777215;
      this.button(key, label, x, y, w, 16, tooltip, on ? Anim.lerpRgb(acc, 0, 0.35F) : 2764344, on ? acc : 3949140, on ? 16777215 : 15132910, click);
   }

   private void slider(String key, String label, int x, int y, int w, float val, float min, float max, String fmt, String tooltip, Consumer<Float> set) {
      boolean hv = this.hover(x, y, w, 22);
      boolean act = this.activeDrag != null && key.equals(this.activeDrag.key());
      this.txt(label, x, y, 9081251, 1.0F);
      this.txtRight(String.format(Locale.ROOT, fmt, val), x + w, y, 15132910, 1.0F);
      int ty = y + 13;
      this.rr(x, ty, w, 4, 2, this.c(2764344, 1.0F));
      int fw = (int)(w * Anim.clamp01((val - min) / (max - min)));
      this.rr(x, ty, Math.max(fw, 2), 4, 2, this.c(this.accent, 1.0F));
      float k = this.anim(key, !hv && !act ? 0.0F : 1.0F);
      int kr = 3 + Math.round(k * 2.0F);
      this.rr(x + fw - kr, ty + 2 - kr, kr * 2, kr * 2, kr, this.c(16777215, 1.0F));
      this.addHit(x, y + 8, w, 14, key, () -> {}, m -> set.accept(min + (max - min) * Anim.clamp01((m - x) / w)), true);
      if (hv && tooltip != null) {
         this.tip = tooltip;
      }
   }

   private void swatches(String key, int x, int y, int selectedRgb, boolean enabled, Consumer<Integer> set) {
      for (int i = 0; i < PALETTE.length; i++) {
         int sx = x + i * 16;
         int col = PALETTE[i];
         boolean sel = enabled && (col & 16777215) == (selectedRgb & 16777215);
         boolean hv = this.hover(sx, y, 13, 13);
         float hh = this.anim(key + i, hv ? 1.0F : 0.0F);
         if (sel) {
            this.rr(sx - 2, y - 2, 17, 17, 4, this.c(16777215, 1.0F));
         }

         this.rr(sx - (int)hh, y - (int)hh, 13 + 2 * (int)hh, 13 + 2 * (int)hh, 3, this.c(col, enabled ? 1.0F : 0.4F));
         if (enabled) {
            this.addHit(sx, y, 13, 13, key + i, () -> set.accept(col), null, false);
         }

         if (hv) {
            this.tip = "Pick colour";
         }
      }
   }

   private int section(String title, int x, int y, int w) {
      this.txt(title, x, y + 2, this.accent & 16777215, 1.0F);
      this.G.fill(x + this.font.width(title) + 6, y + 6, x + w, y + 7, this.c(16777215, 0.08F));
      return y + 16;
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
      this.G = g;
      long now = System.nanoTime();
      this.dt = Math.min(0.05F, (float)(now - this.lastNanos) / 1.0E9F);
      this.lastNanos = now;
      this.curMx = mx;
      this.curMy = my;
      this.anim = Anim.approach(this.anim, this.closing ? 0.0F : 1.0F, this.dt * 13.0F);
      if (this.closing && this.anim <= 0.01F) {
         this.minecraft.gui.setScreen(null);
      } else {
         this.panelAnim = Anim.approach(this.panelAnim, this.panelVisible ? 1.0F : 0.0F, this.dt * 12.0F);
         this.accent = 0xFF000000 | Anim.hsv(this.deck.cfg.accentHue, 0.62F, 1.0F);
         this.hits.clear();
         this.tip = null;
         if (this.deck.lastAdded != null) {
            this.selected = this.deck.lastAdded;
            this.deck.lastAdded = null;
         }

         float e = Anim.easeOutCubic(this.anim);
         this.ga = e;
         this.drawChrome(mx, my);
         float pa = e * this.panelAnim;
         boolean showField = this.panelVisible && this.anim > 0.9F && this.panelAnim > 0.9F;
         this.field.visible = showField;
         this.field.active = showField;
         if (pa > 0.02F) {
            this.ga = pa;
            int slide = Math.round((1.0F - e) * 10.0F);
            g.pose().pushMatrix();
            g.pose().translate(0.0F, slide);
            this.drawPanel();
            g.pose().popMatrix();
         }

         this.ga = e;
         if (!this.panelVisible) {
            String l = "Show panel (Tab)";
            int w = this.font.width(l) + 16;
            this.button("pill", l, (this.width - w) / 2, 6, w, 16, "Bring the Overlay Deck panel back", () -> this.panelVisible = true);
         }

         super.extractRenderState(g, mx, my, pt);
         this.ga = e;
         this.drawToasts();
         if (this.tip != null && this.anim > 0.9F) {
            this.drawTooltip(mx, my);
         }
      }
   }

   private void drawPanel() {
      for (int i = 1; i <= 5; i++) {
         this.rr(this.px - i, this.py - i + 3, this.pw + 2 * i, this.ph + 2 * i, 8 + i, this.c(0, 0.075F));
      }

      this.rr(this.px, this.py, this.pw, this.ph, 8, this.c(1316380, 0.9F));
      this.G.fill(this.px + 8, this.py, this.px + this.pw - 8, this.py + 1, this.c(this.accent, 0.9F));
      this.txt("Overlay Deck", this.px + 10, this.py + 9, this.accent & 16777215, 1.0F);
      this.txt("Tab: hide panel   Esc: close", this.px + 92, this.py + 9, 9081251, 0.8F);
      this.slider(
         "accent",
         "Accent",
         this.px + this.pw - 156,
         this.py + 3,
         100,
         this.deck.cfg.accentHue * 100.0F,
         0.0F,
         100.0F,
         "%.0f",
         "Change the accent colour of the UI",
         v -> {
            this.deck.cfg.accentHue = v / 100.0F;
            this.deck.markDirty();
         }
      );
      this.button("close", "X", this.px + this.pw - 26, this.py + 5, 18, 16, "Close (Esc or the Overlay Deck key)", this::onClose);
      int bx = this.px + 8 + (this.pw - 8 - 8 - 62 - 6 - 96 - 6) + 6;
      this.button("browse", "Browse", bx, this.py + 33, 62, 18, "Open a native file picker (PNG, JPG, GIF, WEBP, MP4, MOV, MKV, WEBM...)", () -> this.browse(null));
      this.button(
         "add",
         "Add media",
         bx + 68,
         this.py + 32,
         96,
         20,
         "Add the path/URL typed on the left, or open the file picker if it is empty. You can also drag and drop files onto this window.",
         this.accent & 16777215,
         Anim.lerpRgb(this.accent & 16777215, 16777215, 0.25F),
         1053206,
         this::addFromField
      );
      int by = this.py + 58;
      int bh = this.ph - 58 - 22;
      this.drawSidebar(this.px + 8, by, 156, bh);
      this.G.fill(this.px + 8 + 156 + 4, by, this.px + 8 + 156 + 5, by + bh, this.c(16777215, 0.07F));
      this.drawProps(this.px + 8 + 156 + 10, by, this.pw - 156 - 26, bh);
      this.txt(
         "Drag overlays on screen  |  Wheel: scale  |  Arrows: nudge (Shift = x10)  |  Shift while resizing: flip aspect lock",
         this.px + 10,
         this.py + this.ph - 14,
         9081251,
         0.75F
      );
   }

   private void drawSidebar(int x, int y, int w, int h) {
      List<Overlay> list = this.deck.cfg.overlays;
      this.txt("OVERLAYS (" + list.size() + ")", x, y, 9081251, 1.0F);
      int ly = y + 12;
      int lh = h - 12 - 22;
      this.G.enableScissor(x, ly, x + w, ly + lh);
      this.clipY1 = ly;
      this.clipY2 = ly + lh;
      int top = ly - (int)this.listScroll;
      int cy = top;
      if (list.isEmpty()) {
         this.txt("Nothing here yet.", x + 4, ly + 6, 9081251, 1.0F);
         this.txt("Click \"Add media\".", x + 4, ly + 18, 9081251, 1.0F);
      }

      for (int i = list.size() - 1; i >= 0; i--) {
         Overlay o = list.get(i);
         boolean sel = o == this.selected;
         String key = "item:" + o.id;
         boolean hv = this.hover(x, cy, w - 4, 34);
         float hh = this.anim(key, hv ? 1.0F : 0.0F);
         this.rr(x, cy, w - 4, 34, 5, this.c(sel ? this.accent & 16777215 : 2764344, sel ? 0.28F : 0.35F + 0.25F * hh));
         if (sel) {
            this.G.fill(x, cy + 5, x + 2, cy + 29, this.c(this.accent, 1.0F));
         }

         this.addHit(x, cy, w - 4, 34, key, () -> this.selected = o, null, false);
         if (hv) {
            this.tip = "Select this overlay";
         }

         this.rr(x + 5, cy + 3, 28, 28, 3, this.c(723984, 1.0F));
         Media m = o.media;
         Identifier tex = m == null ? null : m.texture();
         if (tex != null && m.width() > 0 && m.height() > 0) {
            float s = Math.min(28.0F / m.width(), 28.0F / m.height());
            int tw = Math.max(1, (int)(m.width() * s));
            int th = Math.max(1, (int)(m.height() * s));
            this.G
               .blit(
                  RenderPipelines.GUI_TEXTURED,
                  tex,
                  x + 5 + (28 - tw) / 2,
                  cy + 3 + (28 - th) / 2,
                  0.0F,
                  0.0F,
                  tw,
                  th,
                  m.width(),
                  m.height(),
                  m.width(),
                  m.height(),
                  this.c(16777215, o.hidden ? 0.35F : 1.0F)
               );
         }

         int tx = x + 38;
         int tw2 = w - 4 - 38 - 18;
         this.txt(this.font.plainSubstrByWidth(o.name, tw2), tx, cy + 6, o.hidden ? 9081251 : 15132910, 1.0F);
         int stc = 9081251;
         String st;
         if ("missing".equals(o.status)) {
            st = "missing file";
            stc = 16737894;
         } else if ("error".equals(o.status)) {
            st = "error";
            stc = 16737894;
         } else if (m != null && m.width() != 0) {
            st = o.kind + " " + m.width() + "x" + m.height();
         } else {
            st = "loading...";
         }

         this.txt(this.font.plainSubstrByWidth(st, tw2), tx, cy + 18, stc, 1.0F);
         String ek = "eye:" + o.id;
         boolean ehv = this.hover(x + w - 20, cy + 3, 14, 14);
         float eh = this.anim(ek, ehv ? 1.0F : 0.0F);
         this.rr(x + w - 20, cy + 3, 14, 14, 3, this.c(o.hidden ? 2764344 : this.accent & 16777215, 0.5F + 0.4F * eh));
         this.txtCenter(o.hidden ? "-" : "o", x + w - 13, cy + 6, 16777215, 1.0F);
         this.addHit(x + w - 20, cy + 3, 14, 14, ek, () -> {
            o.hidden = !o.hidden;
            this.deck.markDirty();
         }, null, false);
         if (ehv) {
            this.tip = o.hidden ? "Show overlay" : "Hide overlay";
         }

         cy += 37;
      }

      this.G.disableScissor();
      this.clipY1 = Integer.MIN_VALUE;
      this.clipY2 = Integer.MAX_VALUE;
      this.listContentH = cy - top;
      this.listScroll = Math.max(0.0F, Math.min(this.listScroll, (float)Math.max(0, this.listContentH - lh)));
      int gy = y + h - 17;
      this.chip("g:snap", "Snap", x, gy, 38, this.deck.cfg.snap, "Snap to screen edges, centre lines and other overlays while dragging", () -> {
         this.deck.cfg.snap = !this.deck.cfg.snap;
         this.deck.markDirty();
      });
      this.chip(
         "g:above", "Above HUD", x + 41, gy, 64, this.deck.cfg.aboveHud, "On: overlays draw above the vanilla HUD and chat. Off: below the HUD.", () -> {
            this.deck.cfg.aboveHud = !this.deck.cfg.aboveHud;
            this.deck.markDirty();
         }
      );
      this.chip(
         "g:hide", "Hide all", x + 108, gy, 46, this.deck.cfg.globalHidden, "Hide every overlay instantly (you can also bind a key in Controls)", () -> {
            this.deck.cfg.globalHidden = !this.deck.cfg.globalHidden;
            this.deck.markDirty();
         }
      );
   }

   private void drawProps(int x, int y, int w, int h) {
      Overlay o = this.selected;
      if (o == null) {
         this.txtCenter("No overlay selected", x + w / 2, y + h / 2 - 10, 9081251, 1.0F);
         this.txtCenter("Add an image, GIF or video to begin.", x + w / 2, y + h / 2 + 2, 9081251, 0.8F);
      } else {
         this.G.enableScissor(x, y, x + w, y + h);
         this.clipY1 = y;
         this.clipY2 = y + h;
         int top = y - (int)this.propScroll;
         int fw = w - 10;
         int half = (fw - 8) / 2;
         this.txt(this.font.plainSubstrByWidth(o.name, fw), x, top, this.accent & 16777215, 1.0F);
         int cy = top + 11;
         this.txt(this.font.plainSubstrByWidth(o.path, fw), x, cy, 9081251, 0.8F);
         cy += 14;
         if ("missing".equals(o.status) || "error".equals(o.status)) {
            String msg = "missing".equals(o.status)
               ? "File not found - the slot is kept, so you can relink it."
               : "Failed: " + (o.error == null ? "unknown error" : o.error);
            this.rr(x, cy, fw, 26, 5, this.c(8004387, 0.55F));
            this.txt(this.font.plainSubstrByWidth(msg, fw - 8), x + 5, cy + 4, 16763337, 1.0F);
            this.button("relink", "Relink", x + 5, cy + 12, 50, 12, "Use the path in the box above, or open the file picker if it is empty", () -> {
               String t = this.field.getValue().trim();
               if (t.isEmpty()) {
                  this.browse(o);
               } else {
                  this.deck.relink(o, t);
               }
            });
            this.button("retry", "Retry", x + 60, cy + 12, 44, 12, "Try loading the file again", () -> this.deck.reload(o));
            cy += 32;
         }

         cy = this.section("TRANSFORM", x, cy, fw);
         this.slider(
            "size",
            "Size (% of screen width)",
            x,
            cy,
            fw,
            o.w * 100.0F,
            2.0F,
            100.0F,
            "%.0f%%",
            "Scale the overlay. The mouse wheel over it works too.",
            v -> {
               float r = o.h / o.w;
               o.w = v / 100.0F;
               if (o.lockAspect) {
                  o.h = o.w * r;
               }

               this.deck.markDirty();
            }
         );
         cy += 25;
         this.slider("rot", "Rotation", x, cy, fw, o.rotation, -180.0F, 180.0F, "%.0f deg", "Free rotation", v -> {
            o.rotation = Math.round(v);
            this.deck.markDirty();
         });
         cy += 25;
         int sx = x;

         for (int a : new int[]{0, 90, 180, -90}) {
            this.button("snap" + a, a + "", sx, cy, 30, 16, "Snap rotation to " + a + " degrees", () -> {
               o.rotation = a;
               this.deck.markDirty();
            });
            sx += 33;
         }

         this.chip("flipH", "Flip H", sx + 4, cy, 44, o.flipH, "Mirror horizontally", () -> {
            o.flipH = !o.flipH;
            this.deck.markDirty();
         });
         this.chip("flipV", "Flip V", sx + 51, cy, 44, o.flipV, "Mirror vertically", () -> {
            o.flipV = !o.flipV;
            this.deck.markDirty();
         });
         cy += 20;
         this.chip("lockAsp", "Lock aspect", x, cy, 72, o.lockAspect, "Keep proportions when resizing (hold Shift to temporarily invert)", () -> {
            o.lockAspect = !o.lockAspect;
            this.deck.markDirty();
         });
         this.button("ctrH", "Center H", x + 76, cy, 52, 16, "Centre horizontally", () -> {
            o.cx = 0.5F;
            this.deck.markDirty();
         });
         this.button("ctrV", "Center V", x + 132, cy, 52, 16, "Centre vertically", () -> {
            o.cy = 0.5F;
            this.deck.markDirty();
         });
         cy += 24;
         cy = this.section("CROP (non-destructive)", x, cy, fw);
         this.slider("cL", "Left", x, cy, half, o.cropL * 100.0F, 0.0F, 90.0F, "%.0f%%", "Crop from the left", v -> {
            o.cropL = Math.min(v / 100.0F, 0.95F - o.cropR);
            this.cropChanged(o);
         });
         this.slider("cT", "Top", x + half + 8, cy, half, o.cropT * 100.0F, 0.0F, 90.0F, "%.0f%%", "Crop from the top", v -> {
            o.cropT = Math.min(v / 100.0F, 0.95F - o.cropB);
            this.cropChanged(o);
         });
         cy += 25;
         this.slider("cR", "Right", x, cy, half, o.cropR * 100.0F, 0.0F, 90.0F, "%.0f%%", "Crop from the right", v -> {
            o.cropR = Math.min(v / 100.0F, 0.95F - o.cropL);
            this.cropChanged(o);
         });
         this.slider("cB", "Bottom", x + half + 8, cy, half, o.cropB * 100.0F, 0.0F, 90.0F, "%.0f%%", "Crop from the bottom", v -> {
            o.cropB = Math.min(v / 100.0F, 0.95F - o.cropT);
            this.cropChanged(o);
         });
         cy += 25;
         this.button("cReset", "Reset crop", x, cy, 70, 16, "Remove all cropping", () -> {
            o.cropL = o.cropT = o.cropR = o.cropB = 0.0F;
            this.cropChanged(o);
         });
         cy += 24;
         cy = this.section("APPEARANCE", x, cy, fw);
         this.slider("opa", "Opacity", x, cy, half, o.opacity * 100.0F, 0.0F, 100.0F, "%.0f%%", "Overlay opacity", v -> {
            o.opacity = v / 100.0F;
            this.deck.markDirty();
         });
         this.slider("bri", "Brightness", x + half + 8, cy, half, o.brightness * 100.0F, 0.0F, 100.0F, "%.0f%%", "Dim the overlay (100% = original)", v -> {
            o.brightness = v / 100.0F;
            this.deck.markDirty();
         });
         cy += 25;
         this.chip("tintOn", "Tint", x, cy, 34, o.tintOn, "Multiply the overlay with a colour", () -> {
            o.tintOn = !o.tintOn;
            this.deck.markDirty();
         });
         this.swatches("tint", x + 42, cy + 1, o.tint, o.tintOn, col -> {
            o.tint = col;
            this.deck.markDirty();
         });
         cy += 24;
         cy = this.section("BORDER", x, cy, fw);
         this.chip("bNone", "None", x, cy, 36, o.borderMode == 0, "No border", () -> {
            o.borderMode = 0;
            this.deck.markDirty();
         });
         this.chip("bSolid", "Solid", x + 40, cy, 38, o.borderMode == 1, "Solid border", () -> {
            o.borderMode = 1;
            this.deck.markDirty();
         });
         this.chip("bGlow", "Glow", x + 82, cy, 36, o.glow, "Soft glow in the border colour", () -> {
            o.glow = !o.glow;
            this.deck.markDirty();
         });
         this.swatches("bcol", x + 126, cy + 1, o.borderColor, true, col -> {
            o.borderColor = col;
            this.deck.markDirty();
         });
         cy += 22;
         this.slider("bW", "Border width", x, cy, half, o.borderWidth, 1.0F, 16.0F, "%.0f px", "Border thickness", v -> {
            o.borderWidth = Math.round(v);
            this.deck.markDirty();
         });
         cy += 28;
         if (o.media instanceof VideoMedia v) {
            cy = this.section("VIDEO", x, cy, fw);
            this.chip("play", v.playing() ? "Pause" : "Play", x, cy, 44, v.playing(), "Play / pause", v::togglePlay);
            this.chip("loop", "Loop", x + 48, cy, 36, o.loop, "Loop playback", () -> {
               o.loop = !o.loop;
               v.setLoop(o.loop);
               this.deck.markDirty();
            });
            this.chip("auto", "Autoplay", x + 88, cy, 52, o.autoplay, "Start playing when you join a world", () -> {
               o.autoplay = !o.autoplay;
               this.deck.markDirty();
            });
            this.chip("pgp", "Pause w/ game", x + 144, cy, 76, o.pauseWithGame, "Pause the video while the game is paused", () -> {
               o.pauseWithGame = !o.pauseWithGame;
               this.deck.markDirty();
            });
            cy += 22;
            double pos = this.pendingSeek >= 0.0 ? this.pendingSeek : v.position();
            double dur = Math.max(0.1, v.duration());
            this.slider(
               "seek", "Seek  " + time(pos) + " / " + time(dur), x, cy, fw, (float)pos, 0.0F, (float)dur, "", "Drag to seek (applied on release)", val -> {
                  this.pendingSeek = val.floatValue();
                  this.seekTarget = v;
               }
            );
            cy += 25;
            int spx = x;

            for (float sp : new float[]{0.25F, 0.5F, 1.0F, 1.5F, 2.0F}) {
               this.chip(
                  "spd" + sp, (sp == 1.0F ? "1" : String.valueOf(sp)) + "x", spx, cy, 34, Math.abs(o.speed - sp) < 0.01F, "Playback speed " + sp + "x", () -> {
                     o.speed = sp;
                     v.setSpeed(sp);
                     this.deck.markDirty();
                  }
               );
               spx += 37;
            }

            cy += 20;
            this.txt("Audio is not supported in this version (video only).", x, cy, 9081251, 0.8F);
            cy += 18;
         }

         cy = this.section("ARRANGE", x, cy, fw);
         this.button("fwd", "Forward", x, cy, 50, 16, "Bring forward", () -> this.deck.moveZ(o, 1));
         this.button("back", "Backward", x + 54, cy, 54, 16, "Send backward", () -> this.deck.moveZ(o, -1));
         this.chip("lock", "Lock", x + 112, cy, 36, o.locked, "Lock position and size", () -> {
            o.locked = !o.locked;
            this.deck.markDirty();
         });
         this.chip("hide", "Hidden", x + 152, cy, 46, o.hidden, "Hide this overlay", () -> {
            o.hidden = !o.hidden;
            this.deck.markDirty();
         });
         cy += 20;
         this.button("dup", "Duplicate", x, cy, 56, 16, "Duplicate this overlay", () -> this.selected = this.deck.duplicate(o));
         boolean armed = System.currentTimeMillis() - this.deleteArmedAt < 2500L;
         this.button(
            "del",
            armed ? "Click to confirm" : "Delete",
            x + 60,
            cy,
            armed ? 84 : 46,
            16,
            "Delete this overlay (asks for a second click)",
            7023146,
            10501180,
            16777215,
            () -> {
               if (armed) {
                  int i = this.deck.cfg.overlays.indexOf(o);
                  this.deck.remove(o);
                  this.selected = this.deck.cfg.overlays.isEmpty()
                     ? null
                     : this.deck.cfg.overlays.get(Math.max(0, Math.min(i, this.deck.cfg.overlays.size() - 1)));
                  this.deleteArmedAt = 0L;
               } else {
                  this.deleteArmedAt = System.currentTimeMillis();
               }
            }
         );
         this.button("reload", "Reload", x + (armed ? 148 : 110), cy, 46, 16, "Reload the file from disk", () -> this.deck.reload(o));
         cy += 24;
         this.G.disableScissor();
         this.clipY1 = Integer.MIN_VALUE;
         this.clipY2 = Integer.MAX_VALUE;
         this.propContentH = cy - top;
         this.propScroll = Math.max(0.0F, Math.min(this.propScroll, (float)Math.max(0, this.propContentH - h + 4)));
         if (this.propContentH > h) {
            int bh = Math.max(14, h * h / this.propContentH);
            int by = y + (int)((h - bh) * (this.propScroll / Math.max(1.0F, (float)(this.propContentH - h + 4))));
            this.rr(x + w - 4, by, 3, bh, 1, this.c(16777215, 0.25F));
         }
      }
   }

   private void cropChanged(Overlay o) {
      if (o.lockAspect && o.media != null) {
         o.h = o.w * o.aspect();
      }

      this.deck.markDirty();
   }

   private static String time(double s) {
      int t = (int)Math.max(0.0, s);
      return String.format(Locale.ROOT, "%d:%02d", t / 60, t % 60);
   }

   private void outline(Overlay o, int rgb, float a, boolean handles) {
      int sw = this.width;
      int sh = this.height;
      int iw = Math.max(2, Math.round(o.w * sw));
      int ih = Math.max(2, Math.round(o.h * sw));
      int x0 = -iw / 2;
      int y0 = -ih / 2;
      Matrix3x2fStack pose = this.G.pose();
      pose.pushMatrix();
      pose.translate(o.cx * sw, o.cy * sh);
      pose.rotate((float)Math.toRadians(o.rotation));
      int col = this.c(rgb, a);
      this.G.fill(x0 - 1, y0 - 1, x0 + iw + 1, y0, col);
      this.G.fill(x0 - 1, y0 + ih, x0 + iw + 1, y0 + ih + 1, col);
      this.G.fill(x0 - 1, y0, x0, y0 + ih, col);
      this.G.fill(x0 + iw, y0, x0 + iw + 1, y0 + ih, col);
      if (handles && !o.locked) {
         for (int[] hd : HANDLES) {
            int hx = hd[0] * iw / 2;
            int hy = hd[1] * ih / 2;
            this.G.fill(hx - 3, hy - 3, hx + 3, hy + 3, this.c(0, 0.8F));
            this.G.fill(hx - 2, hy - 2, hx + 2, hy + 2, this.c(16777215, 1.0F));
         }
      }

      pose.popMatrix();
   }

   private void drawChrome(int mx, int my) {
      boolean overPanel = this.panelVisible && mx >= this.px && mx < this.px + this.pw && my >= this.py && my < this.py + this.ph;
      if (!overPanel && this.mode == DeckScreen.Mode.NONE) {
         Overlay h = this.pickOverlay(mx, my);
         if (h != null && h != this.selected) {
            this.outline(h, 16777215, 0.4F, false);
         }
      }

      if (this.selected != null && !this.selected.hidden) {
         this.outline(this.selected, this.accent & 16777215, 1.0F, true);
      }

      for (float gx : this.guideX) {
         this.G.fill(Math.round(gx), 0, Math.round(gx) + 1, this.height, this.c(this.accent, 0.85F));
      }

      for (float gy : this.guideY) {
         this.G.fill(0, Math.round(gy), this.width, Math.round(gy) + 1, this.c(this.accent, 0.85F));
      }
   }

   private void drawToasts() {
      int y = (this.panelVisible ? this.py + this.ph : this.height) - 34;

      for (Toasts.Toast t : Toasts.active()) {
         int w = this.font.width(t.msg()) + 14;
         int x = this.width / 2 - w / 2;
         this.rr(x, y, w, 14, 5, this.c(t.error() ? 8004387 : 2768218, 0.95F));
         this.txt(t.msg(), x + 7, y + 3, 16777215, 1.0F);
         y -= 17;
      }
   }

   private void drawTooltip(int mx, int my) {
      String t = this.font.plainSubstrByWidth(this.tip, 260);
      if (t.length() < this.tip.length()) {
         t = t + "...";
      }

      int w = this.font.width(t) + 10;
      int x = Math.min(mx + 10, this.width - w - 2);
      int y = Math.min(my + 14, this.height - 16);
      this.ga = 1.0F;
      this.rr(x, y, w, 14, 4, this.c(723984, 0.95F));
      this.txt(t, x + 5, y + 3, 15132910, 1.0F);
   }

   private void addFromField() {
      String t = this.field.getValue().trim();
      if (t.isEmpty()) {
         this.browse(null);
      } else {
         this.deck.addMedia(t);
         this.field.setValue("");
         lastField = "";
      }
   }

   private void browse(Overlay relinkTarget) {
      Runnable job = () -> {
         String r;
         try {
            r = FilePicker.pick();
         } catch (Throwable var4) {
            Toasts.push("File picker is not available here - paste the path instead.", true);
            return;
         }

         if (r != null && !r.isBlank()) {
            this.minecraft.execute(() -> {
               if (relinkTarget != null) {
                  this.deck.relink(relinkTarget, r);
               } else {
                  this.deck.addMedia(r);
               }
            });
         }
      };
      if (FilePicker.mustRunOnMainThread()) {
         job.run();
      } else {
         Thread t = new Thread(job, "OverlayDeck-Picker");
         t.setDaemon(true);
         t.start();
      }
   }

   @Override
   public void onFilesDrop(List<Path> paths) {
      for (Path p : paths) {
         this.deck.addMedia(p.toString());
      }
   }

   private Overlay pickOverlay(double mx, double my) {
      List<Overlay> l = this.deck.cfg.overlays;

      for (int i = l.size() - 1; i >= 0; i--) {
         Overlay o = l.get(i);
         if (!o.hidden) {
            float[] p = Geo.local(o, (float)mx, (float)my, this.width, this.height);
            if (Math.abs(p[0]) <= o.w * this.width / 2.0F && Math.abs(p[1]) <= o.h * this.width / 2.0F) {
               return o;
            }
         }
      }

      return null;
   }

   private void snap(Overlay o, float[] c) {
      this.guideX.clear();
      this.guideY.clear();
      float[] ex = Geo.extents(o, this.width);
      List<Float> tx = new ArrayList<>(List.of(0.0F, this.width / 2.0F, (float)this.width));
      List<Float> ty = new ArrayList<>(List.of(0.0F, this.height / 2.0F, (float)this.height));

      for (Overlay q : this.deck.cfg.overlays) {
         if (q != o && !q.hidden) {
            float[] qe = Geo.extents(q, this.width);
            float qx = q.cx * this.width;
            float qy = q.cy * this.height;
            tx.add(qx - qe[0]);
            tx.add(qx);
            tx.add(qx + qe[0]);
            ty.add(qy - qe[1]);
            ty.add(qy);
            ty.add(qy + qe[1]);
         }
      }

      float T = 6.0F;
      float bestX = 7.0F;
      float gx = 0.0F;
      float bestY = 7.0F;
      float gy = 0.0F;

      for (float own : new float[]{c[0] - ex[0], c[0], c[0] + ex[0]}) {
         for (float t : tx) {
            if (Math.abs(t - own) < Math.abs(bestX)) {
               bestX = t - own;
               gx = t;
            }
         }
      }

      for (float own : new float[]{c[1] - ex[1], c[1], c[1] + ex[1]}) {
         for (float txx : ty) {
            if (Math.abs(txx - own) < Math.abs(bestY)) {
               bestY = txx - own;
               gy = txx;
            }
         }
      }

      if (Math.abs(bestX) <= 6.0F) {
         c[0] += bestX;
         this.guideX.add(gx);
      }

      if (Math.abs(bestY) <= 6.0F) {
         c[1] += bestY;
         this.guideY.add(gy);
      }
   }

   private void doResize(Overlay o, double mx, double my) {
      float[] l = Geo.localAt(this.sCx, this.sCy, o.rotation, (float)mx, (float)my);
      float hw0 = this.sW / 2.0F;
      float hh0 = this.sH / 2.0F;
      float ax = -this.rhx * hw0;
      float ay = -this.rhy * hh0;
      float nw = this.sW;
      float nh = this.sH;
      if (this.rhx != 0) {
         nw = Math.max(8.0F, this.rhx * (l[0] - ax));
      }

      if (this.rhy != 0) {
         nh = Math.max(8.0F, this.rhy * (l[1] - ay));
      }

      if (o.lockAspect ^ this.shiftDown) {
         float ratio = this.sH / this.sW;
         if (this.rhx != 0 && this.rhy != 0) {
            float s = Math.max(nw / this.sW, nh / this.sH);
            nw = this.sW * s;
            nh = this.sH * s;
         } else if (this.rhx != 0) {
            nh = nw * ratio;
         } else {
            nw = nh / ratio;
         }
      }

      float lcx = this.rhx == 0 ? 0.0F : ax + this.rhx * nw / 2.0F;
      float lcy = this.rhy == 0 ? 0.0F : ay + this.rhy * nh / 2.0F;
      double r = Math.toRadians(o.rotation);
      double cs = Math.cos(r);
      double sn = Math.sin(r);
      o.cx = (this.sCx + (float)(lcx * cs - lcy * sn)) / this.width;
      o.cy = (this.sCy + (float)(lcx * sn + lcy * cs)) / this.height;
      o.w = nw / this.width;
      o.h = nh / this.width;
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
      if (!(this.anim < 0.95F) && !this.closing) {
         double mx = e.x();
         double my = e.y();
         if (e.button() != 0) {
            return super.mouseClicked(e, doubled);
         } else {
            for (int i = this.hits.size() - 1; i >= 0; i--) {
               DeckScreen.Hit h = this.hits.get(i);
               if (h.contains(mx, my)) {
                  this.field.setFocused(false);
                  this.pressedKey = h.key();
                  if (!h.silent()) {
                     this.sound();
                  }

                  h.click().run();
                  if (h.drag() != null) {
                     this.activeDrag = h;
                     h.drag().accept((float)mx);
                  }

                  return true;
               }
            }

            if (this.panelVisible && mx >= this.px && mx < this.px + this.pw && my >= this.py && my < this.py + this.ph) {
               super.mouseClicked(e, doubled);
               return true;
            } else {
               this.field.setFocused(false);
               if (this.selected != null && !this.selected.hidden && !this.selected.locked) {
                  float[] p = Geo.local(this.selected, (float)mx, (float)my, this.width, this.height);
                  float hw = this.selected.w * this.width / 2.0F;
                  float hh = this.selected.h * this.width / 2.0F;

                  for (int[] hd : HANDLES) {
                     if (Math.abs(p[0] - hd[0] * hw) <= 6.0F && Math.abs(p[1] - hd[1] * hh) <= 6.0F) {
                        this.mode = DeckScreen.Mode.RESIZE;
                        this.rhx = hd[0];
                        this.rhy = hd[1];
                        this.sCx = this.selected.cx * this.width;
                        this.sCy = this.selected.cy * this.height;
                        this.sW = this.selected.w * this.width;
                        this.sH = this.selected.h * this.width;
                        this.deck.dragging = true;
                        return true;
                     }
                  }
               }

               Overlay o = this.pickOverlay(mx, my);
               if (o != null) {
                  this.selected = o;
                  if (!o.locked) {
                     this.mode = DeckScreen.Mode.MOVE;
                     this.grabDx = (float)mx - o.cx * this.width;
                     this.grabDy = (float)my - o.cy * this.height;
                     this.deck.dragging = true;
                  }

                  return true;
               } else {
                  return true;
               }
            }
         }
      } else {
         return true;
      }
   }

   @Override
   public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
      if (this.activeDrag != null && this.activeDrag.drag() != null) {
         this.activeDrag.drag().accept((float)e.x());
         return true;
      } else if (this.selected != null && this.mode == DeckScreen.Mode.MOVE) {
         float[] c = new float[]{(float)e.x() - this.grabDx, (float)e.y() - this.grabDy};
         if (this.deck.cfg.snap && !this.shiftDown) {
            this.snap(this.selected, c);
         } else {
            this.guideX.clear();
            this.guideY.clear();
         }

         this.selected.cx = c[0] / this.width;
         this.selected.cy = c[1] / this.height;
         return true;
      } else if (this.selected != null && this.mode == DeckScreen.Mode.RESIZE) {
         this.doResize(this.selected, e.x(), e.y());
         return true;
      } else {
         return super.mouseDragged(e, dx, dy);
      }
   }

   @Override
   public boolean mouseReleased(MouseButtonEvent e) {
      if (this.pendingSeek >= 0.0 && this.seekTarget != null) {
         this.seekTarget.seek(this.pendingSeek);
      }

      this.pendingSeek = -1.0;
      this.seekTarget = null;
      this.activeDrag = null;
      this.pressedKey = null;
      if (this.mode != DeckScreen.Mode.NONE) {
         this.deck.markDirty();
      }

      this.mode = DeckScreen.Mode.NONE;
      this.deck.dragging = false;
      this.guideX.clear();
      this.guideY.clear();
      return super.mouseReleased(e);
   }

   @Override
   public boolean mouseScrolled(double mx, double my, double sx, double sy) {
      if (this.panelVisible && mx >= this.px && mx < this.px + this.pw && my >= this.py && my < this.py + this.ph) {
         if (mx < this.px + 8 + 156 + 4) {
            this.listScroll -= (float)sy * 24.0F;
         } else {
            this.propScroll -= (float)sy * 24.0F;
         }

         return true;
      } else {
         Overlay o = this.pickOverlay(mx, my);
         if (o != null && !o.locked) {
            this.selected = o;
            float f = (float)Math.pow(1.07, sy);
            o.w = Math.max(0.02F, Math.min(2.0F, o.w * f));
            o.h = Math.max(0.02F, Math.min(2.0F, o.h * f));
            this.deck.markDirty();
            return true;
         } else {
            return super.mouseScrolled(mx, my, sx, sy);
         }
      }
   }

   @Override
   public boolean keyPressed(KeyEvent e) {
      int key = e.key();
      if (key == 340 || key == 344) {
         this.shiftDown = true;
      }

      if (this.field.isFocused()) {
         if (key == 256) {
            this.field.setFocused(false);
            return true;
         } else if (key != 257 && key != 335) {
            return super.keyPressed(e);
         } else {
            this.addFromField();
            return true;
         }
      } else if (key == 256 || key == KeyMappingHelper.getBoundKeyOf(OverlayDeckClient.OPEN_KEY).getValue()) {
         this.onClose();
         return true;
      } else if (key == 258) {
         this.panelVisible = !this.panelVisible;
         return true;
      } else {
         if (this.selected != null && !this.selected.locked) {
            float step = this.shiftDown ? 10.0F : 1.0F;
            float dx = 0.0F;
            float dy = 0.0F;
            if (key == 263) {
               dx = -step;
            } else if (key == 262) {
               dx = step;
            } else if (key == 265) {
               dy = -step;
            } else if (key == 264) {
               dy = step;
            }

            if (dx != 0.0F || dy != 0.0F) {
               this.selected.cx = this.selected.cx + dx / this.width;
               this.selected.cy = this.selected.cy + dy / this.height;
               this.deck.markDirty();
               return true;
            }
         }

         return super.keyPressed(e);
      }
   }

   @Override
   public boolean keyReleased(KeyEvent e) {
      if (e.key() == 340 || e.key() == 344) {
         this.shiftDown = false;
      }

      return super.keyReleased(e);
   }

   private record Hit(int x, int y, int w, int h, int clipY1, int clipY2, String key, Runnable click, Consumer<Float> drag, boolean silent) {
      boolean contains(double mx, double my) {
         return mx >= this.x && mx < this.x + this.w && my >= this.y && my < this.y + this.h && my >= this.clipY1 && my < this.clipY2;
      }
   }

   private static enum Mode {
      NONE,
      MOVE,
      RESIZE;
   }
}
