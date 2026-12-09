package dev.overlaydeck.media;

import dev.overlaydeck.config.ConfigStore;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Path;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.resources.Identifier;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;

/**
 * Video + audio playback through FFmpeg (JavaCV). Handles MP4 (H.264/H.265/AV1...), MKV, WEBM, MOV, AVI...
 * One background thread demuxes/decodes. Video frames are converted to ARGB and handed to the render thread
 * through a swap buffer (the render thread only uploads the texture). Audio is written to a Java Sound line;
 * when audio is playing at 1x speed it is the master clock, so picture and sound stay in sync.
 * Frames that are too late are dropped instead of stalling.
 */
public final class VideoMedia extends Media {
    private static final int MAX_DIM = 1280; // FFmpeg scales the output so the longest side is at most this
    private static final int RATE = 44100;
    private static boolean prepared;

    private final Path path;
    private final Thread thread;
    private final Object lock = new Object();

    private volatile boolean closed, eof, hasAudio;
    private volatile String error;
    private volatile boolean paused, suspended, loop;
    private volatile double speed;
    private volatile double seekReq = -1;
    private volatile double position, duration;
    private volatile float audioLevel; // 0..1, already includes mute
    private volatile int outW, outH;
    private volatile SourceDataLine lineRef;

    private int[] front, spare; // guarded by lock
    private boolean fresh;      // guarded by lock

    private GpuImage gpu; // render thread only

