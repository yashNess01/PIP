package com.company.catalogsync.integration.source;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.SourceUnavailableException;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.util.TempFiles;

import lombok.extern.slf4j.Slf4j;
import org.springframework.integration.file.filters.ChainFileListFilter;
import org.springframework.integration.file.filters.FileListFilter;
import org.springframework.integration.file.filters.FileSystemPersistentAcceptOnceFileListFilter;
import org.springframework.integration.file.filters.LastModifiedFileListFilter;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shared folder channel: inbound/{PARTNER_CODE}/*.csv. Uses Spring Integration file filters:
 * only *.csv, ignoring hidden and *.tmp files, stable for 10 s, and claimed once across all instances
 * through the JDBC metadata store. Files move to processed/ or error/ after their run.
 */
@Component
@Slf4j
public class FolderFileSource implements InboundFileSource {

    private static final String CLAIM_PREFIX = "folder:";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

    private final CatalogSyncProperties props;
    private final ConcurrentMetadataStore metadataStore;
    private final FileSystemPersistentAcceptOnceFileListFilter acceptOnce;
    private final FileListFilter<File> filter;

    public FolderFileSource(CatalogSyncProperties props, ConcurrentMetadataStore metadataStore) {
        this.props = props;
        this.metadataStore = metadataStore;
        this.acceptOnce = new FileSystemPersistentAcceptOnceFileListFilter(metadataStore, CLAIM_PREFIX);
        this.acceptOnce.setFlushOnUpdate(true);
        ChainFileListFilter<File> chain = new ChainFileListFilter<>();
        chain.addFilter(files -> Arrays.stream(files).filter(FolderFileSource::isCandidate).toList());
        chain.addFilter(new LastModifiedFileListFilter(props.folder().stableFor().toSeconds()));
        chain.addFilter(acceptOnce);
        this.filter = chain;
    }

    @Override
    public SourceType sourceType() {
        return SourceType.FOLDER;
    }

    @Override
    public List<ClaimedFile> claimNew(PartnerConfig partner) {
        Path dir = props.folder().root().resolve(partner.code());
        File[] files = dir.toFile().listFiles(File::isFile);
        if (files == null || files.length == 0) {
            return List.of();
        }
        List<File> claimed = new ArrayList<>(filter.filterFiles(files));
        claimed.sort(Comparator.comparingLong(File::lastModified));
        List<ClaimedFile> result = new ArrayList<>();
        long max = props.limits().fileMax().toBytes();
        for (File f : claimed) {
            try (InputStream in = Files.newInputStream(f.toPath())) {
                TempFiles.Landed landed = TempFiles.land(in, max, InputFormat.CSV.extension());
                InputFile input = new InputFile(landed.path(), f.getName(), landed.size(), landed.sha256(), InputFormat.CSV, max);
                result.add(new ClaimedFile(input, ok -> move(f.toPath(), dir, ok), () -> acceptOnce.remove(f)));
            } catch (IOException e) {
                log.warn("Could not read {}: {}", f, e.getMessage());
                acceptOnce.remove(f);
            }
        }
        return result;
    }

    @Override
    public List<WaitingFile> peek(PartnerConfig partner) {
        Path dir = props.folder().root().resolve(partner.code());
        if (!Files.isDirectory(dir)) {
            throw new BusinessException(422, "FOLDER_NOT_FOUND", "The inbound folder of " + partner.code()
                    + " does not exist; create " + dir.toString().replace('\\', '/') + " and put the .csv files there");
        }
        File[] files = dir.toFile().listFiles(File::isFile);
        if (files == null) {
            throw new SourceUnavailableException("Cannot read " + dir, null);
        }
        return Arrays.stream(files).sorted(Comparator.comparingLong(File::lastModified))
                .filter(f -> !isIgnored(f)).map(f -> new WaitingFile(f.getName(), state(f))).toList();
    }

    private FileState state(File f) {
        if (!isCandidate(f)) {
            return FileState.NOT_CSV;
        }
        if (System.currentTimeMillis() - f.lastModified() < props.folder().stableFor().toMillis()) {
            return FileState.TOO_NEW;
        }
        // The accept-once filter stores the modified time under prefix + absolute path; the same time means taken before.
        return Long.toString(f.lastModified()).equals(metadataStore.get(CLAIM_PREFIX + f.getAbsolutePath()))
                ? FileState.ALREADY_TAKEN : FileState.READY;
    }

    private void move(Path file, Path dir, boolean success) {
        try {
            Path target = dir.resolve(success ? "processed" : "error");
            Files.createDirectories(target);
            String stamp = LocalDateTime.now(ZoneOffset.UTC).format(STAMP);
            Files.move(file, target.resolve(stamp + "_" + file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("Could not move {}: {}", file, e.getMessage());
        }
    }

    static boolean isCandidate(File f) {
        return !isIgnored(f) && f.getName().toLowerCase(Locale.ROOT).endsWith(".csv");
    }

    /** Hidden files and unfinished copies are nobody's business. */
    private static boolean isIgnored(File f) {
        String name = f.getName().toLowerCase(Locale.ROOT);
        return f.isHidden() || name.startsWith(".") || name.endsWith(".tmp");
    }
}
