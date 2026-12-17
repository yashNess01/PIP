package com.company.catalogsync.storage.impl;

import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.TempFiles;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Filesystem object storage (profile local-fs): raw archive under {root}/raw/...,
 * S3-channel inbound files under {root}/inbound/{PARTNER}/.
 */
public class FilesystemObjectStorage implements ObjectStorage {

    static final String SCHEME = "fs://";
    private final Path root;

    public FilesystemObjectStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public String put(String key, Path file) throws IOException {
        Path target = resolve(key);
        Files.createDirectories(target.getParent());
        Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        return SCHEME + key;
    }

    @Override
    public InputStream open(String location) throws IOException {
        if (!location.startsWith(SCHEME)) {
            throw new IOException("Not a filesystem location: " + location);
        }
        return Files.newInputStream(resolve(location.substring(SCHEME.length())));
    }

    @Override
    public int deleteOlderThan(String prefix, Instant cutoff) throws IOException {
        Path dir = resolve(prefix);
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int[] deleted = {0};
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                if (Files.getLastModifiedTime(p).compareTo(FileTime.from(cutoff)) < 0) {
                    Files.deleteIfExists(p);
                    deleted[0]++;
                }
            }
        }
        return deleted[0];
    }

    @Override
    public List<InboundObject> listInbound(String partnerCode) throws IOException {
        Path dir = resolve("inbound/" + partnerCode);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<InboundObject> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv")).sorted().toList()) {
                String key = root.relativize(p).toString().replace('\\', '/');
                result.add(new InboundObject(key, Long.toString(Files.getLastModifiedTime(p).toMillis()), Files.size(p)));
            }
        }
        return result;
    }

    @Override
    public Path download(InboundObject object) throws IOException {
        Path local = TempFiles.newFile(".csv");
        Files.copy(resolve(object.key()), local, StandardCopyOption.REPLACE_EXISTING);
        return local;
    }

    @Override
    public void markInbound(InboundObject object, boolean success) throws IOException {
        Path source = resolve(object.key());
        Path target = source.getParent().resolve(success ? "processed" : "error").resolve(source.getFileName());
        Files.createDirectories(target.getParent());
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private Path resolve(String key) throws IOException {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) {
            throw new IOException("Key escapes the storage root: " + key);
        }
        return p;
    }
}
