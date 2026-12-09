package dev.overlaydeck.media;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** A registered dynamic texture. Render thread only. */
public final class GpuImage {
    /**
     * NativeImage.setPixel takes ARGB in 1.21.2+. If your colours ever look red/blue swapped
     * after a Minecraft update, flip this to true.
     */
    private static final boolean SWAP_RB = false;

    public final Identifier id;
    public final int width, height;
    private final DynamicTexture tex;
    private final NativeImage img;
    private boolean closed;

    public GpuImage(int w, int h) {
        this.width = w;
        this.height = h;
        this.id = Identifier.fromNamespaceAndPath("overlaydeck", "media/" + UUID.randomUUID());
        this.img = new NativeImage(w, h, true);
        this.tex = new DynamicTexture(() -> "overlaydeck media", img);
        Minecraft.getInstance().getTextureManager().register(id, tex);
    }

    /** @param argb width*height pixels, 0xAARRGGBB. */
    public void upload(int[] argb) {
        if (closed || argb.length < width * height) return;
        int i = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = argb[i++];
                if (SWAP_RB) p = (p & 0xFF00FF00) | ((p >> 16) & 0xFF) | ((p & 0xFF) << 16);
                img.setPixel(x, y, p);
            }
        }
        tex.upload();
    }

    public void close() {
        if (closed) return;
        closed = true;
        // Releasing through the texture manager also closes the DynamicTexture / NativeImage.
        Minecraft.getInstance().getTextureManager().release(id);
    }
}
