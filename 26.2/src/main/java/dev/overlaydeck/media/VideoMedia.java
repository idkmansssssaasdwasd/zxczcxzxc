package dev.overlaydeck.media;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Path;
import net.minecraft.resources.Identifier;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;

/**
 * Plays any video FFmpeg can open (MP4 / MOV / MKV / WebM / AVI ... with H.264, H.265, VP8, VP9, AV1, MPEG-4, ProRes ...).
 * Decoding runs on its own thread; frames are converted to ARGB and uploaded on the render thread in {@link #tick()}.
 * Audio is ignored.
 */
public final class VideoMedia extends Media {
   private static final int MAX_DIM = 1280;
   private final Path path;
   private final Thread thread;
   private final Object lock = new Object();
   private volatile boolean closed;
   private volatile boolean eof;
   private volatile String error;
   private volatile boolean paused;
   private volatile boolean suspended;
   private volatile boolean loop;
   private volatile double speed;
   private volatile double seekReq = -1.0;
   private volatile double position;
   private volatile double duration;
   private volatile int outW;
   private volatile int outH;
   private int[] front;
   private int[] spare;
   private boolean fresh;
   private GpuImage gpu;

   public VideoMedia(Path path, boolean loop, double speed, boolean startPaused) {
      this.path = path;
      this.loop = loop;
      this.speed = speed;
      this.paused = startPaused;
      this.thread = new Thread(this::run, "OverlayDeck-Video");
      this.thread.setDaemon(true);
      this.thread.start();
   }

   @Override
   public boolean isVideo() {
      return true;
   }

   public boolean playing() {
      return !this.paused && !this.eof;
   }

   public void play() {
      if (this.eof) {
         this.seek(0.0);
      }

      this.paused = false;
   }

   public void pause() {
      this.paused = true;
   }

   public void togglePlay() {
      if (this.playing()) {
         this.pause();
      } else {
         this.play();
      }
   }

   public void seek(double sec) {
      this.seekReq = Math.max(0.0, sec);
   }

   public void setLoop(boolean l) {
      this.loop = l;
   }

   public void setSpeed(double s) {
      this.speed = s;
   }

   public double position() {
      return this.position;
   }

   public double duration() {
      return this.duration;
   }

   public String error() {
      return this.error;
   }

   @Override
   public void setSuspended(boolean s) {
      this.suspended = s;
   }

   @Override
   public int width() {
      return this.outW;
   }

   @Override
   public int height() {
      return this.outH;
   }

   @Override
   public Identifier texture() {
      return this.gpu == null ? null : this.gpu.id;
   }

   @Override
   public void tick() {
      int[] f;
      int fw;
      int fh;
      synchronized (this.lock) {
         if (!this.fresh) {
            return;
         }

         f = this.front;
         this.front = null;
         this.fresh = false;
         fw = this.outW;
         fh = this.outH;
      }

      if (f != null) {
         if (this.gpu == null || this.gpu.width != fw || this.gpu.height != fh) {
            if (this.gpu != null) {
               this.gpu.close();
            }

            this.gpu = new GpuImage(fw, fh);
         }

         this.gpu.upload(f);
         synchronized (this.lock) {
            if (this.spare == null) {
               this.spare = f;
            }
         }
      }
   }

   @Override
   public void close() {
      this.closed = true;
      this.thread.interrupt();
      if (this.gpu != null) {
         this.gpu.close();
      }

      this.gpu = null;
   }

   private static FFmpegFrameGrabber open(Path p, int w, int h) throws Exception {
      FFmpegFrameGrabber g = new FFmpegFrameGrabber(p.toFile());
      g.setPixelFormat(avutil.AV_PIX_FMT_BGRA); // FFmpeg converts any source format (8/10-bit, HDR, 4:2:2 ...) for us
      if (w > 0 && h > 0) {
         g.setImageWidth(w);
         g.setImageHeight(h);
      }

      g.setVideoOption("threads", "auto");
      g.start();
      return g;
   }

