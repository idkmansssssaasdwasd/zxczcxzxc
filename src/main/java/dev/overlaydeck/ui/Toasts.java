package dev.overlaydeck.ui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Error/info toasts shown inside the Overlay Deck UI. Safe to call from any thread. */
public final class Toasts {
    public record Toast(String msg, boolean error, long expire) {}

    private static final List<Toast> LIST = new ArrayList<>(); // render thread only

    private Toasts() {}

    public static void push(String msg, boolean error) {
        Minecraft.getInstance().execute(() -> {
            LIST.add(new Toast(msg, error, System.currentTimeMillis() + 6000));
            while (LIST.size() > 4) LIST.remove(0);
        });
    }

    public static List<Toast> active() {
        long now = System.currentTimeMillis();
        LIST.removeIf(t -> t.expire() < now);
        return LIST;
    }

    public static void clear() {
        LIST.clear();
    }
}
