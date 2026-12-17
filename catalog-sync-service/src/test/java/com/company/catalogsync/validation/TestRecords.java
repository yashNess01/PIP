package com.company.catalogsync.validation;

import com.company.catalogsync.model.RawRecord;
import com.company.catalogsync.validation.rules.CurrencyRule;
import com.company.catalogsync.validation.rules.DateRules;
import com.company.catalogsync.validation.rules.GtinRule;
import com.company.catalogsync.validation.rules.ImageUrlRule;
import com.company.catalogsync.validation.rules.PriceRule;
import com.company.catalogsync.validation.rules.ReferenceDataRules;
import com.company.catalogsync.validation.rules.RequiredFieldsRule;
import com.company.catalogsync.validation.rules.TextRules;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builders for records and the rule engine as configured by default. */
public final class TestRecords {

    private TestRecords() {
    }

    public static ValidationSettings settings() {
        return new ValidationSettings(Set.of("ELEC-TV", "ELEC-AUD", "STAT-PEN"),
                Set.of(new BigDecimal("0"), new BigDecimal("5"), new BigDecimal("18"), new BigDecimal("40")),
                new BigDecimal("10000000.00"), Set.of("EA", "KG", "PACK"), "INR");
    }

    public static RuleEngine engine() {
        ValidationSettings s = settings();
        return new RuleEngine(List.of(new RequiredFieldsRule(), new GtinRule(), new TextRules(), new ImageUrlRule(),
                new PriceRule(s), new ReferenceDataRules(s), new CurrencyRule(s), new DateRules(s, CLOCK)), s);
    }

    /** "Today" for the date rules: 9 Dec 2026, 10:00 IST. */
    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-09T04:30:00Z"), ZoneId.of("Asia/Kolkata"));

    /** A valid canonical row; pass overrides as column, value pairs. */
    public static RawRecord row(String... overrides) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("gtin", "901234567898");
        v.put("partner_sku", "AMB-TV-55");
        v.put("product_name", "Ambient 55 inch TV");
        v.put("brand", "Ambient");
        v.put("category", "ELEC-TV");
        v.put("description", "UHD smart TV");
        v.put("mrp", "54999.00");
        v.put("price", "48999.00");
        v.put("currency", "INR");
        v.put("gst_rate", "18");
        v.put("hsn_code", "852872");
        v.put("unit_of_measure", "EA");
        v.put("net_quantity", "1");
        v.put("image_url", "https://cdn.ambient.example/tv.jpg");
        v.put("status", "ACTIVE");
        v.put("launch_date", "2026-04-01");
        for (int i = 0; i + 1 < overrides.length; i += 2) {
            v.put(overrides[i], overrides[i + 1]);
        }
        return RawRecord.ok(2, v, String.join(",", v.values()));
    }
}
