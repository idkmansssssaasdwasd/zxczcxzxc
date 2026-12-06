package dev.overlaydeck.media;

import java.util.List;

public record MediaFrames(int width, int height, List<int[]> frames, int[] delaysMs) {
   public boolean animated() {
      return this.frames.size() > 1;
   }
}
