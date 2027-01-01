package io.github.airajena.stepney.sim;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Thousands of random runs (NFR-1, NFR-2). Repeat one with {@code --seed}, see the simulator guide. */
class RandomRunsTest {

    private static final int SEEDS = 10_000;

    @Test
    void theRealRulesKeepEveryGuarantee() {
        Map<String, Integer> counts = new TreeMap<>();
        List<String> broken = LongStream.range(0, SEEDS)
                .parallel()
                .mapToObj(seed -> {
                    World.Result result = World.run(seed);
                    synchronized (counts) {
                        result.counts().forEach((what, count) -> counts.merge(what, count, Integer::sum));
                    }
                    return result.broken().isEmpty() ? "" : "seed " + seed + ": " + result.broken();
                })
                .filter(line -> !line.isEmpty())
                .toList();

        assertThat(broken).isEmpty();
        // Runs in which nothing happens would prove nothing.
        assertThat(counts)
                .containsKeys(
                        "backup opened COVERED",
                        "backup opened REJOINING",
                        "backup opened UNCOVERED",
                        "covered again",
                        "answers held",
                        "accounts overspent",
                        "cancelled",
                        "return given up",
                        "case PAID_WHILE_FROZEN");
    }

    /** Those left out are too rare in random runs. {@link SequenceTest} catches them. */
    @ParameterizedTest
    @EnumSource(
            mode = EnumSource.Mode.EXCLUDE,
            names = {
                "ANSWER_BEFORE_BACKUP_KNOWS",
                "STOP_HOLDING_WITHOUT_TELLING",
                "COVERED_WITHOUT_WAIT",
                "REPEAT_LATE_YES_UNCHECKED",
                "OPEN_MAIN_WITHOUT_TOTALS",
                "REPEAT_WITHOUT_SAVING_TRY"
            })
    void everyPlantedMistakeIsCaught(Mistake mistake) {
        assertThat(LongStream.range(0, SEEDS)
                        .parallel()
                        .anyMatch(seed ->
                                mistake.isCaughtBy(World.run(Scenario.random(seed), mistake, seed, null, null))))
                .isTrue();
    }

    @Test
    void theSameSeedGivesTheSameRun() {
        for (long seed = 0; seed < 20; seed++) {
            List<String> first = new ArrayList<>();
            List<String> second = new ArrayList<>();
            World.run(Scenario.random(seed), Conduct.REAL, seed, null, first::add);
            World.run(Scenario.random(seed), Conduct.REAL, seed, null, second::add);

            assertThat(first).hasSizeGreaterThan(50).isEqualTo(second);
        }
    }
}
