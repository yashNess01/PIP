package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.util.Decimals;
import com.company.catalogsync.validation.ValidationRule;
import com.company.catalogsync.validation.ValidationSettings;

import lombok.RequiredArgsConstructor;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** R-CATEGORY, R-GST-RATE, R-HSN-FORMAT, R-STATUS, R-UNIT-OF-MEASURE: values checked against lists. */
@RequiredArgsConstructor
public class ReferenceDataRules implements ValidationRule {

    private static final Pattern HSN = Pattern.compile("\\d{4}|\\d{6}|\\d{8}");
    private final ValidationSettings settings;

    @Override
    public int order() {
        return 400;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(
                new RuleDescription(ReasonCode.R_CATEGORY, "category", "One of " + new TreeSet<>(settings.categories())),
                new RuleDescription(ReasonCode.R_GST_RATE, "gst_rate", "One of " + new TreeSet<>(settings.gstRates().stream()
                        .map(BigDecimal::toPlainString).toList())),
                new RuleDescription(ReasonCode.R_HSN_FORMAT, "hsn_code", "4, 6 or 8 digits"),
                new RuleDescription(ReasonCode.R_STATUS, "status", "ACTIVE or DISCONTINUED"),
                new RuleDescription(ReasonCode.R_UNIT_OF_MEASURE, "unit_of_measure, net_quantity", "Unit one of " + new TreeSet<>(settings.units())
                        + "; quantity a positive number"));
    }

    @Override
    public void validate(CanonicalRecord r, List<Violation> violations) {
        String category = r.get(CanonicalField.CATEGORY);
        if (category != null && !settings.categories().contains(category.toUpperCase())) {
            violations.add(Violation.of(ReasonCode.R_CATEGORY, "category", "category " + category + " is not a known category code", category));
        }
        String gst = r.get(CanonicalField.GST_RATE);
        if (gst != null) {
            Optional<BigDecimal> rate = Decimals.parsePrice(gst);
            if (rate.isEmpty() || !settings.isGstRateAllowed(rate.get())) {
                violations.add(Violation.of(ReasonCode.R_GST_RATE, "gst_rate", "gst_rate " + gst + " is not an allowed GST rate", gst));
            }
        }
        String hsn = r.get(CanonicalField.HSN_CODE);
        if (hsn != null && !HSN.matcher(hsn).matches()) {
            violations.add(Violation.of(ReasonCode.R_HSN_FORMAT, "hsn_code", "hsn_code " + hsn + " must be 4, 6 or 8 digits", hsn));
        }
        String status = r.get(CanonicalField.STATUS);
        if (status != null && !status.equalsIgnoreCase(ProductStatus.ACTIVE.name())
                && !status.equalsIgnoreCase(ProductStatus.DISCONTINUED.name())) {
            violations.add(Violation.of(ReasonCode.R_STATUS, "status", "status " + status + " must be ACTIVE or DISCONTINUED", status));
        }
        String unitOfMeasure = r.get(CanonicalField.UNIT_OF_MEASURE);
        if (unitOfMeasure != null && !settings.units().contains(unitOfMeasure.toUpperCase())) {
            violations.add(Violation.of(ReasonCode.R_UNIT_OF_MEASURE, "unit_of_measure", "unit_of_measure " + unitOfMeasure + " is not a known unit", unitOfMeasure));
        }
        String qty = r.get(CanonicalField.NET_QUANTITY);
        if (qty != null) {
            Optional<BigDecimal> q = Decimals.parseNumber(qty);
            if (q.isEmpty() || q.get().signum() <= 0) {
                violations.add(Violation.of(ReasonCode.R_UNIT_OF_MEASURE, "net_quantity", "net_quantity " + qty + " must be a positive number", qty));
            }
        }
    }
}
