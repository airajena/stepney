package io.github.airajena.stepney.backup.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GateTest {

    @Test
    void letsInOnlyTheOpenTerm() {
        Gate gate = Gate.NEVER_OPENED.open(8);

        assertThat(Gate.NEVER_OPENED.letsIn(0)).isFalse();
        assertThat(gate.letsIn(7)).isFalse();
        assertThat(gate.letsIn(8)).isTrue();
        assertThat(gate.letsIn(9)).isFalse();
    }

    @Test
    void aFrozenCopyCannotOpenATermThatIsOver() {
        Gate closed = Gate.NEVER_OPENED.open(8).close(8);

        assertThat(closed.letsIn(8)).isFalse();
        assertThat(closed.letsIn(0)).isFalse();
        assertThat(closed.open(8)).isEqualTo(closed);
        assertThat(closed.close(8)).isEqualTo(closed);
        assertThat(closed.open(9).letsIn(9)).isTrue();
    }

    @Test
    void aTermThatNeverOpenedCanBeOverToo() {
        assertThat(Gate.NEVER_OPENED.close(8).open(8).letsIn(8)).isFalse();
    }

    @Test
    void oldMessagesDoNotDisturbANewerTerm() {
        Gate gate = Gate.NEVER_OPENED.open(8).close(8).open(10);

        assertThat(gate.close(8)).isEqualTo(gate);
        assertThat(gate.open(9)).isEqualTo(gate);
    }
}
