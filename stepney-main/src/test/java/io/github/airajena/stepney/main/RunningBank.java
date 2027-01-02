package io.github.airajena.stepney.main;

import io.github.airajena.stepney.contract.AccountRequest;
import io.github.airajena.stepney.contract.AccountState;
import io.github.airajena.stepney.contract.AccountsGrpc;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.OpenRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.contract.net.Channels;
import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.EtcdCluster;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.PostgresServer;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.github.airajena.stepney.permit.etcd.Versioned;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Two copies of the main bank, with one real PostgreSQL and one real etcd. Calls arrive as they do from a router. */
final class RunningBank implements AutoCloseable {

    final PostgresServer postgres = PostgresServer.start();
    final EtcdCluster etcd = EtcdCluster.start(1);
    /** The owner of the tables. The bank itself has fewer rights. */
    final JdbcClient owner = JdbcClient.create(
            new DriverManagerDataSource(postgres.url(), PostgresServer.OWNER, PostgresServer.PASSWORD));

    private final RecordStore store = new RecordStore(etcd.addresses());
    private final List<ConfigurableApplicationContext> copies;
    private final List<ManagedChannel> channels;

    RunningBank() {
        store.write(new SharedRecord(Phase.MAIN, 1, Cover.UNCOVERED, Money.ofPaise(200_000)), 0, "test", "test");
        copies = Stream.generate(this::startCopy).limit(2).toList();
        channels = copies.stream()
                .map(copy -> Channels.open(
                        "127.0.0.1:" + copy.getBean(RunningServer.class).port()))
                .toList();
        waitForRecord(store.readNow().record());
    }

    private ConfigurableApplicationContext startCopy() {
        return SpringApplication.run(
                MainApplication.class,
                "--server.port=0",
                "--stepney.main.port=0",
                "--stepney.main.etcd=" + etcd.addresses().getFirst(),
                "--spring.datasource.url=" + postgres.url(),
                "--spring.datasource.username=" + PostgresServer.SERVICE,
                "--spring.datasource.password=" + PostgresServer.PASSWORD,
                "--spring.flyway.user=" + PostgresServer.OWNER,
                "--spring.flyway.password=" + PostgresServer.PASSWORD);
    }

    /** Changes the record, and waits until both copies know it. */
    void change(Phase phase, Cover cover) {
        Versioned now = store.readNow();
        SharedRecord next =
                new SharedRecord(phase, now.record().term(), cover, now.record().ceiling());
        if (!next.equals(now.record())) {
            store.write(next, now.revision(), "test", "test");
            waitForRecord(next);
        }
    }

    private void waitForRecord(SharedRecord expected) {
        for (long end = System.nanoTime() + 10_000_000_000L; ; sleep(20)) {
            if (copies.stream()
                    .allMatch(c -> c.getBean(PermissionKeeper.class).record().equals(Optional.of(expected)))) {
                return;
            }
            if (System.nanoTime() - end > 0) {
                throw new IllegalStateException("not every copy knows " + expected);
            }
        }
    }

    /** What a copy tells about itself. */
    String actuator(int copy, String path) throws IOException, InterruptedException {
        String port = copies.get(copy).getEnvironment().getRequiredProperty("local.server.port");
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(
                            HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/" + path))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString())
                    .body();
        }
    }

    // --- Calls. Any number will do for the copy.

    PayAnswer pay(int copy, String payment, int tryNumber, String account, long paise) {
        return payments(copy)
                .pay(PayRequest.newBuilder()
                        .setPaymentId(payment)
                        .setTryNumber(tryNumber)
                        .setAccountId(account)
                        .setAmountPaise(paise)
                        .build());
    }

    void cancel(int copy, String payment, String account, long paise) {
        var _ = payments(copy)
                .cancel(CancelRequest.newBuilder()
                        .setPaymentId(payment)
                        .setAccountId(account)
                        .setAmountPaise(paise)
                        .build());
    }

    void open(String account, long paise) {
        var _ = accounts(0)
                .open(OpenRequest.newBuilder()
                        .setAccountId(account)
                        .setBalancePaise(paise)
                        .build());
    }

    AccountState read(String account) {
        return accounts(1).read(request(account));
    }

    AccountsGrpc.AccountsBlockingStub accounts(int copy) {
        return AccountsGrpc.newBlockingStub(channels.get(Math.floorMod(copy, 2)))
                .withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    static AccountRequest request(String account) {
        return AccountRequest.newBuilder().setAccountId(account).build();
    }

    private PaymentsGrpc.PaymentsBlockingStub payments(int copy) {
        return PaymentsGrpc.newBlockingStub(channels.get(Math.floorMod(copy, 2)))
                .withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    /** The error of a call that must fail. */
    static Status.Code errorOf(Runnable call) {
        try {
            call.run();
        } catch (StatusRuntimeException e) {
            return e.getStatus().getCode();
        }
        throw new AssertionError("the call did not fail");
    }

    // --- The database, without any code of the bank

    /** What the ledger says, which must be the balance. */
    long ledgerOf(String account) {
        return number("SELECT coalesce(sum(amount_paise), 0) FROM ledger_entries WHERE account_id = ?", account);
    }

    long number(String query, Object... parameters) {
        return owner.sql(query).params(List.of(parameters)).query(Long.class).single();
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        channels.forEach(ManagedChannel::shutdownNow);
        copies.forEach(ConfigurableApplicationContext::close);
        store.close();
        etcd.close();
        postgres.close();
    }
}
