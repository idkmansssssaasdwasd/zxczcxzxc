package dev.overlaydeck.media;

import net.minecraft.resources.Identifier;

/** A loaded piece of media that owns a GPU texture. All methods run on the render (client) thread. */
public abstract class Media implements AutoCloseable {
    public abstract int width();

    public abstract int height();

    /** Texture id, or null while no frame has been uploaded yet. */
    public abstract Identifier texture();

    /** Called once per rendered frame: upload new pixels if there are any. */
    public abstract void tick();

    /** Pause expensive work (hidden overlay, game paused...). */
    public void setSuspended(boolean s) {}

    public boolean isVideo() {
        return false;
    }

    /** Never throws; releases texture + threads. */
    @Override
    public abstract void close();
}
