package dev.overlaydeck.media;

import net.minecraft.resources.Identifier;

public abstract class Media implements AutoCloseable {
   public abstract int width();

   public abstract int height();

   public abstract Identifier texture();

   public abstract void tick();

   public void setSuspended(boolean s) {
   }

   public boolean isVideo() {
      return false;
   }

   @Override
   public abstract void close();
}
