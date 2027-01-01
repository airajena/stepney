package io.github.airajena.stepney.sim;

import static io.github.airajena.stepney.permit.Bank.BACKUP;
import static io.github.airajena.stepney.permit.Bank.MAIN;
import static io.github.airajena.stepney.sim.AnswerKey.Word.NO;
import static io.github.airajena.stepney.sim.AnswerKey.Word.YES;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.sim.MainDatabase.Entry;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The checker itself, with books and answers written by hand. Riya has 1,000, and the ceiling is 200. */
class CheckerTest {

    private static final Scenario SCENARIO = new Scenario(
            200,
            Map.of("riya", 1_000L),
            List.of(
                    new Scenario.Payment("tea", "riya", 300, 0, 3),
                    new Scenario.Payment("tv", "riya", 900, 0, 3),
                    new Scenario.Payment("pen", "riya", 1, 0, 3)),
            List.of(),
            List.of(),
            Map.of(),
            Map.of(),
            List.of(),
            List.of(),
            List.of(),
            0);

    private final AnswerKey key = new AnswerKey();

    @Test
    void booksThatSayWhatTheShopsHeardAreFine() {
        hear("tea", 300, MAIN, MAIN, YES);
        hear("tv", 900, BACKUP, BACKUP, YES);
        key.giveUp("pen");

        assertThat(check(-200, entry("tea", 300), entry("tv", 900), entry("pen", 1), entry("pen", -1)))
                .isEmpty();
    }

    @Test
    void anAnswerOfTheClosedBankBreaksG1() {
        hear("tea", 300, MAIN, BACKUP, NO);

        assertThat(check(1_000)).singleElement().asString().startsWith("G1 MAIN was heard for tea");
    }

    @Test
    void promisesAboveTheCeilingBreakG2() {
        hear("tea", 300, MAIN, MAIN, YES);
        hear("tv", 900, MAIN, MAIN, YES);
        hear("pen", 1, MAIN, MAIN, YES);

        assertThat(check(-201, entry("tea", 300), entry("tv", 900), entry("pen", 1)))
                .containsExactly("G2 shops were promised 1201 from riya, at most 1200");
    }

    @Test
    void aMissingYesOfTheBackupBreaksG3AndOneOfTheMainBankG5() {
        hear("tea", 300, BACKUP, BACKUP, YES);
        hear("pen", 1, MAIN, MAIN, YES);

        assertThat(check(1_000))
                .satisfiesExactlyInAnyOrder(
                        line -> assertThat(line).startsWith("G3 tea"),
                        line -> assertThat(line).startsWith("G5 pen"));
    }

    @Test
    void takingTwiceBreaksG4() {
        hear("tea", 300, MAIN, MAIN, YES);

        assertThat(check(400, entry("tea", 300), entry("tea", 300)))
                .singleElement()
                .asString()
                .startsWith("G4 tea");
    }

    @Test
    void aBalanceThatDoesNotMatchTheLedgerBreaksG4() {
        assertThat(check(999)).singleElement().asString().startsWith("G4 the balances");
    }

    @Test
    void takingMoneyAfterANoOrACancellationBreaksG5() {
        hear("tea", 300, MAIN, MAIN, NO);
        key.giveUp("pen");

        assertThat(check(699, entry("tea", 300), entry("pen", 1)))
                .hasSize(2)
                .allSatisfy(line -> assertThat(line).startsWith("G5"));
    }

    private void hear(String payment, long amount, Bank by, Bank active, AnswerKey.Word word) {
        key.hear(new AnswerKey.Heard(0, payment, "riya", amount, by, active, word));
    }

    private List<String> check(long balance, Entry... ledger) {
        return Checker.check(SCENARIO, key, List.of(ledger), Map.of("riya", balance));
    }

    private static Entry entry(String payment, long taken) {
        return new Entry("riya", payment, taken);
    }
}
