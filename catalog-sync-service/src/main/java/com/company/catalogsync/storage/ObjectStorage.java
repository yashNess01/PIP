package com.company.catalogsync.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/** Object storage for the raw archive and exports (S3 on AWS, filesystem in local-fs). */
public interface ObjectStorage {

    /** Stores a local file under the key and returns the location string saved on the run. */
    String put(String key, Path file) throws IOException;

    /** Opens a stored object by the location returned from {@link #put}. */
    InputStream open(String location) throws IOException;

    /** Deletes archived objects older than the cutoff (used where no lifecycle rule exists). Returns count. */
    int deleteOlderThan(String prefix, Instant cutoff) throws IOException;

    /** Inbound files waiting for a partner (S3 channel). */
    List<InboundObject> listInbound(String partnerCode) throws IOException;

    /** Downloads an inbound object to a local temp file. */
    Path download(InboundObject object) throws IOException;

    /** Moves a processed inbound object to processed/ or error/. */
    void markInbound(InboundObject object, boolean success) throws IOException;

    record InboundObject(String key, String etag, long size) {
        public String fileName() {
            int i = key.lastIndexOf('/');
            return i < 0 ? key : key.substring(i + 1);
        }
    }
}
