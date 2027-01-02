package io.github.airajena.stepney.referee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.EtcdCluster;
import io.github.airajena.stepney.permit.FixedTimes;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.github.airajena.stepney.permit.etcd.RecordUnavailableException;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/** Referees and a real etcd. */
@NeedsDocker
class RefereeTest {

    private EtcdCluster etcd;
    private RecordStore store;

    @BeforeEach
    void start() {
        etcd = EtcdCluster.start(1);
        store = new RecordStore(etcd.addresses());
    }

    @AfterEach
    void stop() {
        store.close();
        etcd.close();
    }

    /** FR-12. Two copies do the same, and the history shows that one of them did it. */
    @Test
    void theBackupOpensOnceAndOnlyAfterTheFullWait() throws InterruptedException {
        RefereeApplication.createRecord(store);
        try (Referee first = new Referee(store, "first");
                Referee second = new Referee(store, "second")) {
            long asked = System.nanoTime();
            assertThat(first.takeOver(1, "test", "asha")).isEqualTo(Referee.Result.STARTED);
            assertThat(second.takeOver(1, "test", "ravi")).isEqualTo(Referee.Result.CONFLICT);

            assertThat(waitForBackup(asked)).isBetween(FixedTimes.FULL_WAIT, FixedTimes.FULL_WAIT.plusMillis(1_500));
            Thread.sleep(1_000);

            assertThat(store.readNow().record().term()).isEqualTo(2);
            assertThat(etcd.get("/stepney/history/").lines().filter(l -> l.startsWith("{")))
                    .hasSize(3);
            assertThat(first.takeOver(1, "too late", "asha")).isEqualTo(Referee.Result.CONFLICT);
            assertThat(first.takeOver(2, "already there", "asha")).isEqualTo(Referee.Result.CONFLICT);
        }
    }

    /** R2 in the failure modes: nobody can know how long a referee that is gone has waited. */
    @Test
    void aNewRefereeStartsTheWaitAgain() throws InterruptedException {
        RefereeApplication.createRecord(store);
        try (Referee first = new Referee(store, "first")) {
            first.takeOver(1, "test", "asha");
            Thread.sleep(4_000);
        }
        assertThat(store.readNow().record().phase()).isEqualTo(Phase.TO_BACKUP);

        long started = System.nanoTime();
        try (Referee _ = new Referee(store, "second")) {
            assertThat(waitForBackup(started)).isGreaterThan(FixedTimes.FULL_WAIT);
        }
    }

    @Test
    void aRunningRefereeNeverInventsARecord() throws InterruptedException {
        try (ConfigurableApplicationContext referee = SpringApplication.run(
                RefereeApplication.class,
                "--server.port=0",
                "--stepney.referee.etcd=" + etcd.addresses().getFirst())) {
            Thread.sleep(1_000);
            assertThatThrownBy(store::readNow).isInstanceOf(RecordUnavailableException.class);

            assertThat(RefereeApplication.createRecord(store)).isTrue();
            assertThat(RefereeApplication.createRecord(store)).isFalse();
            assertThat(store.readNow().record())
                    .isEqualTo(new SharedRecord(Phase.MAIN, 1, Cover.UNCOVERED, Money.ofPaise(200_000)));
            assertThat(referee.getBean(Referee.class).takeOver(1, "test", "asha"))
                    .isEqualTo(Referee.Result.STARTED);
        }
    }

    private Duration waitForBackup(long since) throws InterruptedException {
        while (store.readNow().record().phase() != Phase.BACKUP) {
            Duration waited = Duration.ofNanos(System.nanoTime() - since);
            assertThat(waited).isLessThan(Duration.ofSeconds(10));
            Thread.sleep(20);
        }
        return Duration.ofNanos(System.nanoTime() - since);
    }
}
