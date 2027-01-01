package io.github.airajena.stepney.permit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PermissionTest {

    private static final long THREE_SECONDS = 3_000_000_000L;
    private static final SharedRecord MAIN = record(Phase.MAIN);

    @ParameterizedTest
    @ValueSource(longs = {0, 5_000, -7_000_000_000L, Long.MAX_VALUE, Long.MAX_VALUE - 1_000, Long.MIN_VALUE})
    void runsOutThreeSecondsAfterTheReadWasStartedEvenIfTheTimerWrapsAround(long started) {
        Permission permission = new Permission(MAIN, started);

        assertThat(permission.activeBankAt(started)).contains(Bank.MAIN);
        assertThat(permission.activeBankAt(started + THREE_SECONDS - 1)).contains(Bank.MAIN);
        assertThat(permission.activeBankAt(started + THREE_SECONDS)).isEmpty();
        assertThat(permission.recordAt(started + THREE_SECONDS)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"MAIN, MAIN", "TO_BACKUP,", "BACKUP, BACKUP", "TO_MAIN,"})
    void nobodyMayAnswerDuringASwitch(Phase phase, Bank active) {
        assertThat(new Permission(record(phase), 0).activeBankAt(1)).isEqualTo(Optional.ofNullable(active));
    }

    @Test
    void aReadThatStartedLaterWinsEvenIfItCameBackFirst() {
        Permission older = new Permission(MAIN, Long.MAX_VALUE);
        Permission newer = new Permission(record(Phase.TO_BACKUP), Long.MAX_VALUE + 1);

        assertThat(older.orNewer(newer)).isSameAs(newer);
        assertThat(newer.orNewer(older)).isSameAs(newer);
    }

    /** The argument of design section 4: 3 s permission, 2 s deadline, 0.5 s margin. */
    @Test
    void theWaitsFollowFromTheOtherTimes() {
        assertThat(FixedTimes.FULL_WAIT).isEqualTo(Duration.ofMillis(5_500));
        assertThat(FixedTimes.RETURN_WAIT).isEqualTo(Duration.ofMillis(2_500));
    }

    @Test
    void aRecordWithoutTermOrCeilingIsRefused() {
        Money ceiling = Money.ofPaise(1);
        assertThat(new SharedRecord(Phase.MAIN, 1, Cover.COVERED, ceiling).term())
                .isEqualTo(1);
        assertThatThrownBy(() -> new SharedRecord(Phase.MAIN, 0, Cover.COVERED, ceiling))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SharedRecord(Phase.MAIN, 1, Cover.COVERED, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static SharedRecord record(Phase phase) {
        return new SharedRecord(phase, 7, Cover.COVERED, Money.ofPaise(200_000));
    }
}
