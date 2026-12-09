package dev.overlaydeck.media;

import java.util.List;

/** Decoded image data (background thread product). Pixels are ARGB. */
public record MediaFrames(int width, int height, List<int[]> frames, int[] delaysMs) {
    public boolean animated() {
        return frames.size() > 1;
    }
}
