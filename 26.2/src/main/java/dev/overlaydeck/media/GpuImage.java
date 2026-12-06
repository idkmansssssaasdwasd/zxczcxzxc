package dev.overlaydeck.media;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

public final class GpuImage {
   public final Identifier id;
   public final int width;
   public final int height;
   private final DynamicTexture tex;
   private final NativeImage img;
   private boolean closed;

   public GpuImage(int w, int h) {
      this.width = w;
      this.height = h;
      this.id = Identifier.fromNamespaceAndPath("overlaydeck", "media/" + UUID.randomUUID());
      this.img = new NativeImage(w, h, true);
      this.tex = new DynamicTexture(() -> "overlaydeck media", this.img);
      Minecraft.getInstance().getTextureManager().register(this.id, this.tex);
   }

   /** Uploads packed ARGB pixels (row-major). */
   public void upload(int[] argb) {
      if (!this.closed && argb.length >= this.width * this.height) {
         int i = 0;

         for (int y = 0; y < this.height; y++) {
            for (int x = 0; x < this.width; x++) {
               this.img.setPixel(x, y, argb[i++]);
            }
         }

         this.tex.upload();
      }
   }

   public void close() {
      if (!this.closed) {
         this.closed = true;
         Minecraft.getInstance().getTextureManager().release(this.id);
      }
   }
}
