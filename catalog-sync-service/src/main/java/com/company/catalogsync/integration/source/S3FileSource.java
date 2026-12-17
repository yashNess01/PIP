package com.company.catalogsync.integration.source;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.SourceUnavailableException;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.TempFiles;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * S3 channel: new *.csv objects under inbound/{PARTNER_CODE}/ of the inbound bucket (or the
 * filesystem fallback). Each object is claimed once (key + ETag) in the JDBC metadata store, so only
 * one instance processes it, then moved to processed/ or error/.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class S3FileSource implements InboundFileSource {

    private final ObjectStorage storage;
    private final ConcurrentMetadataStore metadataStore;
    private final CatalogSyncProperties props;

    @Override
    public SourceType sourceType() {
        return SourceType.S3;
    }

    @Override
    public List<ClaimedFile> claimNew(PartnerConfig partner) {
        List<ObjectStorage.InboundObject> objects = list(partner);
        List<ClaimedFile> result = new ArrayList<>();
        long max = props.limits().fileMax().toBytes();
        for (ObjectStorage.InboundObject o : objects) {
            String claimKey = claimKey(o);
            if (metadataStore.putIfAbsent(claimKey, Instant.now().toString()) != null) {
                continue; // already claimed by this or another instance
            }
            try {
                Path local = storage.download(o);
                TempFiles.Landed landed;
                try (InputStream in = Files.newInputStream(local)) {
                    landed = TempFiles.land(in, max, InputFormat.CSV.extension());
                } finally {
                    Files.deleteIfExists(local);
                }
                InputFile input = new InputFile(landed.path(), o.fileName(), Math.max(landed.size(), o.size()),
                        landed.sha256(), InputFormat.CSV, max);
                result.add(new ClaimedFile(input, ok -> mark(o, ok), () -> metadataStore.remove(claimKey)));
            } catch (IOException e) {
                log.warn("Could not download {}: {}", o.key(), e.getMessage());
                metadataStore.remove(claimKey);
            }
        }
        return result;
    }

    @Override
    public List<WaitingFile> peek(PartnerConfig partner) {
        return list(partner).stream().map(o -> new WaitingFile(o.fileName(),
                metadataStore.get(claimKey(o)) == null ? FileState.READY : FileState.ALREADY_TAKEN)).toList();
    }

    private List<ObjectStorage.InboundObject> list(PartnerConfig partner) {
        try {
            return storage.listInbound(partner.code());
        } catch (IOException e) {
            throw new SourceUnavailableException(
                    "Cannot list inbound objects for " + partner.code() + ": " + e.getMessage(), e);
        }
    }

    private static String claimKey(ObjectStorage.InboundObject o) {
        return "s3:" + o.key() + ":" + o.etag();
    }

    private void mark(ObjectStorage.InboundObject o, boolean success) {
        try {
            storage.markInbound(o, success);
        } catch (IOException e) {
            log.warn("Could not move {}: {}", o.key(), e.getMessage());
        }
    }
}
