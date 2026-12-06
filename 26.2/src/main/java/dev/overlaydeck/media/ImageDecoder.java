package dev.overlaydeck.media;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.spi.IIORegistry;
import javax.imageio.stream.ImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Node;

public final class ImageDecoder {
   private static final Logger LOG = LoggerFactory.getLogger("overlaydeck");
   private static final int MAX_SIDE = 4096;
   private static final long MAX_GIF_PIXELS = 160000000L;
   private static boolean webpTried;

   private ImageDecoder() {
   }

   private static synchronized void registerWebp() {
      if (!webpTried) {
         webpTried = true;

         try {
            ImageIO.setUseCache(false);
            IIORegistry.getDefaultInstance().registerServiceProvider(new WebPImageReaderSpi());
         } catch (Throwable var1) {
            LOG.warn("WEBP plugin could not be registered", var1);
         }
      }
   }

   public static MediaFrames decode(Path p) throws IOException {
      registerWebp();

      MediaFrames var8;
      try (ImageInputStream in = ImageIO.createImageInputStream(p.toFile())) {
         if (in == null) {
            throw new IOException("Cannot open file");
         }

         Iterator<ImageReader> it = ImageIO.getImageReaders(in);
         if (!it.hasNext()) {
            throw new IOException("Unsupported or corrupt image (WEBP plugin may be missing)");
         }

         ImageReader r = it.next();

         try {
            r.setInput(in, false, false);
            if ("gif".equalsIgnoreCase(r.getFormatName())) {
               return gif(r);
            }

            BufferedImage bi = r.read(0);
            int w = bi.getWidth();
            int h = bi.getHeight();
            int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
            var8 = scaleDown(new MediaFrames(w, h, List.of(px), new int[]{1000}));
         } finally {
            r.dispose();
         }
      }

      return var8;
   }

   private static MediaFrames scaleDown(MediaFrames f) {
      int w = f.width();
      int h = f.height();
      if (w <= 4096 && h <= 4096) {
         return f;
      } else {
         double s = 4096.0 / Math.max(w, h);
         int nw = Math.max(1, (int)(w * s));
         int nh = Math.max(1, (int)(h * s));
         int[] src = f.frames().get(0);
         int[] dst = new int[nw * nh];

         for (int y = 0; y < nh; y++) {
            int sy = Math.min(h - 1, (int)(y / s));

            for (int x = 0; x < nw; x++) {
               dst[y * nw + x] = src[sy * w + Math.min(w - 1, (int)(x / s))];
            }
         }

         return new MediaFrames(nw, nh, List.of(dst), new int[]{1000});
      }
   }

   private static Node child(Node parent, String name) {
      if (parent == null) {
         return null;
      } else {
         for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (name.equals(n.getNodeName())) {
               return n;
            }
         }

         return null;
      }
   }

   private static String attr(Node n, String name) {
      if (n != null && n.getAttributes() != null) {
         Node a = n.getAttributes().getNamedItem(name);
         return a == null ? null : a.getNodeValue();
      } else {
         return null;
      }
   }

   private static int attrInt(Node n, String name, int def) {
      try {
         String s = attr(n, name);
         return s == null ? def : Integer.parseInt(s);
      } catch (NumberFormatException var4) {
         return def;
      }
   }

   private static MediaFrames gif(ImageReader r) throws IOException {
      int n = r.getNumImages(true);
      int cw = 0;
      int ch = 0;
      IIOMetadata sm = r.getStreamMetadata();
      if (sm != null) {
         Node lsd = child(sm.getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
         cw = attrInt(lsd, "logicalScreenWidth", 0);
         ch = attrInt(lsd, "logicalScreenHeight", 0);
      }

      if (cw <= 0 || ch <= 0) {
         BufferedImage f0 = r.read(0);
         cw = f0.getWidth();
         ch = f0.getHeight();
      }

      if ((long)cw * ch * n > 160000000L) {
         throw new IOException("GIF is too large (" + n + " frames of " + cw + "x" + ch + ")");
      } else {
         List<int[]> frames = new ArrayList<>(n);
         int[] delays = new int[n];
         int[] canvas = new int[cw * ch];

         for (int i = 0; i < n; i++) {
            BufferedImage fr = r.read(i);
            Node root = r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
            Node desc = child(root, "ImageDescriptor");
            Node gce = child(root, "GraphicControlExtension");
            int lx = attrInt(desc, "imageLeftPosition", 0);
            int ty = attrInt(desc, "imageTopPosition", 0);
            int delay = attrInt(gce, "delayTime", 10) * 10;
            if (delay <= 10) {
               delay = 100;
            }

            delays[i] = delay;
            String disposal = attr(gce, "disposalMethod");
            int[] before = "restoreToPrevious".equals(disposal) ? (int[])canvas.clone() : null;
            int fw = fr.getWidth();
            int fh = fr.getHeight();
            int[] px = fr.getRGB(0, 0, fw, fh, null, 0, fw);

            for (int y = 0; y < fh; y++) {
               int dy = ty + y;
               if (dy >= 0 && dy < ch) {
                  for (int x = 0; x < fw; x++) {
                     int dx = lx + x;
                     if (dx >= 0 && dx < cw) {
                        int c = px[y * fw + x];
                        if (c >>> 24 != 0) {
                           canvas[dy * cw + dx] = c;
                        }
                     }
                  }
               }
            }

            frames.add((int[])canvas.clone());
            if (!"restoreToBackgroundColor".equals(disposal)) {
               if (before != null) {
                  canvas = before;
               }
            } else {
               for (int yx = 0; yx < fh; yx++) {
                  int dy = ty + yx;
                  if (dy >= 0 && dy < ch) {
                     for (int xx = 0; xx < fw; xx++) {
                        int dx = lx + xx;
                        if (dx >= 0 && dx < cw) {
                           canvas[dy * cw + dx] = 0;
                        }
                     }
                  }
               }
            }
         }

         return new MediaFrames(cw, ch, frames, delays);
      }
   }
}
