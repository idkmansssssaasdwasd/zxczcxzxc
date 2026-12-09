package dev.overlaydeck.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.overlaydeck.Deck;
import dev.overlaydeck.model.Overlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** Draws overlays with the 1.21.11 GuiGraphics API (2D matrix stack + RenderPipelines.GUI_TEXTURED). */
public final class OverlayRenderer {
    private static final RenderPipeline PIPE = RenderPipelines.GUI_TEXTURED;

    private OverlayRenderer() {}

    /** HUD element callback. `above` says which of the two registered HUD layers is calling. */
    public static void renderHud(GuiGraphics g, DeltaTracker dt, boolean above) {
        Deck d = Deck.I;
        if (d.cfg.globalHidden || d.cfg.aboveHud != above) return;
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        for (Overlay o : d.cfg.overlays) {
            if (o.hidden) continue;
            d.ensureLoaded(o);
            if (o.media != null) o.media.tick();
            draw(g, o, sw, sh);
        }
    }

    private static int argb(float a, int rgb) {
        return ((int) (Math.max(0, Math.min(1, a)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    public static void draw(GuiGraphics g, Overlay o, int sw, int sh) {
        Minecraft mc = Minecraft.getInstance();
        int iw = Math.max(2, Math.round(o.w * sw)), ih = Math.max(2, Math.round(o.h * sw));
        int x0 = -iw / 2, y0 = -ih / 2;

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(o.cx * sw, o.cy * sh);
        pose.rotate((float) Math.toRadians(o.rotation));
        pose.scale(o.flipH ? -1f : 1f, o.flipV ? -1f : 1f);

        if (o.glow) { // stacked translucent rects, outermost first -> soft falloff
            for (int i = 9; i >= 1; i--) g.fill(x0 - i, y0 - i, x0 + iw + i, y0 + ih + i, argb(0.085f * o.opacity, o.borderColor));
        }

        Identifier tex = o.media == null ? null : o.media.texture();
        if (tex != null) {
            int tw = o.media.width(), th = o.media.height();
            float u = o.cropL * tw, v = o.cropT * th;
            int rw = Math.max(1, Math.round(tw * (1f - o.cropL - o.cropR)));
            int rh = Math.max(1, Math.round(th * (1f - o.cropT - o.cropB)));
            float b = Math.max(0f, Math.min(1f, o.brightness));
            int r = (int) (255 * b), gg = r, bl = r;
            if (o.tintOn) {
                r = r * ((o.tint >> 16) & 255) / 255;
                gg = gg * ((o.tint >> 8) & 255) / 255;
                bl = bl * (o.tint & 255) / 255;
            }
            int color = argb(o.opacity, (r << 16) | (gg << 8) | bl);
            g.blit(PIPE, tex, x0, y0, u, v, iw, ih, rw, rh, tw, th, color);
        } else {
            g.fill(x0, y0, x0 + iw, y0 + ih, argb(0.8f * o.opacity, 0x14161C));
            String msg = o.status == null || Overlay.LOADING.equals(o.status) ? "Loading..."
                    : Overlay.MISSING.equals(o.status) ? "Missing file" : "Failed to load";
            if (iw > 50) g.drawCenteredString(mc.font, msg, 0, -4, argb(o.opacity, 0xC0C4CC));
        }

        if (o.borderMode == 1) {
            int bw = Math.max(1, o.borderWidth), c = argb(o.opacity, o.borderColor);
            g.fill(x0 - bw, y0 - bw, x0 + iw + bw, y0, c);
            g.fill(x0 - bw, y0 + ih, x0 + iw + bw, y0 + ih + bw, c);
            g.fill(x0 - bw, y0, x0, y0 + ih, c);
            g.fill(x0 + iw, y0, x0 + iw + bw, y0 + ih, c);
        }
        pose.popMatrix();
    }
}
