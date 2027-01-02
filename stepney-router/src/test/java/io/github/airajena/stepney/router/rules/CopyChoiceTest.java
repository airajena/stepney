package io.github.airajena.stepney.router.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.PureRules;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CopyChoiceTest {

    @Test
    void healthyCopiesTakeTurns() {
        assertThat(IntStream.range(0, 5).map(turn -> CopyChoice.next(turn, List.of(true, true, true))))
                .containsExactly(0, 1, 2, 0, 1);
    }

    @Test
    void aCopyThatCannotBeReachedIsLeftOut() {
        assertThat(IntStream.range(0, 4).map(turn -> CopyChoice.next(turn, List.of(true, false))))
                .containsOnly(0);
        assertThat(IntStream.range(0, 3).map(turn -> CopyChoice.next(turn, List.of(false, true, true))))
                .containsExactly(1, 1, 2);
    }

    @Test
    void ifNoneCanBeReachedOneOfThemIsTriedAnyway() {
        assertThat(IntStream.range(0, 3).map(turn -> CopyChoice.next(turn, List.of(false, false))))
                .containsExactly(0, 1, 0);
    }

    @Test
    void theTurnMayOverflow() {
        assertThat(CopyChoice.next(Integer.MIN_VALUE + 1, List.of(true, true))).isEqualTo(1);
    }

    @Test
    void rulesArePlainJava() {
        PureRules.check("io.github.airajena.stepney.router.rules");
    }
}
