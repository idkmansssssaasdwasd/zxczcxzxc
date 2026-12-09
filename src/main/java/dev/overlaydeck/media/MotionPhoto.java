package dev.overlaydeck.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Android "Motion Photos" / Samsung "Motion Photo" are a JPEG with an MP4 appended. This extracts that clip. */
public final class MotionPhoto {
    private MotionPhoto() {}

    /** @return path of an extracted .mp4 in cacheDir, or null if the JPEG has no embedded video. */
    public static Path extract(Path jpeg, Path cacheDir) throws IOException {
        if (Files.size(jpeg) > 200L * 1024 * 1024) return null;
        byte[] d = Files.readAllBytes(jpeg);
        // Search backwards for the "ftyp" box of the appended MP4 (4 bytes size + "ftyp").
        for (int i = d.length - 12; i > 2000; i--) {
            if (d[i] == 'f' && d[i + 1] == 't' && d[i + 2] == 'y' && d[i + 3] == 'p') {
                int start = i - 4;
                int size = ((d[start] & 0xFF) << 24) | ((d[start + 1] & 0xFF) << 16) | ((d[start + 2] & 0xFF) << 8) | (d[start + 3] & 0xFF);
                if (size < 8 || size > 256) continue; // a real ftyp box is small
                Files.createDirectories(cacheDir);
                Path out = cacheDir.resolve("motion-" + Integer.toHexString(jpeg.toAbsolutePath().toString().hashCode()) + ".mp4");
                Path tmp = out.resolveSibling(out.getFileName() + ".part");
                Files.write(tmp, java.util.Arrays.copyOfRange(d, start, d.length));
                Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
                return out;
            }
        }
        return null;
    }
}
