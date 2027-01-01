package io.github.airajena.stepney.referee.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** The two state diagrams of the design, written down by hand. */
class RecordChangesTest {

    private static final Duration LONG = Duration.ofHours(1);
    private static final Duration FULL_WAIT = Duration.ofMillis(5_500);
    private static final Duration RETURN_WAIT = Duration.ofMillis(2_500);
    private static final Duration NANO = Duration.ofNanos(1);
    private static final Money CEILING = Money.ofPaise(200_000);
    private static final Money OTHER_CEILING = Money.ofPaise(500_000);

    /** Everything that is allowed when all waits are over and all checks are good. Nothing else may be possible. */
    private static final List<String> ALLOWED = List.of(
            "MAIN 7 COVERED | close main | TO_BACKUP 7 COVERED",
            "MAIN 7 COVERED | uncover | MAIN 7 UNCOVERED",
            "MAIN 7 COVERED | change ceiling | MAIN 7 REJOINING",
            "MAIN 7 UNCOVERED | close main | TO_BACKUP 7 UNCOVERED",
            "MAIN 7 UNCOVERED | rejoin | MAIN 7 REJOINING",
            "MAIN 7 UNCOVERED | change ceiling | MAIN 7 UNCOVERED",
            "MAIN 7 REJOINING | close main | TO_BACKUP 7 REJOINING",
            "MAIN 7 REJOINING | uncover | MAIN 7 UNCOVERED",
            "MAIN 7 REJOINING | cover | MAIN 7 COVERED",
            "MAIN 7 REJOINING | change ceiling | MAIN 7 REJOINING",
            "TO_BACKUP 7 COVERED | open backup | BACKUP 8 COVERED",
            "TO_BACKUP 7 UNCOVERED | open backup | BACKUP 8 UNCOVERED",
            "TO_BACKUP 7 REJOINING | open backup | BACKUP 8 REJOINING",
            "BACKUP 7 COVERED | close backup | TO_MAIN 7 COVERED",
            "BACKUP 7 UNCOVERED | close backup | TO_MAIN 7 UNCOVERED",
            "BACKUP 7 REJOINING | close backup | TO_MAIN 7 REJOINING",
            "TO_MAIN 7 COVERED | open main | MAIN 8 UNCOVERED",
            "TO_MAIN 7 COVERED | reopen backup | BACKUP 8 COVERED",
            "TO_MAIN 7 UNCOVERED | open main | MAIN 8 UNCOVERED",
            "TO_MAIN 7 UNCOVERED | reopen backup | BACKUP 8 UNCOVERED",
            "TO_MAIN 7 REJOINING | open main | MAIN 8 UNCOVERED",
            "TO_MAIN 7 REJOINING | reopen backup | BACKUP 8 REJOINING");

    @Test
    void allowsExactlyTheChangesOfTheDesign() {
        Map<String, Function<SharedRecord, Optional<SharedRecord>>> changes = new LinkedHashMap<>();
        changes.put("close main", RecordChanges::closeMain);
        changes.put("open backup", r -> RecordChanges.openBackup(r, LONG));
        changes.put("close backup", RecordChanges::closeBackup);
        changes.put("open main", r -> RecordChanges.openMain(r, true, LONG));
        changes.put("reopen backup", RecordChanges::reopenBackup);
        changes.put("uncover", RecordChanges::uncover);
        changes.put("rejoin", RecordChanges::rejoin);
        changes.put("cover", r -> RecordChanges.cover(r, LONG, Money.ZERO));
        changes.put("change ceiling", r -> RecordChanges.changeCeiling(r, OTHER_CEILING));

        List<String> found = new ArrayList<>();
        for (Phase phase : Phase.values()) {
            for (Cover cover : Cover.values()) {
                SharedRecord before = new SharedRecord(phase, 7, cover, CEILING);
                changes.forEach((name, change) -> change.apply(before).ifPresent(after -> {
                    found.add(text(before) + " | " + name + " | " + text(after));
                    assertThat(after.ceiling()).isEqualTo(name.equals("change ceiling") ? OTHER_CEILING : CEILING);
                }));
            }
        }

        assertThat(found).containsExactlyInAnyOrderElementsOf(ALLOWED);
    }

    @Test
    void theBackupWaitsUntilNoOldAnswerCanBeHeard() {
        SharedRecord closing = record(Phase.TO_BACKUP, Cover.COVERED);

        assertThat(RecordChanges.openBackup(closing, FULL_WAIT.minus(NANO))).isEmpty();
        assertThat(RecordChanges.openBackup(closing, FULL_WAIT)).isPresent();
    }

    @Test
    void aRefereeThatJustStartedWaitsTheWholeTimeAgain() {
        assertThat(RecordChanges.openBackup(record(Phase.TO_BACKUP, Cover.COVERED), Duration.ZERO))
                .isEmpty();
    }

    @Test
    void theMainBankOpensOnlyWithEqualTotalsAndAfterTheWait() {
        SharedRecord returning = record(Phase.TO_MAIN, Cover.COVERED);

        assertThat(RecordChanges.openMain(returning, true, RETURN_WAIT.minus(NANO)))
                .isEmpty();
        assertThat(RecordChanges.openMain(returning, false, LONG)).isEmpty();
        assertThat(RecordChanges.openMain(returning, true, RETURN_WAIT)).isPresent();
    }

    @Test
    void theBackupIsCoveredOnlyIfTheMainBankWasAskedAfterTheWait() {
        SharedRecord rejoining = record(Phase.MAIN, Cover.REJOINING);

        assertThat(RecordChanges.cover(rejoining, FULL_WAIT.minus(NANO), Money.ZERO))
                .isEmpty();
        assertThat(RecordChanges.cover(rejoining, FULL_WAIT, CEILING)).isPresent();
        assertThat(RecordChanges.cover(rejoining, FULL_WAIT, CEILING.plus(Money.ofPaise(1))))
                .isEmpty();
    }

    private static SharedRecord record(Phase phase, Cover cover) {
        return new SharedRecord(phase, 7, cover, CEILING);
    }

    private static String text(SharedRecord r) {
        return r.phase() + " " + r.term() + " " + r.cover();
    }
}
