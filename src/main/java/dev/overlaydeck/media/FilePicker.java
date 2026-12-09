package dev.overlaydeck.media;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/** Native file dialog through the TinyFD that ships with Minecraft's LWJGL. Blocking: call off-thread (not on macOS). */
public final class FilePicker {
    private FilePicker() {}

    public static boolean mustRunOnMainThread() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
    }

    public static String pick() {
        String[] patterns = {"*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.bmp", "*.mp4", "*.m4v", "*.mov", "*.webm", "*.mkv", "*.avi"};
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(patterns.length);
            for (String p : patterns) filters.put(stack.UTF8(p));
            filters.flip();
            return TinyFileDialogs.tinyfd_openFileDialog("Select an image or MP4 video", "", filters, "Images and videos", false);
        }
    }
}
