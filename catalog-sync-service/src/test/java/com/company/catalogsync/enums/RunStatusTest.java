package com.company.catalogsync.enums;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunStatusTest {

    @Test
    void runningCanReachEveryOutcome() {
        assertThat(RunStatus.IN_PROGRESS.canMoveTo(RunStatus.SUCCEEDED)).isTrue();
        assertThat(RunStatus.IN_PROGRESS.canMoveTo(RunStatus.QUARANTINED)).isTrue();
        assertThat(RunStatus.IN_PROGRESS.canMoveTo(RunStatus.VALIDATED)).isTrue();
        assertThat(RunStatus.IN_PROGRESS.canMoveTo(RunStatus.FAILED)).isTrue();
    }

    @Test
    void quarantinedIsDecidedByAdmin() {
        assertThat(RunStatus.QUARANTINED.canMoveTo(RunStatus.SUCCEEDED)).isTrue();
        assertThat(RunStatus.QUARANTINED.canMoveTo(RunStatus.COMPLETED_WITH_REJECTS)).isTrue();
        assertThat(RunStatus.QUARANTINED.canMoveTo(RunStatus.DISCARDED)).isTrue();
        assertThat(RunStatus.QUARANTINED.isFinal()).isFalse();
    }

    @Test
    void finalStatusesCannotMove() {
        assertThatThrownBy(() -> RunStatus.SUCCEEDED.moveTo(RunStatus.IN_PROGRESS)).isInstanceOf(IllegalStateException.class);
        assertThat(RunStatus.DISCARDED.isFinal()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(RunStatus.class)
    void dbValueRoundTrips(RunStatus status) {
        assertThat(RunStatus.fromDb(status.dbValue())).isEqualTo(status);
    }
}
