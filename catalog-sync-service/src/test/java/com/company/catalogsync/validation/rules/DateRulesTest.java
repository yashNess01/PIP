package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.TestRecords;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static com.company.catalogsync.enums.CanonicalField.DISCONTINUE_DATE;
import static com.company.catalogsync.enums.CanonicalField.LAUNCH_DATE;
import static com.company.catalogsync.validation.rules.RuleTestSupport.codes;
import static com.company.catalogsync.validation.rules.RuleTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

/** "Today" is fixed at 9 Dec 2026 (IST), so the latest allowed date is 9 Dec 2027. */
@DisplayName("Date rules (R-DATE-FORMAT, R-DATE-RANGE, R-DATE-ORDER)")
class DateRulesTest {

    private final DateRules rule = new DateRules(TestRecords.settings(), TestRecords.CLOCK);

    @ParameterizedTest(name = "launch_date {0} is valid")
    @ValueSource(strings = {"2000-01-01", "2024-02-29", "2026-12-09", "2027-12-09"})
    void acceptsRealDatesInsideTheWindow(String date) {
        assertThat(run(rule, LAUNCH_DATE, date)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" -> R-DATE-FORMAT")
    @ValueSource(strings = {"2026-02-30", "2025-02-29", "2026-13-01", "2026-4-1", "01-04-2026", "2026/04/01", "20260401", "tomorrow"})
    void rejectsImpossibleOrNonIsoDates(String date) {
        List<Violation> v = run(rule, LAUNCH_DATE, date);
        assertThat(codes(v)).containsExactly(ReasonCode.R_DATE_FORMAT);
        assertThat(v.get(0).message()).contains("yyyy-MM-dd");
    }

    @ParameterizedTest(name = "{0} -> R-DATE-RANGE")
    @ValueSource(strings = {"1999-12-31", "1900-01-01", "2027-12-10", "2099-01-01"})
    void rejectsDatesOutsideTheWindow(String date) {
        List<Violation> v = run(rule, LAUNCH_DATE, date);
        assertThat(codes(v)).containsExactly(ReasonCode.R_DATE_RANGE);
        assertThat(v.get(0).message()).contains("between 2000-01-01 and 2027-12-09");
    }

    @Test
    void discontinueDateBeforeLaunchDateIsRejected() {
        List<Violation> v = run(rule, LAUNCH_DATE, "2026-06-01", DISCONTINUE_DATE, "2026-05-01");
        assertThat(codes(v)).containsExactly(ReasonCode.R_DATE_ORDER);
        assertThat(v.get(0).field()).isEqualTo("discontinue_date");
    }

    @Test
    void sameDayLaunchAndDiscontinueIsAllowed() {
        assertThat(run(rule, LAUNCH_DATE, "2026-06-01", DISCONTINUE_DATE, "2026-06-01")).isEmpty();
    }

    @Test
    void orderIsNotCheckedWhenADateIsAlreadyInvalid() {
        assertThat(codes(run(rule, LAUNCH_DATE, "2026-06-31", DISCONTINUE_DATE, "2026-05-01")))
                .containsExactly(ReasonCode.R_DATE_FORMAT);
    }

    @Test
    void bothDatesAreOptional() {
        assertThat(run(rule)).isEmpty();
        assertThat(run(rule, DISCONTINUE_DATE, "2026-05-01")).isEmpty();
    }

    @Test
    void todayIsTakenInIndianTimeNotUtc() {
        // 9 Dec 2026 20:00 UTC is already 10 Dec 01:30 in India, so 10 Dec 2027 is exactly one year ahead
        Clock lateEveningUtc = Clock.fixed(Instant.parse("2026-12-09T20:00:00Z"), ZoneOffset.UTC);
        DateRules indian = new DateRules(TestRecords.settings(), lateEveningUtc);
        assertThat(run(indian, LAUNCH_DATE, "2027-12-10")).isEmpty();
    }
}
