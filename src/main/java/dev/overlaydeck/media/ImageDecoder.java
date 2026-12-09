package dev.overlaydeck.media;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.spi.IIORegistry;
import javax.imageio.stream.ImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Node;

/** Decodes PNG/JPG/GIF/WEBP/BMP into ARGB int arrays. Runs on a background thread. */
public final class ImageDecoder {
    private static final Logger LOG = LoggerFactory.getLogger("overlaydeck");
    private static final int MAX_SIDE = 4096;
    private static final long MAX_GIF_PIXELS = 160_000_000L; // frames * w * h (~640 MB of ints)
    private static boolean webpTried;

    private ImageDecoder() {}

    private static synchronized void registerWebp() {
        if (webpTried) return;
        webpTried = true;
        try {
            ImageIO.setUseCache(false);
            IIORegistry.getDefaultInstance().registerServiceProvider(
                    new com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi());
        } catch (Throwable t) {
            LOG.warn("WEBP plugin could not be registered", t);
        }
    }

    public static MediaFrames decode(Path p) throws IOException {
        registerWebp();
        try (ImageInputStream in = ImageIO.createImageInputStream(p.toFile())) {
            if (in == null) throw new IOException("Cannot open file");
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) throw new IOException("Unsupported or corrupt image (WEBP plugin may be missing)");
            ImageReader r = it.next();
            try {
                r.setInput(in, false, false);
                if ("gif".equalsIgnoreCase(r.getFormatName())) return gif(r);
                BufferedImage bi = r.read(0);
                int w = bi.getWidth(), h = bi.getHeight();
                int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
                return scaleDown(new MediaFrames(w, h, List.of(px), new int[] {1000}));
            } finally {
                r.dispose();
            }
        }
    }

    /** Nearest-neighbour downscale of still images that exceed MAX_SIDE. */
    private static MediaFrames scaleDown(MediaFrames f) {
        int w = f.width(), h = f.height();
        if (w <= MAX_SIDE && h <= MAX_SIDE) return f;
        double s = (double) MAX_SIDE / Math.max(w, h);
        int nw = Math.max(1, (int) (w * s)), nh = Math.max(1, (int) (h * s));
        int[] src = f.frames().get(0), dst = new int[nw * nh];
        for (int y = 0; y < nh; y++) {
            int sy = Math.min(h - 1, (int) (y / s));
            for (int x = 0; x < nw; x++) dst[y * nw + x] = src[sy * w + Math.min(w - 1, (int) (x / s))];
        }
        return new MediaFrames(nw, nh, List.of(dst), new int[] {1000});
    }

    private static Node child(Node parent, String name) {
        if (parent == null) return null;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (name.equals(n.getNodeName())) return n;
        return null;
    }

    private static String attr(Node n, String name) {
        if (n == null || n.getAttributes() == null) return null;
        Node a = n.getAttributes().getNamedItem(name);
        return a == null ? null : a.getNodeValue();
    }

    private static int attrInt(Node n, String name, int def) {
        try {
            String s = attr(n, name);
            return s == null ? def : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Composes animated GIF frames (handles partial frames + disposal methods). */
    private static MediaFrames gif(ImageReader r) throws IOException {
        int n = r.getNumImages(true);
        int cw = 0, ch = 0;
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
        if ((long) cw * ch * n > MAX_GIF_PIXELS) throw new IOException("GIF is too large (" + n + " frames of " + cw + "x" + ch + ")");

        List<int[]> frames = new ArrayList<>(n);
        int[] delays = new int[n];
        int[] canvas = new int[cw * ch];
        for (int i = 0; i < n; i++) {
            BufferedImage fr = r.read(i);
            Node root = r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
            Node desc = child(root, "ImageDescriptor");
            Node gce = child(root, "GraphicControlExtension");
            int lx = attrInt(desc, "imageLeftPosition", 0), ty = attrInt(desc, "imageTopPosition", 0);
            int delay = attrInt(gce, "delayTime", 10) * 10;
            if (delay <= 10) delay = 100; // browsers treat tiny delays as 100 ms
            delays[i] = delay;
            String disposal = attr(gce, "disposalMethod");
            int[] before = "restoreToPrevious".equals(disposal) ? canvas.clone() : null;

            int fw = fr.getWidth(), fh = fr.getHeight();
            int[] px = fr.getRGB(0, 0, fw, fh, null, 0, fw);
            for (int y = 0; y < fh; y++) {
                int dy = ty + y;
                if (dy < 0 || dy >= ch) continue;
                for (int x = 0; x < fw; x++) {
                    int dx = lx + x;
                    if (dx < 0 || dx >= cw) continue;
                    int c = px[y * fw + x];
                    if ((c >>> 24) != 0) canvas[dy * cw + dx] = c;
                }
            }
            frames.add(canvas.clone());

            if ("restoreToBackgroundColor".equals(disposal)) {
                for (int y = 0; y < fh; y++) {
                    int dy = ty + y;
                    if (dy < 0 || dy >= ch) continue;
                    for (int x = 0; x < fw; x++) {
                        int dx = lx + x;
                        if (dx >= 0 && dx < cw) canvas[dy * cw + dx] = 0;
                    }
                }
            } else if (before != null) {
                canvas = before;
            }
        }
        return new MediaFrames(cw, ch, frames, delays);
    }
}
