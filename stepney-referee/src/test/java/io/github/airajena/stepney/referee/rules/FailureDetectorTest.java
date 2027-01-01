package io.github.airajena.stepney.referee.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FailureDetectorTest {

    @ParameterizedTest(name = "{0} tries, {1} answered, test call {2}: silent {3}")
    @CsvSource({
        // Busy: 4 slots with 5 tries are 20. The payments decide, whatever the test call says.
        "5, 0, true, true",
        "5, 2, true, true",
        "5, 3, false, false",
        "6, 3, false, false",
        // Quiet: the test call decides, whatever the few payments say.
        "4, 0, true, false",
        "4, 4, false, true",
        "0, 0, true, false",
        "0, 0, false, true"
    })
    void judgesFourEqualSlots(int tries, int answered, boolean testCallAnswered, boolean silent) {
        assertThat(FailureDetector.isSilent(Collections.nCopies(4, new Slot(tries, answered, testCallAnswered))))
                .isEqualTo(silent);
    }

    @Test
    void oneGoodSlotIsEnoughToWait() {
        Slot bad = new Slot(50, 0, false);
        Slot good = new Slot(50, 50, true);

        assertThat(FailureDetector.isSilent(List.of(bad, bad, bad, bad))).isTrue();
        assertThat(FailureDetector.isSilent(List.of(good, bad, bad, bad))).isFalse();
        assertThat(FailureDetector.isSilent(List.of(bad, bad, bad, good))).isFalse();
    }

    @Test
    void fewerSlotsProveNothing() {
        assertThat(FailureDetector.isSilent(Collections.nCopies(3, new Slot(50, 0, false))))
                .isFalse();
        assertThat(FailureDetector.isSilent(List.of())).isFalse();
    }

    @Test
    void anEmptySlotInABusyTimeIsJudgedByTheTestCall() {
        Slot bad = new Slot(50, 0, false);

        assertThat(FailureDetector.isSilent(List.of(bad, bad, bad, new Slot(0, 0, false))))
                .isTrue();
        assertThat(FailureDetector.isSilent(List.of(bad, bad, bad, new Slot(0, 0, true))))
                .isFalse();
    }

    @Test
    void impossibleCountsAreRefused() {
        assertThatThrownBy(() -> new Slot(1, 2, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Slot(1, -1, true)).isInstanceOf(IllegalArgumentException.class);
    }
}
