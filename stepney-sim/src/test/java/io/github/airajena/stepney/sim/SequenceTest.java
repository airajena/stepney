package io.github.airajena.stepney.sim;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.sim.Scenario.Cut;
import io.github.airajena.stepney.sim.Scenario.Payment;
import io.github.airajena.stepney.sim.World.Delays;
import io.github.airajena.stepney.sim.World.Result;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Sequences that random runs hit too rarely. The story is fixed, and the small details differ from seed to seed: which
 * copy gets a message, and how long each step takes. The real rules must survive every one of them, and the planted
 * mistake must not.
 */
class SequenceTest {

    private static final int SEEDS = 200;
    private static final long NEVER_ARRIVES = 1_000_000;

    /**
     * Try 1 is approved, but its answer is lost. Try 2 gets stuck. Try 3 gets the same yes, and the shop hears it. After
     * the crash, try 2 comes out at the backup, which says no. The yes must win, and it only does if the main bank saved
     * that it answered try 3.
     */
    @Test
    void aStuckTryComesOutAfterTheShopHeardTheAnswerToANewerOne() {
        Scenario scenario = scenario(
                200_00,
                5_000_00,
                List.of(new Payment("tv", "riya", 4_000_00, 5_000, 3)),
                List.of(new Cut("main", "backup", new Span(0, 60_000))),
                Map.of("main", List.of(new Span(9_600, 40_000))));
        Supplier<Delays> delays = () -> new Delays() {
            private boolean firstAnswer = true;

            @Override
            public long of(String from, String to, String what) {
                if (what.equals("pay tv 2") && to.startsWith("router")) {
                    return 15_000;
                }
                if (what.equals("answer") && from.startsWith("main") && firstAnswer) {
                    firstAnswer = false;
                    return NEVER_ARRIVES;
                }
                return 10;
            }
        };

        onlyTheMistakeFails(Mistake.REPEAT_WITHOUT_SAVING_TRY, scenario, delays);
    }

    /**
     * The main bank saves a big payment, holds the answer, and crashes before the backup knows. The backup opens and
     * gives the same money to somebody else. Then the main bank comes back and sends its update, and the big payment is
     * tried again. The simulation found this one (seed 68217), and the first design allowed it.
     */
    @Test
    void anUpdateArrivesAfterTheBackupHasSpentTheMoney() {
        Scenario scenario = scenario(
                200_00,
                5_000_00,
                List.of(
                        new Payment("car", "riya", 5_000_00, 5_000, 12),
                        // Stands for the many small things that the backup approves in the meantime.
                        new Payment("trip", "riya", 5_000_00, 16_000, 3)),
                List.of(new Cut("main", "backup", new Span(4_900, 5_700))),
                Map.of("main", List.of(new Span(5_600, 19_000))));
        // Tries 4 to 8 are lost. Try 9 gets through after the update.
        Delays delays = (_, _, what) -> what.matches("pay car [4-8]") ? NEVER_ARRIVES : 10;

        onlyTheMistakeFails(Mistake.REPEAT_LATE_YES_UNCHECKED, scenario, () -> delays);
    }

    /** The link breaks, and the main bank crashes before the record says so. */
    @Test
    void theLinkBreaksJustBeforeTheCrash() {
        List<Payment> payments = Stream.concat(
                        burst("before", "riya", 300_00, 10, 11_000, 40),
                        burst("after", "riya", 500_00, 10, 20_500, 200))
                .toList();
        Scenario scenario = scenario(
                500_00,
                5_000_00,
                payments,
                List.of(
                        new Cut("main", "backup", new Span(9_990, 60_000)),
                        // So that the record stays as it is until the crash.
                        new Cut("main", "referee", new Span(9_990, 60_000))),
                Map.of("main", List.of(new Span(12_000, 40_000))));

        onlyTheMistakeFails(Mistake.ANSWER_BEFORE_BACKUP_KNOWS, scenario, () -> (_, _, _) -> 10);
        onlyTheMistakeFails(Mistake.STOP_HOLDING_WITHOUT_TELLING, scenario, () -> (_, _, _) -> 10);
    }

