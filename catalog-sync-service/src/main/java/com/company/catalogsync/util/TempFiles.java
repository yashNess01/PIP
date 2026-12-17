package com.company.catalogsync.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Temp files for run inputs, written while hashing. Files are never named after user input. */
public final class TempFiles {

    public static final Path ROOT = Path.of(System.getProperty("java.io.tmpdir"), "catalog-sync");

    private TempFiles() {
    }

    public record Landed(Path path, long size, String sha256, boolean tooLarge) {
    }

    /**
     * Copies the stream to a new temp file while computing SHA-256. Stops reading once more than
     * {@code maxBytes} have arrived, so an oversized upload is never stored whole.
     */
    public static Landed land(InputStream in, long maxBytes, String extension) throws IOException {
        Files.createDirectories(ROOT);
        Path target = ROOT.resolve(UUID.randomUUID() + extension);
        MessageDigest digest = RecordHasher.digest();
        long total = 0;
        boolean tooLarge = false;
        try (DigestInputStream din = new DigestInputStream(in, digest); OutputStream out = Files.newOutputStream(target)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = din.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    tooLarge = true;
                    break;
                }
                out.write(buf, 0, n);
            }
        }
        return new Landed(target, total, HexFormat.of().formatHex(digest.digest()), tooLarge);
    }

    public static Path newFile(String extension) throws IOException {
        Files.createDirectories(ROOT);
        return ROOT.resolve(UUID.randomUUID() + extension);
    }
}
