package io.github.airajena.stepney.system;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.contract.Bank;
import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.Versioned;
import io.github.airajena.stepney.referee.Referee;
import io.github.airajena.stepney.sim.live.Heard;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The reason for the whole project: a bank that freezes and wakes up after the switch is never heard (G1). */
@NeedsDocker
class SwitchTest {

    @Test
    void aFrozenBankThatWakesUpIsNotHeard() throws Exception {
        try (RunningSystem system = new RunningSystem(50)) {
            Thread.sleep(3_000);
            assertThat(system.network.heard()).hasSizeGreaterThan(50).allMatch(h -> h.bank() == Bank.MAIN_BANK);

            system.mainBank.forEach(DummyBank::freeze);
            long asked = system.network.now();
            // Two people press at the same moment, on different copies.
            List<Referee.Result> results = List.of(
                    system.referee(0).takeOver(1, "the main bank is frozen", "asha"),
                    system.referee(1).takeOver(1, "the main bank is frozen", "ravi"));
            assertThat(results).containsExactlyInAnyOrder(Referee.Result.STARTED, Referee.Result.CONFLICT);

            Thread.sleep(20_000 - (system.network.now() - asked));
            system.mainBank.forEach(DummyBank::wakeUp);
            long wokeUp = system.network.now();
            Thread.sleep(3_000);

            assertThat(system.network.finish(Duration.ofSeconds(20))).isTrue();
            List<Heard> heard = system.network.heard();
            Heard firstOfBackup = heard.stream()
                    .filter(h -> h.bank() == Bank.BACKUP_BANK)
                    .findFirst()
                    .orElseThrow();
            System.out.printf(
                    "The backup was heard %.1f s after the takeover was asked for. %d answers of the main bank came after"
                            + " it woke up.%n",
                    (firstOfBackup.at() - asked) / 1000.0, lateOnes(system, wokeUp));

            assertThat(firstOfBackup.at() - asked).isBetween(5_500L, 7_500L);
            assertThat(heard).filteredOn(h -> h.at() >= firstOfBackup.at()).allMatch(h -> h.term() == 2);
            assertThat(heard).filteredOn(h -> h.at() < firstOfBackup.at()).allMatch(h -> h.term() == 1);
            // Otherwise this test would prove nothing.
            assertThat(lateOnes(system, wokeUp)).isPositive();
        }
    }

    /** The same without the wait. If this did not go wrong, the test above would be too gentle. */
    @Test
    void withoutTheWaitAShopHearsTheOldBank() throws Exception {
        try (RunningSystem system = new RunningSystem(50)) {
            Thread.sleep(2_000);
            system.referees.forEach(r -> r.getBean(Referee.class).close());

            system.mainBank.get(0).freeze();
            Versioned now = system.store.readNow();
            SharedRecord r = now.record();
            system.store.write(
                    new SharedRecord(Phase.BACKUP, r.term() + 1, r.cover(), r.ceiling()),
                    now.revision(),
                    "a planted mistake",
                    "test");
            Thread.sleep(1_200);
            system.mainBank.get(0).wakeUp();
            Thread.sleep(2_000);

            List<Heard> heard = system.network.heard();
            long firstOfBackup = heard.stream()
                    .filter(h -> h.bank() == Bank.BACKUP_BANK)
                    .findFirst()
                    .orElseThrow()
                    .at();
            assertThat(heard).anyMatch(h -> h.at() > firstOfBackup && h.term() == 1);
        }
    }

    private static long lateOnes(RunningSystem system, long wokeUp) {
        return system.network.ignored().stream()
                .filter(h -> h.at() >= wokeUp && h.bank() == Bank.MAIN_BANK)
                .count();
    }
}
