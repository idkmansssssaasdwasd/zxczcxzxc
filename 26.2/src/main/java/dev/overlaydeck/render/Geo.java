package dev.overlaydeck.render;

import dev.overlaydeck.model.Overlay;

public final class Geo {
   private Geo() {
   }

   public static float[] local(Overlay o, float mx, float my, int sw, int sh) {
      return localAt(o.cx * sw, o.cy * sh, o.rotation, mx, my);
   }

   public static float[] localAt(float cx, float cy, float rotDeg, float mx, float my) {
      double r = -Math.toRadians(rotDeg);
      double c = Math.cos(r);
      double s = Math.sin(r);
      float dx = mx - cx;
      float dy = my - cy;
      return new float[]{(float)(dx * c - dy * s), (float)(dx * s + dy * c)};
   }

   public static float[] extents(Overlay o, int sw) {
      float hw = o.w * sw / 2.0F;
      float hh = o.h * sw / 2.0F;
      double r = Math.toRadians(o.rotation);
      double c = Math.abs(Math.cos(r));
      double s = Math.abs(Math.sin(r));
      return new float[]{(float)(c * hw + s * hh), (float)(s * hw + c * hh)};
   }
}
