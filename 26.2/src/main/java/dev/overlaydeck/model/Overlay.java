package dev.overlaydeck.model;

import dev.overlaydeck.media.Media;
import java.util.UUID;

public class Overlay {
   public static final String LOADING = "loading";
   public static final String READY = "ready";
   public static final String MISSING = "missing";
   public static final String ERROR = "error";
   public String id = UUID.randomUUID().toString();
   public String name = "Overlay";
   public String path = "";
   public String kind = "image";
   public float cx = 0.5F;
   public float cy = 0.5F;
   public float w = 0.25F;
   public float h = 0.15F;
   public boolean sized = false;
   public float cropL;
   public float cropT;
   public float cropR;
   public float cropB;
   public float rotation;
   public boolean flipH;
   public boolean flipV;
   public boolean lockAspect = true;
   public float opacity = 1.0F;
   public float brightness = 1.0F;
   public boolean tintOn;
   public int tint = 16777215;
   public int borderMode = 0;
   public int borderColor = 16777215;
   public int borderWidth = 2;
   public boolean glow;
   public boolean locked;
   public boolean hidden;
   public boolean loop = true;
   public boolean autoplay = true;
   public boolean pauseWithGame = true;
   public float speed = 1.0F;
   public transient Media media;
   public transient String status;
   public transient String error;
   public transient boolean deleted;

   public float aspect() {
      if (this.media != null && this.media.width() > 0 && this.media.height() > 0) {
         float cw = this.media.width() * (1.0F - this.cropL - this.cropR);
         float ch = this.media.height() * (1.0F - this.cropT - this.cropB);
         if (cw > 0.5F && ch > 0.5F) {
            return ch / cw;
         }
      }

      return this.h / Math.max(1.0E-4F, this.w);
   }
}
