package dev.overlaydeck;

import net.minecraft.client.Minecraft;

import dev.overlaydeck.config.ConfigStore;
import dev.overlaydeck.media.ImageDecoder;
import dev.overlaydeck.media.ImageMedia;
import dev.overlaydeck.media.Media;
import dev.overlaydeck.media.MediaFrames;
import dev.overlaydeck.media.Sniff;
import dev.overlaydeck.media.VideoMedia;
import dev.overlaydeck.model.DeckConfig;
import dev.overlaydeck.model.Overlay;
import dev.overlaydeck.ui.Toasts;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Deck {
   public static final Deck I = new Deck();
   private static final Logger LOG = LoggerFactory.getLogger("overlaydeck");
   public DeckConfig cfg = new DeckConfig();
   public Overlay lastAdded;
   public boolean dragging;
   private final ExecutorService exec = Executors.newFixedThreadPool(2, r -> {
      Thread t = new Thread(r, "OverlayDeck-Loader");
      t.setDaemon(true);
      return t;
   });
   private boolean dirty;
   private long dirtyAt;

   private Deck() {
   }

   public void load() {
      this.cfg = ConfigStore.load();

      for (Overlay o : this.cfg.overlays) {
         o.status = null;
         o.media = null;
      }
   }

   public void markDirty() {
      this.dirty = true;
      this.dirtyAt = System.currentTimeMillis();
   }

   public void save() {
      this.dirty = false;
      ConfigStore.save(this.cfg);
   }

   private static void post(Runnable r) {
      Minecraft.getInstance().execute(r);
   }

   public void ensureLoaded(Overlay o) {
      if (o.media == null && o.status == null && !o.deleted) {
         o.status = "loading";

         Path p;
         try {
            p = Path.of(o.path);
         } catch (Exception var4) {
            o.status = "missing";
            return;
         }

         this.exec.submit(() -> {
            try {
               if (!Files.isRegularFile(p)) {
                  post(() -> o.status = "missing");
                  return;
               }

               Sniff.Kind k = Sniff.kind(p);
               if (k == Sniff.Kind.VIDEO) {
                  post(() -> {
                     if (!o.deleted) {
                        try {
                           o.media = new VideoMedia(p, o.loop, o.speed, !o.autoplay);
                           o.kind = "video";
                           o.status = "ready";
                        } catch (Throwable var4x) {
                           this.fail(o, var4x);
                        }
                     }
                  });
               } else if (k == Sniff.Kind.IMAGE) {
                  MediaFrames f = ImageDecoder.decode(p);
                  post(() -> {
                     if (!o.deleted) {
                        try {
                           o.media = new ImageMedia(f);
                           o.kind = "image";
                           o.status = "ready";
                        } catch (Throwable var4x) {
                           this.fail(o, var4x);
                        }
                     }
                  });
               } else {
                  post(() -> this.fail(o, new IOException("Unsupported file type (use PNG, JPG, GIF, WEBP or a video file such as MP4, MOV, MKV, WEBM)")));
               }
            } catch (Throwable var5) {
               post(() -> this.fail(o, var5));
            }
         });
      }
   }

   private void fail(Overlay o, Throwable t) {
      if (!o.deleted) {
         String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
         o.status = "error";
         o.error = m;
         LOG.warn("Overlay '{}' failed: {}", o.name, m);
         Toasts.push(o.name + ": " + m, true);
      }
   }

   private void unload(Overlay o) {
      if (o.media != null) {
         o.media.close();
      }

      o.media = null;
      o.status = null;
      o.error = null;
   }

   public void reload(Overlay o) {
      this.unload(o);
      this.ensureLoaded(o);
   }

   public void relink(Overlay o, String newPath) {
      Path p = Path.of(newPath);
      if (!Files.isRegularFile(p)) {
         Toasts.push("File not found: " + newPath, true);
      } else {
         this.unload(o);
         o.path = p.toAbsolutePath().toString();
         o.sized = false;
         this.markDirty();
         this.ensureLoaded(o);
      }
   }

   public void addMedia(String src) {
      src = src.trim();
      if (src.length() > 1 && src.startsWith("\"") && src.endsWith("\"")) {
         src = src.substring(1, src.length() - 1);
      }

      if (!src.isEmpty()) {
         if (!src.startsWith("http://") && !src.startsWith("https://")) {
            Path p;
            try {
               p = Path.of(src);
            } catch (Exception var4) {
               Toasts.push("Not a valid path", true);
               return;
            }

            this.addFile(p, p.getFileName() == null ? "Overlay" : p.getFileName().toString());
         } else {
            String url = src;
            Toasts.push("Downloading...", false);
            this.exec.submit(() -> {
               try {
                  Path f = download(url);
                  post(() -> this.addFile(f, nameFromUrl(url)));
               } catch (Throwable var3) {
                  Toasts.push("Download failed: " + (var3.getMessage() == null ? var3.getClass().getSimpleName() : var3.getMessage()), true);
               }
            });
         }
      }
   }

   private void addFile(Path p, String name) {
      if (!Files.isRegularFile(p)) {
         Toasts.push("File not found: " + p, true);
      } else {
         Overlay o = new Overlay();
         o.name = name;
         o.path = p.toAbsolutePath().toString();
         this.cfg.overlays.add(o);
         this.lastAdded = o;
         this.markDirty();
         this.ensureLoaded(o);
      }
   }

   private static String nameFromUrl(String url) {
      String n = url;
      int q = url.indexOf(63);
      if (q >= 0) {
         n = url.substring(0, q);
      }

      n = n.substring(n.lastIndexOf(47) + 1);
      return n.isEmpty() ? "Web media" : n;
   }

   private static Path download(String url) throws Exception {
      Path dir = ConfigStore.cacheDir();
      Files.createDirectories(dir);
      Path tmp = dir.resolve(Integer.toHexString(url.hashCode()) + ".part");
      HttpClient c = HttpClient.newBuilder().followRedirects(Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15L)).build();
      HttpRequest req = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "OverlayDeck/1.0").timeout(Duration.ofMinutes(5L)).build();
      HttpResponse<Path> res = c.send(req, BodyHandlers.ofFile(tmp));
      if (res.statusCode() != 200) {
         Files.deleteIfExists(tmp);
         throw new IOException("HTTP " + res.statusCode());
      } else if (Files.size(tmp) > 419430400L) {
         Files.deleteIfExists(tmp);
         throw new IOException("file is larger than 400 MB");
      } else {
         String ext = Sniff.extension(tmp);
         if (ext.equals(".bin")) {
            String ue = Sniff.ext(Path.of(nameFromUrl(url)));
            if (Sniff.VIDEO_EXT.contains(ue)) {
               ext = ue;
            }
         }

         Path out = dir.resolve(Integer.toHexString(url.hashCode()) + ext);
         Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
         return out;
      }
   }

   public void remove(Overlay o) {
      o.deleted = true;
      this.unload(o);
      this.cfg.overlays.remove(o);
      this.markDirty();
   }

   public Overlay duplicate(Overlay o) {
      Overlay c = (Overlay)ConfigStore.GSON.fromJson(ConfigStore.GSON.toJson(o), Overlay.class);
      c.id = UUID.randomUUID().toString();
      c.name = o.name + " copy";
      c.cx = Math.min(0.95F, o.cx + 0.02F);
      c.cy = Math.min(0.95F, o.cy + 0.02F);
      c.media = null;
      c.status = null;
      this.cfg.overlays.add(this.cfg.overlays.indexOf(o) + 1, c);
      this.markDirty();
      this.ensureLoaded(c);
      return c;
   }

   public void moveZ(Overlay o, int dir) {
      int i = this.cfg.overlays.indexOf(o);
      int j = i + dir;
      if (i >= 0 && j >= 0 && j < this.cfg.overlays.size()) {
         this.cfg.overlays.remove(i);
         this.cfg.overlays.add(j, o);
         this.markDirty();
      }
   }

   public void tick() {
      Minecraft mc = Minecraft.getInstance();
      boolean gamePaused = mc.isPaused();

      for (Overlay o : this.cfg.overlays) {
         Media m = o.media;
         if (m != null) {
            m.setSuspended(o.hidden || this.cfg.globalHidden || o.pauseWithGame && gamePaused);
            if (m instanceof VideoMedia v && v.error() != null) {
               String err = v.error();
               this.unload(o);
               o.status = "error";
               o.error = err;
               Toasts.push(o.name + ": " + err, true);
            } else if (!o.sized && m.width() > 0) {
               o.sized = true;
               float asp = o.aspect();
               float w = 0.25F;
               float h = w * asp;
               if (h > 0.5F) {
                  h = 0.5F;
                  w = h / asp;
               }

               o.w = w;
               o.h = h;
               this.markDirty();
            }
         }
      }

      if (this.dirty && !this.dragging && System.currentTimeMillis() - this.dirtyAt > 2000L) {
         this.save();
      }
   }

   public void onJoin() {
      for (Overlay o : this.cfg.overlays) {
         if (o.media instanceof VideoMedia v && o.autoplay) {
            v.play();
         }
      }
   }

   public void shutdown() {
      this.save();

      for (Overlay o : this.cfg.overlays) {
         if (o.media != null) {
            o.media.close();
         }

         o.media = null;
      }

      this.exec.shutdownNow();
   }
}
