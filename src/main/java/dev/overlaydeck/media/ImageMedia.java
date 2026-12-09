package dev.overlaydeck.media;

import java.util.List;
import net.minecraft.resources.Identifier;

/** Static image or animated GIF. Frames are pre-composed ARGB arrays; upload happens on the render thread. */
public final class ImageMedia extends Media {
    private final int w, h;
    private final int[] delays;
    private List<int[]> frames; // freed for stills after the first upload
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
        this.gpu = new GpuImage(w, h);
        gpu.upload(frames.get(0));
        if (frames.size() > 1) nextAt = System.currentTimeMillis() + delays[0];
        else frames = null;
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }
    @Override public Identifier texture() { return gpu == null ? null : gpu.id; }

    @Override
    public void setSuspended(boolean s) {
        if (s == suspended) return;
        suspended = s;
        if (s) suspendedAt = System.currentTimeMillis();
        else if (frames != null) nextAt += System.currentTimeMillis() - suspendedAt;
    }

    @Override
    public void tick() {
        if (frames == null || gpu == null || suspended) return;
        long now = System.currentTimeMillis();
        if (now < nextAt) return;
        idx = (idx + 1) % frames.size();
        gpu.upload(frames.get(idx));
        nextAt = now + delays[idx]; // no catch-up spiral if we fell behind
    }

    @Override
    public void close() {
        if (gpu != null) gpu.close();
        gpu = null;
        frames = null;
    }
}
