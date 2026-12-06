package dev.overlaydeck.media;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

public final class FilePicker {
   private FilePicker() {
   }

   public static boolean mustRunOnMainThread() {
      return System.getProperty("os.name", "").toLowerCase().contains("mac");
   }

   private static final String[] EXT = {
      "png", "jpg", "jpeg", "gif", "webp", "bmp",
      "mp4", "m4v", "mov", "mkv", "webm", "avi", "wmv", "flv", "ts", "m2ts", "mts", "mpg", "mpeg", "3gp", "ogv"
   };

   public static String pick() {
      // tinyfd matches patterns case-sensitively on some platforms, so offer lower- and upper-case.
      String[] patterns = new String[EXT.length * 2];
      for (int i = 0; i < EXT.length; i++) {
         patterns[i * 2] = "*." + EXT[i];
         patterns[i * 2 + 1] = "*." + EXT[i].toUpperCase();
      }

      try (MemoryStack stack = MemoryStack.stackPush()) {
         PointerBuffer filters = stack.mallocPointer(patterns.length);

         for (String p : patterns) {
            filters.put(stack.UTF8(p));
         }

         filters.flip();
         return TinyFileDialogs.tinyfd_openFileDialog("Select an image or video", "", filters, "Images and videos", false);
      }
   }
}
