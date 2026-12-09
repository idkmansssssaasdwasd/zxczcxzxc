package dev.overlaydeck.render;

import dev.overlaydeck.model.Overlay;

/** Geometry helpers. Screen units are GUI-scaled pixels. */
public final class Geo {
    private Geo() {}

    /** Point relative to overlay centre, rotated into the overlay's own axes (flip ignored: the rect is symmetric). */
    public static float[] local(Overlay o, float mx, float my, int sw, int sh) {
        return localAt(o.cx * sw, o.cy * sh, o.rotation, mx, my);
    }

    public static float[] localAt(float cx, float cy, float rotDeg, float mx, float my) {
        double r = -Math.toRadians(rotDeg), c = Math.cos(r), s = Math.sin(r);
        float dx = mx - cx, dy = my - cy;
        return new float[] {(float) (dx * c - dy * s), (float) (dx * s + dy * c)};
    }

    /** Half extents of the axis-aligned bounding box of the rotated overlay. */
    public static float[] extents(Overlay o, int sw) {
        float hw = o.w * sw / 2f, hh = o.h * sw / 2f;
        double r = Math.toRadians(o.rotation), c = Math.abs(Math.cos(r)), s = Math.abs(Math.sin(r));
        return new float[] {(float) (c * hw + s * hh), (float) (s * hw + c * hh)};
    }
}
