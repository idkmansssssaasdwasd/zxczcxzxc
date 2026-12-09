package dev.overlaydeck;

import dev.overlaydeck.config.ConfigStore;
import dev.overlaydeck.media.*;
import dev.overlaydeck.model.DeckConfig;
import dev.overlaydeck.model.Overlay;
import dev.overlaydeck.ui.Toasts;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Owns the config, the overlay list and the media lifecycle. Everything except the loader tasks runs on the client thread. */
public final class Deck {
    public static final Deck I = new Deck();
    private static final Logger LOG = LoggerFactory.getLogger("overlaydeck");

    public DeckConfig cfg = new DeckConfig();
    public Overlay lastAdded; // the screen selects this on its next frame
    public boolean dragging;

    private final ExecutorService exec = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "OverlayDeck-Loader");
        t.setDaemon(true);
        return t;
    });
    private boolean dirty;
    private long dirtyAt;

    private Deck() {}

    public void load() {
        cfg = ConfigStore.load();
        for (Overlay o : cfg.overlays) {
            o.status = null;
            o.media = null;
        }
    }

    public void markDirty() {
        dirty = true;
        dirtyAt = System.currentTimeMillis();
    }

    public void save() {
        dirty = false;
        ConfigStore.save(cfg);
    }

    private static void post(Runnable r) {
        Minecraft.getInstance().execute(r);
    }

    // ---------------------------------------------------------------- loading

    /** Starts loading the overlay's media in the background if that has not happened yet. */
    public void ensureLoaded(Overlay o) {
        if (o.media != null || o.status != null || o.deleted) return;
        o.status = Overlay.LOADING;
        Path p;
        try {
            p = Path.of(o.path);
        } catch (Exception e) {
            o.status = Overlay.MISSING;
            return;
        }
        exec.submit(() -> {
            try {
                if (!Files.isRegularFile(p)) {
                    post(() -> o.status = Overlay.MISSING);
                    return;
                }
                Sniff.Kind k = Sniff.kind(p);
                if (k == Sniff.Kind.VIDEO) {
                    post(() -> {
                        if (o.deleted) return;
                        try {
                            o.media = new VideoMedia(p, o.loop, o.speed, !o.autoplay);
                            o.kind = "video";
                            o.status = Overlay.READY;
                        } catch (Throwable t) {
                            fail(o, t);
                        }
                    });
                } else if (k == Sniff.Kind.HEIF) {
                    post(() -> fail(o, new IOException("HEIC/HEIF photos are not supported. For an iPhone Live Photo use its .MOV file; for a still, export it as JPG or PNG.")));
                } else if (k == Sniff.Kind.IMAGE) {
                    Path clip = null;
                    try {
                        clip = MotionPhoto.extract(p, ConfigStore.cacheDir()); // Android motion photo -> play its video
                    } catch (Exception ignored) {
                    }
                    if (clip != null) {
                        final Path cp = clip;
                        post(() -> {
                            if (o.deleted) return;
                            try {
                                o.media = new VideoMedia(cp, o.loop, o.speed, !o.autoplay);
                                o.kind = "video";
                                o.status = Overlay.READY;
                            } catch (Throwable t) {
                                fail(o, t);
                            }
                        });
                        return;
                    }
                    MediaFrames f = ImageDecoder.decode(p); // heavy part, off the render thread
                    post(() -> {
                        if (o.deleted) return;
                        try {
                            o.media = new ImageMedia(f);
                            o.kind = "image";
                            o.status = Overlay.READY;
                        } catch (Throwable t) {
                            fail(o, t);
                        }
                    });
                } else {
                    post(() -> fail(o, new IOException("Unsupported file type (use PNG, JPG, GIF, WEBP, MP4, MKV, WEBM, MOV or AVI)")));
                }
            } catch (Throwable t) {
                post(() -> fail(o, t));
            }
        });
    }

    private void fail(Overlay o, Throwable t) {
        if (o.deleted) return;
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        o.status = Overlay.ERROR;
        o.error = m;
        LOG.warn("Overlay '{}' failed: {}", o.name, m);
        Toasts.push(o.name + ": " + m, true);
    }

    private void unload(Overlay o) {
        if (o.media != null) o.media.close();
        o.media = null;
        o.status = null;
        o.error = null;
    }

    public void reload(Overlay o) {
        unload(o);
        ensureLoaded(o);
    }

    public void relink(Overlay o, String newPath) {
        Path p = Path.of(newPath);
        if (!Files.isRegularFile(p)) {
            Toasts.push("File not found: " + newPath, true);
            return;
        }
        unload(o);
        o.path = p.toAbsolutePath().toString();
        o.sized = false;
        markDirty();
        ensureLoaded(o);
    }

    // ---------------------------------------------------------------- list operations

    /** File path or http(s) URL. */
    public void addMedia(String src) {
        src = src.trim();
        if (src.length() > 1 && src.startsWith("\"") && src.endsWith("\"")) src = src.substring(1, src.length() - 1);
        if (src.isEmpty()) return;
        if (src.startsWith("http://") || src.startsWith("https://")) {
            final String url = src;
            Toasts.push("Downloading...", false);
            exec.submit(() -> {
                try {
                    Path f = download(url);
                    post(() -> addFile(f, nameFromUrl(url)));
                } catch (Throwable t) {
                    Toasts.push("Download failed: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()), true);
                }
            });
        } else {
            Path p;
            try {
                p = Path.of(src);
            } catch (Exception e) {
                Toasts.push("Not a valid path", true);
                return;
            }
            addFile(p, p.getFileName() == null ? "Overlay" : p.getFileName().toString());
        }
    }

    private void addFile(Path p, String name) {
        if (!Files.isRegularFile(p)) {
            Toasts.push("File not found: " + p, true);
            return;
        }
        Overlay o = new Overlay();
        o.name = name;
        o.path = p.toAbsolutePath().toString();
        cfg.overlays.add(o);
        lastAdded = o;
        markDirty();
        ensureLoaded(o);
    }

    private static String nameFromUrl(String url) {
        String n = url;
        int q = n.indexOf('?');
        if (q >= 0) n = n.substring(0, q);
        n = n.substring(n.lastIndexOf('/') + 1);
        return n.isEmpty() ? "Web media" : n;
    }

    private static Path download(String url) throws Exception {
        Path dir = ConfigStore.cacheDir();
        Files.createDirectories(dir);
        Path tmp = dir.resolve(Integer.toHexString(url.hashCode()) + ".part");
        HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "OverlayDeck/1.0").timeout(Duration.ofMinutes(5)).build();
        HttpResponse<Path> res = c.send(req, HttpResponse.BodyHandlers.ofFile(tmp));
        if (res.statusCode() != 200) {
            Files.deleteIfExists(tmp);
            throw new IOException("HTTP " + res.statusCode());
        }
        if (Files.size(tmp) > 400L * 1024 * 1024) {
            Files.deleteIfExists(tmp);
            throw new IOException("file is larger than 400 MB");
        }
        Path out = dir.resolve(Integer.toHexString(url.hashCode()) + Sniff.extension(tmp));
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    public void remove(Overlay o) {
        o.deleted = true;
        unload(o);
        cfg.overlays.remove(o);
        markDirty();
    }

    public Overlay duplicate(Overlay o) {
        Overlay c = ConfigStore.GSON.fromJson(ConfigStore.GSON.toJson(o), Overlay.class);
        c.id = java.util.UUID.randomUUID().toString();
        c.name = o.name + " copy";
        c.cx = Math.min(0.95f, o.cx + 0.02f);
        c.cy = Math.min(0.95f, o.cy + 0.02f);
        c.media = null;
        c.status = null;
        cfg.overlays.add(cfg.overlays.indexOf(o) + 1, c);
        markDirty();
        ensureLoaded(c);
        return c;
    }

    public void moveZ(Overlay o, int dir) {
        int i = cfg.overlays.indexOf(o), j = i + dir;
        if (i < 0 || j < 0 || j >= cfg.overlays.size()) return;
        cfg.overlays.remove(i);
        cfg.overlays.add(j, o);
        markDirty();
    }

    // ---------------------------------------------------------------- events

    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        boolean gamePaused = mc.isPaused();
        for (Overlay o : cfg.overlays) {
            Media m = o.media;
            if (m == null) continue;
            m.setSuspended(o.hidden || cfg.globalHidden || (o.pauseWithGame && gamePaused));
            if (m instanceof VideoMedia v && v.error() != null) {
                String err = v.error();
                unload(o);
                o.status = Overlay.ERROR;
                o.error = err;
                Toasts.push(o.name + ": " + err, true);
                continue;
            }
            if (m instanceof VideoMedia vm) vm.setAudioLevel(o.muted || cfg.muteAll ? 0f : o.volume);
            if (!o.sized && m.width() > 0) { // first time we know the media size: pick a nice starting size
                o.sized = true;
                float asp = o.aspect(), w = 0.25f, h = w * asp;
                if (h > 0.5f) {
                    h = 0.5f;
                    w = h / asp;
                }
                o.w = w;
                o.h = h;
                markDirty();
            }
        }
        if (dirty && !dragging && System.currentTimeMillis() - dirtyAt > 2000) save();
    }

    public void onJoin() {
        for (Overlay o : cfg.overlays)
            if (o.media instanceof VideoMedia v && o.autoplay) v.play();
    }

    public void shutdown() {
        save();
        for (Overlay o : cfg.overlays) {
            if (o.media != null) o.media.close();
            o.media = null;
        }
        exec.shutdownNow();
    }
}
