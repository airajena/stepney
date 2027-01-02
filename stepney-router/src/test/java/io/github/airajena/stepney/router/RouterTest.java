package io.github.airajena.stepney.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.contract.Bank;
import io.github.airajena.stepney.contract.CancelAnswer;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.contract.Reason;
import io.github.airajena.stepney.contract.net.Channels;
import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.EtcdCluster;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** The real router between a real etcd and banks that do what the test wants. */
@NeedsDocker
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RouterTest {

    private static final PayAnswer NO = PayAnswer.newBuilder()
            .setReason(Reason.NOT_ENOUGH_MONEY)
            .setBank(Bank.MAIN_BANK)
            .setTerm(1)
            .build();

    private final FakeBank main1 = new FakeBank();
    private final FakeBank main2 = new FakeBank();
    private final FakeBank backup = new FakeBank();
    private EtcdCluster etcd;
    private RecordStore store;
    private ConfigurableApplicationContext router;
    private ManagedChannel channel;

    @BeforeAll
    void start() throws IOException {
        etcd = EtcdCluster.start(1);
        store = new RecordStore(etcd.addresses());
        store.write(record(Phase.MAIN, 1), 0, "test", "test");
        router = SpringApplication.run(
                RouterApplication.class,
                "--server.port=0",
                "--stepney.router.port=0",
                "--stepney.router.etcd=" + etcd.addresses().getFirst(),
                "--stepney.router.main-bank=" + main1.address() + "," + main2.address(),
                "--stepney.router.backup-bank=" + backup.address());
        channel =
                Channels.open("127.0.0.1:" + router.getBean(RunningServer.class).port());
    }

    @AfterAll
    void stop() {
        channel.shutdownNow();
        router.close();
        store.close();
        etcd.close();
        List.of(main1, main2, backup).forEach(FakeBank::close);
    }

    @BeforeEach
    void mainBankIsActive() throws InterruptedException {
        List.of(main1, main2, backup).forEach(FakeBank::reset);
        change(Phase.MAIN);
    }

    @Test
    void copiesTakeTurnsAndTheAnswerComesBackUnchanged() {
        main1.answer = NO;
        main2.answer = NO;

        for (int i = 1; i <= 4; i++) {
            assertThat(pay(i)).isEqualTo(NO);
        }

        assertThat(main1.tries).hasSize(2);
        assertThat(main2.tries).hasSize(2);
        assertThat(backup.tries).isEmpty();
    }

    /** FR-5. A client library that repeats calls on its own would be seen here. */
    @Test
    void aTryIsSentOnceAlsoIfItFails() {
        for (Status failure : List.of(Status.UNAVAILABLE, Status.INTERNAL, Status.RESOURCE_EXHAUSTED)) {
            List.of(main1, main2).forEach(FakeBank::reset);
            main1.failure = failure;
            main2.failure = failure;

            assertThatThrownBy(() -> pay(1))
                    .isInstanceOfSatisfying(
                            StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(failure.getCode()));

            assertThat(main1.tries.size() + main2.tries.size()).isEqualTo(1);
        }
    }

    @Test
    void afterASwitchTheOtherBankIsAskedAndInBetweenNobody() throws InterruptedException {
        change(Phase.TO_BACKUP);
        assertThatThrownBy(() -> pay(1))
                .isInstanceOfSatisfying(
                        StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
        assertThat(main1.tries.size() + main2.tries.size()).isZero();

        change(Phase.BACKUP);
        pay(2);
        cancel();
        assertThat(backup.tries).containsExactly(2);
        assertThat(backup.cancelled).containsExactly("p");
    }

    @Test
    void theDeadlineOfTheCallerReachesTheBank() {
        main1.hang = true;
        main2.hang = true;

        assertThatThrownBy(() -> pay(1))
                .isInstanceOfSatisfying(
                        StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED));

        FakeBank asked = main1.tries.isEmpty() ? main2 : main1;
        assertThat(asked.millisLeft).isBetween(1_000L, 2_000L);
    }

    /** The bank is gone, and its copy takes over. When it is back, it is used again within seconds. */
    @Test
    void aCopyThatIsGoneIsLeftOutUntilItIsBack() throws Exception {
        int port = main2.stop();
        // Once this is noticed, it stays so, although the router tries to connect all the time.
        waitUntil(() -> !connected(main2));
        for (int i = 1; i <= 100; i++) {
            pay(i);
            Thread.sleep(20);
        }
        assertThat(main1.tries).hasSize(100);

        main2.start(port);
        waitUntil(() -> connected(main2));
        pay(101);
        pay(102);
        assertThat(main2.tries).hasSize(1);
    }

    @Test
    void healthAndMeasurementsAreThere() throws Exception {
        int port = Objects.requireNonNull(((WebServerApplicationContext) router).getWebServer())
                .getPort();
        try (HttpClient http = HttpClient.newHttpClient()) {
            assertThat(get(http, port, "/actuator/health")).contains("UP");
            assertThat(get(http, port, "/actuator/prometheus"))
                    .containsPattern("stepney_permission_left_seconds [12]\\.");
        }
    }

    private static String get(HttpClient http, int port, String path) throws Exception {
        return http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                                .build(),
                        HttpResponse.BodyHandlers.ofString())
                .body();
    }

    private PayAnswer pay(int number) {
        return PaymentsGrpc.newBlockingStub(channel)
                .withDeadlineAfter(2, TimeUnit.SECONDS)
                .pay(PayRequest.newBuilder()
                        .setPaymentId("p")
                        .setTryNumber(number)
                        .setAccountId("a")
                        .setAmountPaise(1)
                        .build());
    }

    private void cancel() {
        var _ = PaymentsGrpc.newBlockingStub(channel)
                .withDeadlineAfter(2, TimeUnit.SECONDS)
                .cancel(CancelRequest.newBuilder().setPaymentId("p").build());
    }

    private void change(Phase phase) throws InterruptedException {
        var now = store.readNow();
        if (now.record().phase() != phase) {
            SharedRecord next = record(phase, now.record().term() + 1);
            store.write(next, now.revision(), "test", "test");
            PermissionKeeper permissions = router.getBean(PermissionKeeper.class);
            waitUntil(() -> permissions.record().equals(Optional.of(next)));
        }
    }

    private boolean connected(FakeBank bank) {
        int copy = bank == main1 ? 0 : 1;
        return router.getBean("mainBank", BankCopies.class).isConnected(copy);
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long start = System.nanoTime();
        while (!condition.getAsBoolean()) {
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
            Thread.sleep(20);
        }
    }

    private static SharedRecord record(Phase phase, long term) {
        return new SharedRecord(phase, term, Cover.COVERED, Money.ofPaise(200_000));
    }

    private static final class FakeBank extends PaymentsGrpc.PaymentsImplBase {

        private final List<Integer> tries = new CopyOnWriteArrayList<>();
        private final List<String> cancelled = new CopyOnWriteArrayList<>();
        private volatile PayAnswer answer = PayAnswer.getDefaultInstance();
        private volatile Status failure = Status.OK;
        private volatile boolean hang;
        private volatile long millisLeft;
        private RunningServer server;

        FakeBank() {
            server = open(0);
        }

        String address() {
            return "127.0.0.1:" + server.port();
        }

        int stop() {
            int port = server.port();
            server.close();
            return port;
        }

        void start(int port) {
            server = open(port);
        }

        void close() {
            server.close();
        }

        void reset() {
            tries.clear();
            cancelled.clear();
            answer = PayAnswer.getDefaultInstance();
            failure = Status.OK;
            hang = false;
        }

        private RunningServer open(int port) {
            try {
                return RunningServer.start("127.0.0.1", port, this);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void pay(PayRequest request, StreamObserver<PayAnswer> reply) {
            tries.add(request.getTryNumber());
            millisLeft = Objects.requireNonNull(Context.current().getDeadline()).timeRemaining(TimeUnit.MILLISECONDS);
            if (hang) {
                return;
            }
            if (!failure.isOk()) {
                reply.onError(failure.asRuntimeException());
                return;
            }
            reply.onNext(answer);
            reply.onCompleted();
        }

        @Override
        public void cancel(CancelRequest request, StreamObserver<CancelAnswer> reply) {
            cancelled.add(request.getPaymentId());
            reply.onNext(CancelAnswer.getDefaultInstance());
            reply.onCompleted();
        }
    }
}
