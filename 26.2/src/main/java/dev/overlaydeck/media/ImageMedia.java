package dev.overlaydeck.media;

import net.minecraft.resources.Identifier;

import java.util.List;

public final class ImageMedia extends Media {
   private final int w;
   private final int h;
   private final int[] delays;
   private List<int[]> frames;
   private GpuImage gpu;
   private int idx;
   private long nextAt;
   private boolean suspended;
   private long suspendedAt;

   public ImageMedia(MediaFrames mf) {
      this.w = mf.width();
      this.h = mf.height();
      this.delays = mf.delaysMs();
      this.frames = mf.frames();
      this.gpu = new GpuImage(this.w, this.h);
      this.gpu.upload(this.frames.get(0));
      if (this.frames.size() > 1) {
         this.nextAt = System.currentTimeMillis() + this.delays[0];
      } else {
         this.frames = null;
      }
   }

   @Override
   public int width() {
      return this.w;
   }

   @Override
   public int height() {
      return this.h;
   }

   @Override
   public Identifier texture() {
      return this.gpu == null ? null : this.gpu.id;
   }

   @Override
   public void setSuspended(boolean s) {
      if (s != this.suspended) {
         this.suspended = s;
         if (s) {
            this.suspendedAt = System.currentTimeMillis();
         } else if (this.frames != null) {
            this.nextAt = this.nextAt + (System.currentTimeMillis() - this.suspendedAt);
         }
      }
   }

   @Override
   public void tick() {
      if (this.frames != null && this.gpu != null && !this.suspended) {
         long now = System.currentTimeMillis();
         if (now >= this.nextAt) {
            this.idx = (this.idx + 1) % this.frames.size();
            this.gpu.upload(this.frames.get(this.idx));
            this.nextAt = now + this.delays[this.idx];
         }
      }
   }

   @Override
   public void close() {
      if (this.gpu != null) {
         this.gpu.close();
      }

      this.gpu = null;
      this.frames = null;
   }
}