   private void run() {
      FFmpegFrameGrabber grab = null;

      try {
         avutil.av_log_set_level(avutil.AV_LOG_ERROR);
         grab = open(this.path, 0, 0);
         int sw = grab.getImageWidth();
         int sh = grab.getImageHeight();
         if (sw <= 0 || sh <= 0) {
            throw new IOException("no video track found in this file");
         }

         int big = Math.max(sw, sh);
         if (big > MAX_DIM) {
            // Big source: let FFmpeg downscale while decoding (much cheaper than converting 4K frames ourselves).
            double k = (double)MAX_DIM / big;
            int tw = Math.max(2, (int)Math.round(sw * k) & ~1);
            int th = Math.max(2, (int)Math.round(sh * k) & ~1);
            grab.stop();
            grab.release();
            grab = open(this.path, tw, th);
         }

         long len = grab.getLengthInTime();
         this.duration = len > 0L ? len / 1.0E6 : 0.0;
         double clock = 0.0;
         long last = System.nanoTime();
         boolean showNext = true;
         Frame pending = null;
         double pendingPts = 0.0;

         while (!this.closed) {
            double s = this.seekReq;
            if (s >= 0.0) {
               this.seekReq = -1.0;
               double target = this.duration > 0.1 ? Math.min(s, this.duration - 0.05) : s;
               grab.setTimestamp((long)(Math.max(0.0, target) * 1.0E6));
               clock = s;
               pending = null;
               showNext = true;
               this.eof = false;
               last = System.nanoTime();
            }

            long now = System.nanoTime();
            boolean playing = !this.paused && !this.suspended && !this.eof;
            if (playing) {
               clock += (now - last) / 1.0E9 * this.speed;
            }

            last = now;
            if (!playing && !showNext) {
               Thread.sleep(15L);
            } else {
               if (pending == null) {
                  Frame f = grab.grabImage();
                  if (f == null || f.image == null) {
                     if (this.loop) {
                        grab.setTimestamp(0L);
                        clock = 0.0;
                        last = System.nanoTime();
                        showNext = true;
                     } else {
                        this.eof = true;
                        this.paused = true;
                        this.position = this.duration;
                     }

                     continue;
                  }

                  pending = f;
                  pendingPts = f.timestamp / 1.0E6;
               }

               if (!showNext && pendingPts > clock) {
                  Thread.sleep((long)Math.min(10.0, Math.max(1.0, (pendingPts - clock) * 1000.0 / Math.max(0.1, this.speed))));
               } else {
                  boolean tooLate = !showNext && clock - pendingPts > 0.2;
                  if (!tooLate) {
                     this.publish(pending);
                  }

                  this.position = pendingPts;
                  pending = null;
                  showNext = false;
               }
            }
         }
      } catch (InterruptedException var14) {
      } catch (Throwable var15) {
         if (!this.closed) {
            String m = var15.getMessage();
            this.error = "Cannot play this video: " + var15.getClass().getSimpleName() + (m == null ? "" : " - " + m);
         }
      } finally {
         if (grab != null) {
            try {
               grab.stop();
               grab.release();
            } catch (Throwable ignored) {
            }
         }
      }
   }

   private void publish(Frame fr) {
      int w = fr.imageWidth;
      int h = fr.imageHeight;
      if (w <= 0 || h <= 0 || fr.image == null || !(fr.image[0] instanceof ByteBuffer src)) {
         return;
      }

      int n = w * h;
      int[] buf;
      synchronized (this.lock) {
         buf = this.spare;
         this.spare = null;
      }

      if (buf == null || buf.length != n) {
         buf = new int[n];
      }

      // BGRA bytes read as little-endian ints are exactly 0xAARRGGBB.
      IntBuffer ib = src.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
      int strideInts = fr.imageStride / 4;
      for (int y = 0; y < h; y++) {
         ib.position(y * strideInts);
         ib.get(buf, y * w, w);
      }

      for (int i = 0; i < n; i++) {
         buf[i] |= 0xFF000000;
      }

      synchronized (this.lock) {
         if (this.front != null) {
            this.spare = this.front;
         }

         this.front = buf;
         this.fresh = true;
         this.outW = w;
         this.outH = h;
      }
   }
}
