package com.company.catalogsync.model;

import com.company.catalogsync.enums.InputFormat;

import java.nio.file.Path;

/** A local copy of a run's input, hashed while it was written. */
public record InputFile(Path path, String fileName, long size, String sha256, InputFormat format, long maxSize) {
}
