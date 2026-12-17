package com.company.catalogsync.storage.impl;

import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.TempFiles;

import lombok.RequiredArgsConstructor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Amazon S3 (profiles aws and aws-dev). Raw archive in the raw bucket; inbound files under
 * inbound/{PARTNER}/ of the inbound bucket, moved to processed/{PARTNER}/ or error/{PARTNER}/.
 * Retention of raw files is an S3 lifecycle rule (400 days), so {@link #deleteOlderThan} does nothing.
 */
@RequiredArgsConstructor
public class S3ObjectStorage implements ObjectStorage {

    private final S3Client s3;
    private final String rawBucket;
    private final String inboundBucket;
    private final boolean encrypt;

    @Override
    public String put(String key, Path file) throws IOException {
        try {
            PutObjectRequest.Builder req = PutObjectRequest.builder().bucket(rawBucket).key(key);
            if (encrypt) {
                req.serverSideEncryption(ServerSideEncryption.AWS_KMS);
            }
            s3.putObject(req.build(), RequestBody.fromFile(file));
            return "s3://" + rawBucket + "/" + key;
        } catch (S3Exception e) {
            throw new IOException("S3 put failed for " + key + ": " + e.getMessage(), e);
        }
    }

    @Override
    public InputStream open(String location) throws IOException {
        if (!location.startsWith("s3://")) {
            throw new IOException("Not an S3 location: " + location);
        }
        String rest = location.substring(5);
        int slash = rest.indexOf('/');
        try {
            return s3.getObject(GetObjectRequest.builder().bucket(rest.substring(0, slash)).key(rest.substring(slash + 1)).build());
        } catch (S3Exception e) {
            throw new IOException("S3 get failed for " + location + ": " + e.getMessage(), e);
        }
    }

    @Override
    public int deleteOlderThan(String prefix, Instant cutoff) {
        return 0; // S3 lifecycle rule
    }

    @Override
    public List<InboundObject> listInbound(String partnerCode) throws IOException {
        String prefix = "inbound/" + partnerCode + "/";
        List<InboundObject> result = new ArrayList<>();
        try {
            for (S3Object o : s3.listObjectsV2Paginator(ListObjectsV2Request.builder().bucket(inboundBucket).prefix(prefix).build()).contents()) {
                String rest = o.key().substring(prefix.length());
                if (!rest.contains("/") && rest.toLowerCase(Locale.ROOT).endsWith(".csv")) {
                    result.add(new InboundObject(o.key(), o.eTag(), o.size()));
                }
            }
        } catch (S3Exception e) {
            throw new IOException("S3 list failed for " + prefix + ": " + e.getMessage(), e);
        }
        return result;
    }

    @Override
    public Path download(InboundObject object) throws IOException {
        Path local = TempFiles.newFile(".csv");
        try (InputStream in = s3.getObject(GetObjectRequest.builder().bucket(inboundBucket).key(object.key()).build())) {
            Files.copy(in, local, StandardCopyOption.REPLACE_EXISTING);
            return local;
        } catch (S3Exception e) {
            throw new IOException("S3 download failed for " + object.key() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void markInbound(InboundObject object, boolean success) throws IOException {
        String target = object.key().replaceFirst("^inbound/", success ? "processed/" : "error/");
        try {
            s3.copyObject(CopyObjectRequest.builder().sourceBucket(inboundBucket).sourceKey(object.key())
                    .destinationBucket(inboundBucket).destinationKey(target).build());
            s3.deleteObject(DeleteObjectRequest.builder().bucket(inboundBucket).key(object.key()).build());
        } catch (S3Exception e) {
            throw new IOException("S3 move failed for " + object.key() + ": " + e.getMessage(), e);
        }
    }
}
