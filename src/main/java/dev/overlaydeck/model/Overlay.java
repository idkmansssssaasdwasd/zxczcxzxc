package dev.overlaydeck.model;

import dev.overlaydeck.media.Media;
import java.util.UUID;

/** One overlay: persisted settings (public fields, Gson) + transient runtime state. */
public class Overlay {
    public static final String LOADING = "loading", READY = "ready", MISSING = "missing", ERROR = "error";

    public String id = UUID.randomUUID().toString();
    public String name = "Overlay";
    public String path = "";
    public String kind = "image"; // "image" | "video" (informational)

    // Geometry. cx/cy = centre as fraction of GUI width/height.
    // w/h = size as fraction of GUI WIDTH (so aspect ratio survives window resizes).
    public float cx = 0.5f, cy = 0.5f, w = 0.25f, h = 0.15f;
    public boolean sized = false; // true once the initial size was derived from the media

    // Non-destructive crop, fractions 0..1 removed from each side.
    public float cropL, cropT, cropR, cropB;

    public float rotation;
    public boolean flipH, flipV, lockAspect = true;

    public float opacity = 1f;
    public float brightness = 1f; // 0..1 (dims; multiplies colour)
    public boolean tintOn;
    public int tint = 0xFFFFFF;

    public int borderMode = 0; // 0 none, 1 solid
    public int borderColor = 0xFFFFFF;
    public int borderWidth = 2;
    public boolean glow;

    public boolean locked, hidden;

    // Video preferences
    public boolean loop = true, autoplay = true, pauseWithGame = true;
    public float speed = 1f;
    public boolean muted = false;   // sound on/off for this video
    public float volume = 0.5f;     // 0..1

    // ---- runtime only (never saved) ----
    public transient Media media;
    public transient String status;
    public transient String error;
    public transient boolean deleted;

    /** Height/width ratio (in pixels) of the visible (cropped) region. */
    public float aspect() {
        if (media != null && media.width() > 0 && media.height() > 0) {
            float cw = media.width() * (1f - cropL - cropR);
            float ch = media.height() * (1f - cropT - cropB);
            if (cw > 0.5f && ch > 0.5f) return ch / cw;
        }
        return h / Math.max(0.0001f, w);
    }
}
