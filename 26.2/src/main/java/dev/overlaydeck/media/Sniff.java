package dev.overlaydeck.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/** Works out whether a file is an image or a video by looking at its first bytes, then its extension. */
public final class Sniff {
   /** Every container FFmpeg is happy to open (used when the header is not recognisable). */
   public static final Set<String> VIDEO_EXT = Set.of(
      ".mp4", ".m4v", ".mov", ".qt", ".mkv", ".webm", ".avi", ".wmv", ".asf", ".flv", ".f4v",
      ".ts", ".m2ts", ".mts", ".mpg", ".mpeg", ".mpe", ".vob", ".3gp", ".3g2", ".ogv", ".ogm", ".mxf", ".divx"
   );

   private Sniff() {
   }

   private static byte[] head(Path p) throws IOException {
      byte[] b = new byte[16];

      int n;
      try (InputStream in = Files.newInputStream(p)) {
         n = in.readNBytes(b, 0, 16);
      }

      if (n < 16) {
         byte[] c = new byte[16];
         System.arraycopy(b, 0, c, 0, n);
         return c;
      }

      return b;
   }

   private static boolean at(byte[] b, int off, String s) {
      for (int i = 0; i < s.length(); i++) {
         if (b[off + i] != (byte)s.charAt(i)) {
            return false;
         }
      }

      return true;
   }

   public static String ext(Path p) {
      String name = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
      int dot = name.lastIndexOf('.');
      return dot < 0 ? "" : name.substring(dot);
   }

   public static Kind kind(Path p) throws IOException {
      byte[] b = head(p);
      if ((b[0] & 255) == 137 && at(b, 1, "PNG")) {
         return Kind.IMAGE;
      } else if ((b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255) {
         return Kind.IMAGE;
      } else if (at(b, 0, "GIF8")) {
         return Kind.IMAGE;
      } else if (at(b, 0, "RIFF") && at(b, 8, "WEBP")) {
         return Kind.IMAGE;
      } else if (at(b, 0, "BM") && ext(p).equals(".bmp")) {
         return Kind.IMAGE;
      }

      // Video containers
      if (at(b, 4, "ftyp") || at(b, 4, "moov") || at(b, 4, "mdat") || at(b, 4, "free") || at(b, 4, "wide") || at(b, 4, "skip") || at(b, 4, "pnot")) {
         return Kind.VIDEO; // MP4 / MOV / M4V / 3GP (any brand)
      } else if ((b[0] & 255) == 0x1A && (b[1] & 255) == 0x45 && (b[2] & 255) == 0xDF && (b[3] & 255) == 0xA3) {
         return Kind.VIDEO; // Matroska / WebM
      } else if (at(b, 0, "RIFF") && at(b, 8, "AVI ")) {
         return Kind.VIDEO;
      } else if (at(b, 0, "FLV")) {
         return Kind.VIDEO;
      } else if (at(b, 0, "OggS") && VIDEO_EXT.contains(ext(p))) {
         return Kind.VIDEO;
      } else if ((b[0] & 255) == 0x30 && (b[1] & 255) == 0x26 && (b[2] & 255) == 0xB2 && (b[3] & 255) == 0x75) {
         return Kind.VIDEO; // ASF / WMV
      }

      String e = ext(p);
      if (VIDEO_EXT.contains(e)) {
         return Kind.VIDEO;
      } else {
         return e.equals(".bmp") ? Kind.IMAGE : Kind.UNSUPPORTED;
      }
   }

   /** Best extension for a downloaded file whose name is unknown. */
   public static String extension(Path p) throws IOException {
      byte[] b = head(p);
      if ((b[0] & 255) == 137 && at(b, 1, "PNG")) {
         return ".png";
      } else if ((b[0] & 255) == 255 && (b[1] & 255) == 216) {
         return ".jpg";
      } else if (at(b, 0, "GIF8")) {
         return ".gif";
      } else if (at(b, 0, "RIFF") && at(b, 8, "WEBP")) {
         return ".webp";
      } else if (at(b, 4, "ftyp")) {
         return at(b, 8, "qt  ") ? ".mov" : ".mp4";
      } else if ((b[0] & 255) == 0x1A && (b[1] & 255) == 0x45) {
         return ".mkv";
      } else if (at(b, 0, "RIFF") && at(b, 8, "AVI ")) {
         return ".avi";
      } else {
         return ".bin";
      }
   }

   public enum Kind {
      IMAGE,
      VIDEO,
      UNSUPPORTED;
   }
}
