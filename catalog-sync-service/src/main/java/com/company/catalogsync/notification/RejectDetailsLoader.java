package com.company.catalogsync.notification;

import com.company.catalogsync.entity.ReasonCodeEntity;
import com.company.catalogsync.entity.RejectedRecordEntity;
import com.company.catalogsync.export.RejectFileWriter;
import com.company.catalogsync.model.RejectLine;
import com.company.catalogsync.repository.ReasonCodeRepository;
import com.company.catalogsync.repository.RejectedRecordRepository;
import com.company.catalogsync.repository.SyncRunRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the rejected rows of a run, with the reason descriptions and fixes from reason_code, for the
 * supplier's run summary email. The notification event itself carries counts only (no product data travels
 * through SNS/SQS); the rows are read from the database when the email is built.
 */
@Component
@RequiredArgsConstructor
public class RejectDetailsLoader {

    private static final TypeReference<List<Map<String, String>>> REASONS = new TypeReference<>() { };

    private final SyncRunRepository runs;
    private final RejectedRecordRepository rejects;
    private final ReasonCodeRepository reasonCodes;
    private final JsonMapper json;
    private final RejectFileWriter rejectFile;

    /** Every reason of every rejected row of the run, in file order. Empty if the run is unknown. */
    @Transactional(readOnly = true)
    public List<RejectLine> load(String runUuid) {
        var run = runs.findByRunUuid(runUuid);
        if (run.isEmpty()) {
            return List.of();
        }
        Map<String, ReasonCodeEntity> codes = new HashMap<>();
        reasonCodes.findAll().forEach(rc -> codes.put(rc.getCode(), rc));
        List<RejectLine> lines = new ArrayList<>();
        for (RejectedRecordEntity r : rejects.findByRunIdOrderByRowNum(run.get().getId())) {
            List<Map<String, String>> reasons = json.readValue(r.getReasons(), REASONS);
            if (reasons.isEmpty()) {
                reasons = List.of(Map.of("code", r.getPrimaryReasonCode()));
            }
            for (Map<String, String> reason : reasons) {
                String code = reason.get("code");
                ReasonCodeEntity rc = codes.get(code);
                lines.add(new RejectLine(r.getRowNum(), r.getPartnerSku(), r.getGtin(), reason.get("field"), reason.get("value"),
                        code, rc == null ? code : rc.getDescription(), reason.get("message"),
                        rc == null ? null : rc.getPartnerAction(), r.getRejectRef()));
            }
        }
        return lines;
    }
    /**
     * The rejected-rows file for the summary email (the same file as the rejects export): one line per rejected
     * row with the partner's columns as sent, error_description and how_to_fix. Empty if the run is unknown.
     */
    @Transactional(readOnly = true)
    public Optional<byte[]> rejectsFile(String runUuid) {
        return runs.findByRunUuid(runUuid).map(rejectFile::toBytes);
    }
}