    /** One copy of the main bank still believes that it need not hold answers, when the record says COVERED again. */
    @Test
    void oneCopyIsLateToHearThatItMustHoldAnswersAgain() {
        List<Payment> payments = Stream.concat(
                        burst("before", "riya", 300_00, 12, 11_000, 40),
                        burst("after", "riya", 500_00, 10, 21_500, 200))
                .toList();
        Scenario scenario = scenario(
                500_00,
                5_000_00,
                payments,
                List.of(
                        new Cut("main", "backup", new Span(5_000, 9_500)),
                        new Cut("main1", "etcd", new Span(9_450, 60_000)),
                        new Cut("main", "backup", new Span(10_900, 60_000)),
                        new Cut("main", "referee", new Span(10_900, 60_000))),
                Map.of("main", List.of(new Span(12_000, 40_000))));

        onlyTheMistakeFails(Mistake.COVERED_WITHOUT_WAIT, scenario, () -> (_, _, _) -> 10);
    }

    /** The last decisions of the backup cannot reach the main bank, and somebody starts the return anyway. */
    @Test
    void theMergeIsNotCompleteWhenTheReturnStarts() {
        Scenario scenario = scenario(
                500_00,
                5_000_00,
                List.of(new Payment("tea", "riya", 20_00, 20_000, 3)),
                List.of(new Cut("merge", "main", new Span(0, 58_000))),
                Map.of("main", List.of(new Span(5_000, 30_000))));

        onlyTheMistakeFails(Mistake.OPEN_MAIN_WITHOUT_TOTALS, scenario, () -> (_, _, _) -> 10);
    }

    /** Both referees stop in the middle of the return. The next one must carry on, and not open the backup by mistake. */
    @Test
    void theRefereesStopInTheMiddleOfTheReturn() {
        Scenario scenario = new Scenario(
                500_00,
                Map.of("riya", 5_000_00L),
                List.of(new Payment("tea", "riya", 20_00, 18_000, 3)),
                List.of(),
                List.of(),
                Map.of("main", List.of(new Span(5_000, 20_000)), "referee", List.of(new Span(25_500, 32_000))),
                Map.of(),
                List.of(),
                List.of(25_000L),
                List.of(),
                40_000);

        for (long seed = 0; seed < SEEDS; seed++) {
            Result result = World.run(scenario, Conduct.REAL, seed, (_, _, _) -> 10, null);

            assertThat(result.broken()).as("seed " + seed).isEmpty();
            assertThat(result.counts()).as("seed " + seed).containsEntry("backup opened COVERED", 1);
        }
    }

    private static void onlyTheMistakeFails(Mistake mistake, Scenario scenario, Supplier<Delays> delays) {
        assertThat(LongStream.range(0, SEEDS)
                        .mapToObj(seed -> World.run(scenario, Conduct.REAL, seed, delays.get(), null)
                                .broken())
                        .filter(broken -> !broken.isEmpty()))
                .as("the real rules")
                .isEmpty();
        long caught = LongStream.range(0, SEEDS)
                .filter(seed -> mistake.isCaughtBy(World.run(scenario, mistake, seed, delays.get(), null)))
                .count();
        assertThat(caught).as("runs that catch " + mistake).isGreaterThan(SEEDS / 2);
    }

    private static Stream<Payment> burst(
            String name, String account, long amount, int count, long from, long everyMillis) {
        return LongStream.range(0, count)
                .mapToObj(i -> new Payment(name + i, account, amount, from + i * everyMillis, 3));
    }

    private static Scenario scenario(
            long ceiling, long balance, List<Payment> payments, List<Cut> cuts, Map<String, List<Span>> crashes) {
        return new Scenario(
                ceiling,
                Map.of("riya", balance),
                payments,
                List.of(),
                List.of(),
                crashes,
                Map.of(),
                cuts,
                List.of(50_000L),
                List.of(),
                60_000);
    }
}
