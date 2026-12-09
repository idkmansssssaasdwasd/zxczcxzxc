package dev.overlaydeck.ui;

/** Tiny animation / colour helpers. */
public final class Anim {
    private Anim() {}

    public static float clamp01(float v) {
        return v < 0 ? 0 : Math.min(v, 1);
    }

    public static float easeOutCubic(float t) {
        float u = 1 - clamp01(t);
        return 1 - u * u * u;
    }

    /** Exponential-style approach; rate ~ dt * speed. */
    public static float approach(float cur, float target, float rate) {
        float d = target - cur;
        if (Math.abs(d) < 0.002f) return target;
        return cur + d * Math.min(1f, rate);
    }

    /** HSV (0..1 each) to 0xRRGGBB. */
    public static int hsv(float h, float s, float v) {
        int i = (int) Math.floor(h * 6);
        float f = h * 6 - i, p = v * (1 - s), q = v * (1 - f * s), t = v * (1 - (1 - f) * s);
        float r, g, b;
        switch (((i % 6) + 6) % 6) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    public static int lerpRgb(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
