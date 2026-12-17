package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;
import com.company.catalogsync.validation.ValidationSettings;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Optional;

/**
 * R-DATE-FORMAT, R-DATE-RANGE, R-DATE-ORDER for launch_date and discontinue_date.
 * <ul>
 *   <li>Format: strict ISO yyyy-MM-dd and a real calendar date (2026-02-30 and 2026-4-1 are rejected).</li>
 *   <li>Range: not before the configured earliest date (2000-01-01) and not more than the configured number
 *       of days (365) after today in the market time zone (IST).</li>
 *   <li>Order: discontinue_date on or after launch_date, checked only when both dates are valid.</li>
 * </ul>
 */
public class DateRules implements ValidationRule {

    /** "uuuu" with STRICT resolving rejects impossible dates instead of rolling them over. */
    private static final DateTimeFormatter ISO_STRICT = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);

    private final ValidationSettings settings;
    private final Clock clock;

    public DateRules(ValidationSettings settings, Clock clock) {
        this.settings = settings;
        this.clock = clock.withZone(settings.zone());
    }

    @Override
    public int order() {
        return 400;
    }

    @Override
    public List<RuleDescription> describe() {
        String fields = CanonicalField.LAUNCH_DATE.header() + ", " + CanonicalField.DISCONTINUE_DATE.header();
        return List.of(
                new RuleDescription(ReasonCode.R_DATE_FORMAT, fields, "yyyy-MM-dd and a real calendar date"),
                new RuleDescription(ReasonCode.R_DATE_RANGE, fields, "From " + settings.earliestDate() + " to "
                        + settings.maxDaysAhead() + " days after today (" + settings.zone() + ")"),
                new RuleDescription(ReasonCode.R_DATE_ORDER, CanonicalField.DISCONTINUE_DATE.header(),
                        "On or after launch_date"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        LocalDate today = LocalDate.now(clock);
        Optional<LocalDate> launch = check(record, CanonicalField.LAUNCH_DATE, today, violations);
        Optional<LocalDate> end = check(record, CanonicalField.DISCONTINUE_DATE, today, violations);
        if (launch.isPresent() && end.isPresent() && end.get().isBefore(launch.get())) {
            violations.add(Violation.of(ReasonCode.R_DATE_ORDER, CanonicalField.DISCONTINUE_DATE.header(),
                    "discontinue_date " + end.get() + " is before launch_date " + launch.get(), end.get().toString()));
        }
    }

    /** Returns the date only when it passed format and range, so the order check compares sane values. */
    private Optional<LocalDate> check(CanonicalRecord record, CanonicalField field, LocalDate today, List<Violation> violations) {
        String raw = record.get(field);
        if (raw == null) {
            return Optional.empty();
        }
        String name = field.header();
        LocalDate date;
        try {
            date = LocalDate.parse(raw, ISO_STRICT);
        } catch (DateTimeParseException e) {
            violations.add(Violation.of(ReasonCode.R_DATE_FORMAT, name,
                    name + " " + raw + " is not a valid date in yyyy-MM-dd format", raw));
            return Optional.empty();
        }
        LocalDate latest = today.plusDays(settings.maxDaysAhead());
        if (date.isBefore(settings.earliestDate()) || date.isAfter(latest)) {
            violations.add(Violation.of(ReasonCode.R_DATE_RANGE, name,
                    name + " " + raw + " must be between " + settings.earliestDate() + " and " + latest, raw));
            return Optional.empty();
        }
        return Optional.of(date);
    }
}
