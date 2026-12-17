package com.company.catalogsync.service;

import com.company.catalogsync.dto.response.ReasonCodeView;

import java.util.List;
import java.util.Map;

/** See {@link TemplateServiceImpl} for the implementation. */
public interface TemplateService {

    List<ReasonCodeView> reasonCodes();

    /** Canonical template: header and two valid example rows. */
    String canonicalCsv();

    /** Every column, every file and record rule with its reason code and partner action, and the limits in force. */
    Map<String, Object> rules();
}
