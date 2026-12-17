package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.response.ReasonCodeView;
import com.company.catalogsync.entity.ReasonCodeEntity;
import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.RuleLevel;
import com.company.catalogsync.repository.ReasonCodeRepository;
import com.company.catalogsync.service.TemplateService;
import com.company.catalogsync.util.CsvCells;
import com.company.catalogsync.validation.RuleEngine;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * File template and rules, generated at runtime from the rules themselves and the reason_code table,
 * so the document partners read can never drift from what the service applies.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TemplateServiceImpl implements TemplateService {

    private static final List<List<String>> EXAMPLES = List.of(
            List.of("901234567898", "AMB-TV-55-X1", "Ambient 55 inch 4K Smart TV", "Ambient", "ELEC-TV", "55 inch UHD smart TV",
                    "54999.00", "48999.00", "INR", "18", "852872", "EA", "1", "https://cdn.ambient.example/tv55.jpg", "ACTIVE", "2026-04-01", ""),
            List.of("006381333935", "STB-PEN-10", "Stabilo Pen 10 pack", "Stabilo", "STAT-PEN", "",
                    "250.00", "225.00", "INR", "18", "9608", "PACK", "10", "", "ACTIVE", "", ""));

    private final RuleEngine ruleEngine;
    private final ReasonCodeRepository reasonCodes;
    private final CatalogSyncProperties props;

    @Override
    public List<ReasonCodeView> reasonCodes() {
        log.debug("reasonCodes: fetching reason code catalogue");
        List<ReasonCodeView> result = reasonCodes.findAll().stream()
                .sorted((a, b) -> a.getRuleLevel() == b.getRuleLevel() ? a.getCode().compareTo(b.getCode())
                        : a.getRuleLevel() == RuleLevel.FILE ? -1 : 1)
                .map(r -> new ReasonCodeView(r.getCode(), r.getRuleLevel().dbValue(), r.getFieldName(), r.getDescription(),
                        r.getPartnerAction(), r.getRunOutcome()))
                .toList();
        log.debug("reasonCodes: returned {} reason codes", result.size());
        return result;
    }

    /** Canonical template: header and two valid example rows. */
    @Override
    public String canonicalCsv() {
        log.debug("canonicalCsv: building canonical CSV template");
        String result = csv(CanonicalField.templateColumns().stream().map(CanonicalField::header).toList());
        log.debug("canonicalCsv: canonical CSV template built");
        return result;
    }

    private static String csv(List<String> header) {
        StringBuilder sb = new StringBuilder();
        sb.append(header.stream().map(CsvCells::cell).collect(Collectors.joining(","))).append("\r\n");
        for (List<String> row : EXAMPLES) {
            sb.append(row.stream().map(CsvCells::cell).collect(Collectors.joining(","))).append("\r\n");
        }
        return sb.toString();
    }

    /** Every column, every file and record rule with its reason code and partner action, and the limits in force. */
    @Override
    public Map<String, Object> rules() {
        log.debug("rules: building rules document");
        Map<String, ReasonCodeEntity> texts = reasonCodes.findAll().stream()
                .collect(Collectors.toMap(ReasonCodeEntity::getCode, r -> r));
        List<Map<String, Object>> columns = new ArrayList<>();
        for (CanonicalField f : CanonicalField.templateColumns()) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("name", f.header());
            c.put("required", f.required());
            c.put("format", f.format());
            c.put("example", f.example());
            columns.add(c);
        }
        List<Map<String, Object>> fileRules = texts.values().stream().filter(r -> r.getRuleLevel() == RuleLevel.FILE)
                .sorted((a, b) -> a.getCode().compareTo(b.getCode()))
                .map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("code", r.getCode());
                    m.put("rule", r.getDescription());
                    m.put("outcome", r.getRunOutcome());
                    m.put("partnerAction", r.getPartnerAction());
                    return m;
                }).toList();
        List<Map<String, Object>> recordRules = new ArrayList<>();
        ruleEngine.rules().forEach(rule -> rule.describe().forEach(d -> {
            ReasonCodeEntity t = texts.get(d.code().code());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", d.code().code());
            m.put("field", d.field());
            m.put("constraint", d.constraint());
            m.put("message", t == null ? null : t.getDescription());
            m.put("partnerAction", t == null ? null : t.getPartnerAction());
            recordRules.add(m);
        }));
        for (String code : List.of("R-MALFORMED", "R-DUP-IN-FILE", "R-DUP-CONFLICT", "R-SKU-GTIN-CONFLICT", "R-REJECT-REF")) {
            ReasonCodeEntity t = texts.get(code);
            if (t != null) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("code", code);
                m.put("field", t.getFieldName());
                m.put("constraint", t.getDescription());
                m.put("message", t.getDescription());
                m.put("partnerAction", t.getPartnerAction());
                recordRules.add(m);
            }
        }
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("uploadMaxBytes", props.limits().uploadMax().toBytes());
        limits.put("s3AndFolderMaxBytes", props.limits().fileMax().toBytes());
        limits.put("maxRows", props.limits().maxRows());
        limits.put("maxRowLength", props.limits().maxRowBytes());
        limits.put("encoding", "UTF-8 (BOM accepted)");
        limits.put("defaultRejectThresholdPct", props.defaults().rejectThresholdPct());
        limits.put("defaultDeactivationGuardPct", props.defaults().deactivationGuardPct());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("columns", columns);
        result.put("fileRules", fileRules);
        result.put("recordRules", recordRules);
        result.put("limits", limits);
        log.debug("rules: rules document built, columns={}, fileRules={}, recordRules={}",
                columns.size(), fileRules.size(), recordRules.size());
        return result;
    }
}
