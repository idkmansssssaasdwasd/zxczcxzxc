package dev.overlaydeck.ui;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

public final class Toasts {
   private static final List<Toasts.Toast> LIST = new ArrayList<>();

   private Toasts() {
   }

   public static void push(String msg, boolean error) {
      Minecraft.getInstance().execute(() -> {
         LIST.add(new Toasts.Toast(msg, error, System.currentTimeMillis() + 6000L));

         while (LIST.size() > 4) {
            LIST.remove(0);
         }
      });
   }

   public static List<Toasts.Toast> active() {
      long now = System.currentTimeMillis();
      LIST.removeIf(t -> t.expire() < now);
      return LIST;
   }

   public static void clear() {
      LIST.clear();
   }

   public record Toast(String msg, boolean error, long expire) {
   }
}
