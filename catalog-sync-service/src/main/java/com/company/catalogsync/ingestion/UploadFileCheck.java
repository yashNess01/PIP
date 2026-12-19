package com.company.catalogsync.ingestion;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.exception.BusinessException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * First look at an uploaded file, before anything is read from or written to the database: it must be a .csv,
 * must not be empty or over the size limit, and must really contain text. A wrong file is answered with 400;
 * no run is created and no email is sent. Header, encoding and rows are checked later by {@link FileGuard}.
 * (An upload far over the limit is stopped by Spring before it gets here; GlobalExceptionHandler gives the same answer.)
 */
public final class UploadFileCheck {

    private static final String EXTENSION = ".csv";

    private UploadFileCheck() {
    }

    public static void check(MultipartFile file, long maxBytes) throws IOException {
        String name = file.getOriginalFilename();
        if (name == null || !name.trim().toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            String sent = name == null || name.isBlank() ? "a file without a name" : name.trim();
            throw invalidType("Only .csv files are accepted; you sent " + sent, sent);
        }
        if (file.isEmpty()) {
            throw new BusinessException(400, "EMPTY_FILE", "The uploaded file is empty (" + ReasonCode.F_EMPTY.code() + ")");
        }
        if (file.getSize() > maxBytes) {
            throw tooLarge(maxBytes);
        }
        String problem;
        try (InputStream in = file.getInputStream()) {
            problem = FileGuard.sniff(in);
        }
        if (problem != null) {
            throw invalidType(problem, name.trim());
        }
    }

    /** Names both rules, because an oversized upload is stopped before its file name is known. */
    public static String tooLargeMessage(long maxBytes) {
        return "Only .csv files up to " + maxBytes / (1024 * 1024) + " MB are accepted (" + ReasonCode.F_SIZE.code() + ")";
    }

    public static BusinessException tooLarge(long maxBytes) {
        return new BusinessException(400, "FILE_TOO_LARGE", tooLargeMessage(maxBytes));
    }

    private static BusinessException invalidType(String message, String fileName) {
        return new BusinessException(400, "INVALID_FILE_TYPE", message + " (" + ReasonCode.F_TYPE.code() + ")",
                Map.of("errors", List.of(Map.of("field", "file", "rejectedValue", fileName, "message", message))));
    }
}
