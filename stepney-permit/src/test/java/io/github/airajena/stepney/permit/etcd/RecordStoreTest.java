package io.github.airajena.stepney.permit.etcd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.EtcdCluster;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/** One real etcd node. The tests follow each other, because there is only one record. */
@NeedsDocker
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RecordStoreTest {

    private static final SharedRecord FIRST = record(Phase.MAIN, 1);

    private EtcdCluster etcd;
    private RecordStore store;

    @BeforeAll
    void start() {
        etcd = EtcdCluster.start(1);
        store = new RecordStore(etcd.addresses());
        // The first call of a program loads the whole gRPC library, which can take longer than one node gets to answer.
        assertThat(store.read()).failsWithin(Duration.ofSeconds(5));
    }

    @AfterAll
    void stop() {
        store.close();
        etcd.close();
    }

    @Test
    @Order(1)
    void withoutARecordNobodyMayAnswer() {
        assertThatThrownBy(store::readNow)
                .isInstanceOf(RecordUnavailableException.class)
                .hasMessage("there is no record");
        try (PermissionKeeper keeper = new PermissionKeeper(store)) {
            assertThat(keeper.record()).isEmpty();
        }
    }

    @Test
    @Order(2)
    void theFirstRecordIsCreatedOnce() {
        assertThat(store.write(FIRST, 0, "new system", "asha")).isTrue();
        assertThat(store.write(record(Phase.BACKUP, 9), 0, "new system", "ravi"))
                .isFalse();

        assertThat(store.readNow().record()).isEqualTo(FIRST);
        assertThat(store.read().join()).isEqualTo(store.readNow());
    }

    /** FR-10: two referees that act at the same moment cannot both win. */
    @Test
    @Order(3)
    void ofManyChangesAtOnceExactlyOneIsStored() throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int round = 2; round < 12; round++) {
                Versioned before = store.readNow();
                int term = round;
                List<Future<Boolean>> changes = threads.invokeAll(IntStream.range(0, 10)
                        .<Callable<Boolean>>mapToObj(i -> () ->
                                store.write(record(Phase.MAIN, term), before.revision(), "round " + term, "r" + i))
                        .toList());

                int stored = 0;
                for (Future<Boolean> change : changes) {
                    stored += change.get() ? 1 : 0;
                }
                assertThat(stored).isEqualTo(1);
                assertThat(store.readNow().record().term()).isEqualTo(term);
                assertThat(store.readNow().revision()).isGreaterThan(before.revision());
            }
        }
    }

    @Test
    @Order(4)
    void everyChangeIsInTheHistoryOnce() {
        List<String> lines = etcd.get("/stepney/history/").lines().toList();

        // Keys and values take turns. One first record and ten rounds.
        assertThat(lines).hasSize(22);
        assertThat(lines.get(1)).contains("\"term\":1", "\"reason\":\"new system\"", "\"by\":\"asha\"", "\"at\":\"20");
        for (int term = 2; term < 12; term++) {
            assertThat(lines.get(2 * term - 1)).contains("\"reason\":\"round " + term + "\"");
        }
    }

    @Test
    @Order(5)
    void theKeeperSeesAChangeWithinASecond() throws InterruptedException {
        try (PermissionKeeper keeper = new PermissionKeeper(store)) {
            Versioned before = store.readNow();
            store.write(record(Phase.BACKUP, 12), before.revision(), "test", "test");
            Thread.sleep(1_000);

            assertThat(keeper.record()).contains(record(Phase.BACKUP, 12));
        }
    }

    /** Somebody wrote nonsense by hand. The old permission runs out, and no new one comes. */
    @Test
    @Order(6)
    void aRecordThatMakesNoSenseStopsEverybody() throws InterruptedException {
        try (PermissionKeeper keeper = new PermissionKeeper(store)) {
            Thread.sleep(500);
            assertThat(keeper.record()).isPresent();
            assertThat(keeper.left()).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(3));

            etcd.put("/stepney/record", "{\"phase\":\"BOTH\"}");
            Thread.sleep(3_500);

            assertThat(keeper.record()).isEmpty();
            assertThat(keeper.left()).isZero();
        }
    }

    private static SharedRecord record(Phase phase, long term) {
        return new SharedRecord(phase, term, Cover.COVERED, Money.ofPaise(200_000));
    }
}
