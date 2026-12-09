package dev.overlaydeck.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Detects media type from magic bytes (extension only as fallback). */
public final class Sniff {
    public enum Kind { IMAGE, VIDEO, HEIF, UNSUPPORTED }

    private Sniff() {}

    public static Kind kind(Path p) throws IOException {
        byte[] b = new byte[16];
        int n;
        try (InputStream in = Files.newInputStream(p)) {
            n = in.readNBytes(b, 0, 16);
        }
        if (n >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return Kind.IMAGE;
        if (n >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return Kind.IMAGE;
        if (n >= 3 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return Kind.IMAGE;
        if (n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return Kind.IMAGE;
        if (n >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            String brand = new String(b, 8, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (brand.equals("heic") || brand.equals("heix") || brand.equals("hevc") || brand.equals("hevx")
                    || brand.equals("mif1") || brand.equals("msf1") || brand.equals("avif") || brand.equals("avis")) return Kind.HEIF;
            return Kind.VIDEO; // MP4 / MOV / M4V / 3GP
        }
        if (n >= 4 && (b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45 && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) return Kind.VIDEO; // MKV / WEBM
        if (n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'A' && b[9] == 'V' && b[10] == 'I') return Kind.VIDEO; // AVI
        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : new String[] {".mp4", ".m4v", ".mov", ".webm", ".mkv", ".avi", ".flv", ".wmv", ".ts", ".mpg", ".mpeg"})
            if (name.endsWith(ext)) return Kind.VIDEO;
        if (name.endsWith(".bmp")) return Kind.IMAGE;
        return Kind.UNSUPPORTED;
    }

    public static String extension(Path p) throws IOException {
        byte[] b = new byte[16];
        int n;
        try (InputStream in = Files.newInputStream(p)) {
            n = in.readNBytes(b, 0, 16);
        }
        if (n >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P') return ".png";
        if (n >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return ".jpg";
        if (n >= 3 && b[0] == 'G' && b[1] == 'I') return ".gif";
        if (n >= 12 && b[0] == 'R' && b[8] == 'W') return ".webp";
        if (n >= 8 && b[4] == 'f' && b[5] == 't') return ".mp4";
        if (n >= 4 && (b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45) return ".mkv";
        return ".bin";
    }
}
