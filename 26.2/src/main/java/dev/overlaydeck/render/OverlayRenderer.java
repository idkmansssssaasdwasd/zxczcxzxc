package dev.overlaydeck.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.overlaydeck.Deck;
import dev.overlaydeck.model.Overlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

public final class OverlayRenderer {
   private static final RenderPipeline PIPE = RenderPipelines.GUI_TEXTURED;

   private OverlayRenderer() {
   }

   public static void renderHud(GuiGraphicsExtractor g, DeltaTracker dt, boolean above) {
      Deck d = Deck.I;
      if (!d.cfg.globalHidden && d.cfg.aboveHud == above) {
         Minecraft mc = Minecraft.getInstance();
         int sw = mc.getWindow().getGuiScaledWidth();
         int sh = mc.getWindow().getGuiScaledHeight();

         for (Overlay o : d.cfg.overlays) {
            if (!o.hidden) {
               d.ensureLoaded(o);
               if (o.media != null) {
                  o.media.tick();
               }

               draw(g, o, sw, sh);
            }
         }
      }
   }

   private static int argb(float a, int rgb) {
      return (int)(Math.max(0.0F, Math.min(1.0F, a)) * 255.0F) << 24 | rgb & 16777215;
   }

   public static void draw(GuiGraphicsExtractor g, Overlay o, int sw, int sh) {
      Minecraft mc = Minecraft.getInstance();
      int iw = Math.max(2, Math.round(o.w * sw));
      int ih = Math.max(2, Math.round(o.h * sw));
      int x0 = -iw / 2;
      int y0 = -ih / 2;
      Matrix3x2fStack pose = g.pose();
      pose.pushMatrix();
      pose.translate(o.cx * sw, o.cy * sh);
      pose.rotate((float)Math.toRadians(o.rotation));
      pose.scale(o.flipH ? -1.0F : 1.0F, o.flipV ? -1.0F : 1.0F);
      if (o.glow) {
         for (int i = 9; i >= 1; i--) {
            g.fill(x0 - i, y0 - i, x0 + iw + i, y0 + ih + i, argb(0.085F * o.opacity, o.borderColor));
         }
      }

      Identifier tex = o.media == null ? null : o.media.texture();
      if (tex != null) {
         int tw = o.media.width();
         int th = o.media.height();
         float u = o.cropL * tw;
         float v = o.cropT * th;
         int rw = Math.max(1, Math.round(tw * (1.0F - o.cropL - o.cropR)));
         int rh = Math.max(1, Math.round(th * (1.0F - o.cropT - o.cropB)));
         float b = Math.max(0.0F, Math.min(1.0F, o.brightness));
         int r = (int)(255.0F * b);
         int gg = r;
         int bl = r;
         if (o.tintOn) {
            r = r * (o.tint >> 16 & 0xFF) / 255;
            gg = gg * (o.tint >> 8 & 0xFF) / 255;
            bl = bl * (o.tint & 0xFF) / 255;
         }

         int color = argb(o.opacity, r << 16 | gg << 8 | bl);
         g.blit(PIPE, tex, x0, y0, u, v, iw, ih, rw, rh, tw, th, color);
      } else {
         g.fill(x0, y0, x0 + iw, y0 + ih, argb(0.8F * o.opacity, 1316380));
         String msg = o.status != null && !"loading".equals(o.status) ? ("missing".equals(o.status) ? "Missing file" : "Failed to load") : "Loading...";
         if (iw > 50) {
            g.centeredText(mc.font, msg, 0, -4, argb(o.opacity, 12633292));
         }
      }

      if (o.borderMode == 1) {
         int bw = Math.max(1, o.borderWidth);
         int c = argb(o.opacity, o.borderColor);
         g.fill(x0 - bw, y0 - bw, x0 + iw + bw, y0, c);
         g.fill(x0 - bw, y0 + ih, x0 + iw + bw, y0 + ih + bw, c);
         g.fill(x0 - bw, y0, x0, y0 + ih, c);
         g.fill(x0 + iw, y0, x0 + iw + bw, y0 + ih, c);
      }

      pose.popMatrix();
   }
}