    public VideoMedia(Path path, boolean loop, double speed, boolean startPaused) {
        this.path = path;
        this.loop = loop;
        this.speed = speed;
        this.paused = startPaused;
        this.thread = new Thread(this::run, "OverlayDeck-Video");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    // ---------- controls (render thread) ----------
    @Override public boolean isVideo() { return true; }
    public boolean playing() { return !paused && !eof; }
    public void play() { if (eof) seek(0); paused = false; }
    public void pause() { paused = true; }
    public void togglePlay() { if (playing()) pause(); else play(); }
    public void seek(double sec) { seekReq = Math.max(0, sec); }
    public void setLoop(boolean l) { loop = l; }
    public void setSpeed(double s) { speed = s; }
    public void setAudioLevel(float l) { audioLevel = Math.max(0f, Math.min(1f, l)); }
    public boolean hasAudio() { return hasAudio; }
    public double position() { return position; }
    public double duration() { return duration; }
    public String error() { return error; }
    @Override public void setSuspended(boolean s) { suspended = s; }

    @Override public int width() { return outW; }
    @Override public int height() { return outH; }
    @Override public Identifier texture() { return gpu == null ? null : gpu.id; }

    @Override
    public void tick() {
        int[] f;
        int fw, fh;
        synchronized (lock) {
            if (!fresh) return;
            f = front;
            front = null;
            fresh = false;
            fw = outW;
            fh = outH;
        }
        if (f == null) return;
        if (gpu == null || gpu.width != fw || gpu.height != fh) {
            if (gpu != null) gpu.close();
            gpu = new GpuImage(fw, fh);
        }
        gpu.upload(f);
        synchronized (lock) {
            if (spare == null) spare = f; // recycle buffer
        }
    }

    @Override
    public void close() {
        closed = true;
        thread.interrupt();
        SourceDataLine l = lineRef;
        if (l != null) { // also unblocks a pending write()
            try { l.close(); } catch (Throwable ignored) {}
        }
        if (gpu != null) gpu.close();
        gpu = null;
    }

    // ---------- decoder thread ----------
    private static synchronized void prepareNatives() {
        if (prepared) return;
        prepared = true;
        // JavaCPP unpacks the FFmpeg DLL/so files from our jar into this folder (first start only).
        System.setProperty("org.bytedeco.javacpp.cachedir", ConfigStore.cacheDir().getParent().resolve("natives").toString());
    }

    private FFmpegFrameGrabber open(int w, int h) throws Exception {
        FFmpegFrameGrabber f = new FFmpegFrameGrabber(path.toFile());
        f.setPixelFormat(avutil.AV_PIX_FMT_BGRA); // BGRA bytes == ARGB ints on little-endian
        f.setSampleFormat(avutil.AV_SAMPLE_FMT_S16);
        f.setAudioChannels(2);
        f.setSampleRate(RATE);
        if (w > 0) {
            f.setImageWidth(w);
            f.setImageHeight(h);
        }
        f.start();
        return f;
    }

    private void run() {
        FFmpegFrameGrabber g = null;
        SourceDataLine line = null;
        try {
            Thread.currentThread().setContextClassLoader(VideoMedia.class.getClassLoader());
            prepareNatives();
            avutil.av_log_set_level(avutil.AV_LOG_ERROR);

            // Probe size first so FFmpeg can scale to our cap while decoding.
            FFmpegFrameGrabber probe = open(0, 0);
            int iw = probe.getImageWidth(), ih = probe.getImageHeight();
            duration = Math.max(0, probe.getLengthInTime() / 1e6);
            boolean audio = probe.hasAudio();
            probe.stop();
            probe.release();
            if (iw <= 0 || ih <= 0) throw new IllegalStateException("no video stream in this file");
            int tw = iw, th = ih;
            if (Math.max(iw, ih) > MAX_DIM) {
                double s = (double) MAX_DIM / Math.max(iw, ih);
                tw = Math.max(2, (int) (iw * s));
                th = Math.max(2, (int) (ih * s));
            }
            tw &= ~1;
            th &= ~1;
            g = open(tw, th);
            hasAudio = audio && g.hasAudio();

            if (hasAudio) {
                try {
                    AudioFormat af = new AudioFormat(RATE, 16, 2, true, false);
                    line = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, af));
                    line.open(af, RATE * 4 / 2); // ~0.5 s buffer
                    lineRef = line;
                } catch (Throwable t) {
                    hasAudio = false; // no audio device: play silent video
                    line = null;
                }
            }

            double clock = 0;
            long last = System.nanoTime();
            boolean showNext = true; // always show one frame, even when paused (first frame / after seek)
            int[] pend = null;
            double pendTs = 0;
            boolean lineRunning = false, baseSet = false, prevAudio = false;
            double audioBase = 0;
            long audioPos0 = 0;
            byte[] abuf = new byte[0];

            while (!closed) {
                double s = seekReq;
                if (s >= 0) {
                    seekReq = -1;
                    g.setTimestamp((long) (Math.min(s, Math.max(0, duration - 0.05)) * 1e6));
                    clock = s;
                    if (pend != null) { recycle(pend); pend = null; }
                    showNext = true;
                    eof = false;
                    baseSet = false;
                    if (line != null) { line.stop(); line.flush(); lineRunning = false; }
                    last = System.nanoTime();
                }

                boolean playing = !paused && !suspended && !eof;
                boolean useAudio = line != null && Math.abs(speed - 1.0) < 0.001;
                if (useAudio != prevAudio) { // speed changed between 1x and other: re-anchor
                    baseSet = false;
                    if (!useAudio && line != null) { line.stop(); line.flush(); lineRunning = false; }
                    prevAudio = useAudio;
                }
                if (line != null) {
                    boolean wantRun = playing && useAudio;
                    if (wantRun && !lineRunning) { line.start(); lineRunning = true; }
                    if (!wantRun && lineRunning) { line.stop(); lineRunning = false; }
                }

                long now = System.nanoTime();
                if (useAudio && baseSet) clock = audioBase + (line.getLongFramePosition() - audioPos0) / (double) RATE;
                else if (playing) clock += (now - last) / 1e9 * speed;
                last = now;

                if (!playing && !showNext) {
                    Thread.sleep(15);
                    continue;
                }

                if (pend == null) {
                    Frame fr = g.grab();
                    if (fr == null) { // end of stream
                        if (loop) {
                            g.setTimestamp(0);
                            clock = 0;
                            showNext = true;
                            baseSet = false;
                            if (line != null) { line.stop(); line.flush(); lineRunning = false; }
                            last = System.nanoTime();
                        } else {
                            eof = true;
                            paused = true;
                            position = duration;
                        }
                        continue;
                    }
                    if (fr.samples != null && fr.samples.length > 0 && line != null) {
                        if (lineRunning && useAudio) {
                            if (!baseSet) {
                                audioBase = fr.timestamp / 1e6;
                                audioPos0 = line.getLongFramePosition();
                                baseSet = true;
                            }
                            ShortBuffer sb = (ShortBuffer) fr.samples[0];
                            int n = sb.remaining();
                            if (abuf.length < n * 2) abuf = new byte[n * 2];
                            float lv = audioLevel, vol = lv * lv; // squared = perceptual volume curve
                            for (int i = 0; i < n; i++) {
                                int v = (int) (sb.get() * vol);
                                v = v > 32767 ? 32767 : Math.max(v, -32768);
                                abuf[2 * i] = (byte) v;
                                abuf[2 * i + 1] = (byte) (v >> 8);
                            }
                            line.write(abuf, 0, n * 2); // blocks briefly = natural pacing
                        }
                    }
                    if (fr.image != null) {
                        pend = convert(fr);
                        pendTs = fr.timestamp / 1e6;
                    }
                    continue;
                }

                boolean clockKnown = !useAudio || baseSet;
                if (!showNext && clockKnown && pendTs > clock) { // not due yet
                    Thread.sleep((long) Math.min(10, Math.max(1, (pendTs - clock) * 1000 / Math.max(0.1, speed))));
                    continue;
                }
                boolean tooLate = !showNext && clockKnown && (clock - pendTs) > 0.2; // drop instead of lagging further
                if (tooLate) recycle(pend);
                else publish(pend);
                position = pendTs;
                pend = null;
                showNext = false;
            }
        } catch (InterruptedException ignored) {
            // closing
        } catch (Throwable t) {
            if (!closed) {
                String m = t.getMessage();
                error = "Cannot play this video: " + t.getClass().getSimpleName() + (m == null ? "" : " - " + m);
            }
        } finally {
            try { if (g != null) { g.stop(); g.release(); } } catch (Throwable ignored) {}
            SourceDataLine l = lineRef;
            if (l != null) try { l.close(); } catch (Throwable ignored) {}
        }
    }

    private int[] take(int n) {
        int[] buf;
        synchronized (lock) {
            buf = spare;
            spare = null;
        }
        return buf == null || buf.length != n ? new int[n] : buf;
    }

    private void recycle(int[] buf) {
        synchronized (lock) {
            if (spare == null) spare = buf;
        }
    }

    /** BGRA frame -> ARGB int[] (copies row by row because FFmpeg rows can be padded). */
    private int[] convert(Frame fr) {
        int w = fr.imageWidth, h = fr.imageHeight, stride = fr.imageStride / 4;
        int[] buf = take(w * h);
        IntBuffer ib = ((ByteBuffer) fr.image[0]).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        for (int y = 0; y < h; y++) {
            ib.position(y * stride);
            ib.get(buf, y * w, w);
        }
        for (int i = 0; i < buf.length; i++) buf[i] |= 0xFF000000;
        outW = w; // publish() reads these for the frame being handed over
        outH = h;
        return buf;
    }

    private void publish(int[] buf) {
        synchronized (lock) {
            if (front != null) spare = front;
            front = buf;
            fresh = true;
        }
    }
}
