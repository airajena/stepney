package io.github.airajena.stepney.main;

import static io.github.airajena.stepney.main.RunningBank.errorOf;
import static io.github.airajena.stepney.main.RunningBank.request;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.contract.AccountState;
import io.github.airajena.stepney.contract.Bank;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.Reason;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.PostgresServer;
import io.grpc.Status;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** FR-1 to FR-6, each on a real PostgreSQL and with two copies of the bank. Every test uses its own accounts. */
@NeedsDocker
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MainBankTest {

    private RunningBank bank;

    @BeforeAll
    void start() {
        bank = new RunningBank();
    }

    @AfterAll
    void stop() {
        bank.close();
    }

    @BeforeEach
    void mainBankIsActive() {
        bank.change(Phase.MAIN, Cover.UNCOVERED);
    }

    // --- One after the other

    @Test
    void aPaymentIsAnsweredAndBooked() {
        bank.open("riya", 50_000);

        assertThat(bank.pay(0, "r-1", 1, "riya", 30_000))
                .isEqualTo(PayAnswer.newBuilder()
                        .setApproved(true)
                        .setBank(Bank.MAIN_BANK)
                        .setTerm(1)
                        .build());
        assertThat(bank.pay(1, "r-2", 1, "riya", 20_001).getReason()).isEqualTo(Reason.NOT_ENOUGH_MONEY);
        assertThat(bank.pay(1, "r-3", 1, "riya", 20_000).getApproved()).isTrue();

        assertThat(bank.read("riya").getBalancePaise()).isZero();
        assertThat(bank.ledgerOf("riya")).isZero();
        assertThat(bank.number("SELECT sum(amount_paise) FROM ledger_entries WHERE payment_id IN ('r-1', 'r-3')"
                        + " AND book = 'SHOPS'"))
                .isEqualTo(50_000);
    }

    /** FR-2 and FR-3. */
    @Test
    void aSecondTryGetsTheSameAnswerAndItsNumberIsSaved() {
        bank.open("same", 1_000);
        assertThat(bank.pay(0, "s-1", 1, "same", 1_000).getApproved()).isTrue();
        assertThat(bank.pay(0, "s-2", 1, "same", 1).getApproved()).isFalse();

        // Now there would be money for the one, and none for the other.
        bank.cancel(0, "s-0", "same", 5);
        assertThat(bank.pay(1, "s-1", 4, "same", 1_000).getApproved()).isTrue();
        assertThat(bank.pay(1, "s-1", 2, "same", 1_000).getApproved()).isTrue();
        assertThat(bank.pay(1, "s-2", 2, "same", 1).getApproved()).isFalse();

        assertThat(newestTry("s-1")).isEqualTo(4);
        assertThat(newestTry("s-2")).isEqualTo(2);
        assertThat(bank.read("same").getBalancePaise()).isZero();
    }

    @Test
    void theSameIdForSomethingElseIsRefusedAndChangesNothing() {
        bank.open("one", 1_000);
        bank.open("two", 1_000);
        assertThat(bank.pay(0, "o-1", 1, "one", 100).getApproved()).isTrue();

        for (Runnable other : List.<Runnable>of(
                () -> bank.pay(0, "o-1", 2, "one", 101),
                () -> bank.pay(0, "o-1", 2, "two", 100),
                () -> bank.pay(0, "o-1", 2, "nobody", 100),
                () -> bank.cancel(0, "o-1", "two", 100),
                () -> bank.cancel(0, "o-1", "nobody", 100))) {
            assertThat(errorOf(other)).isEqualTo(Status.Code.INVALID_ARGUMENT);
        }

        assertThat(newestTry("o-1")).isEqualTo(1);
        assertThat(bank.read("one").getBalancePaise()).isEqualTo(900);
        assertThat(bank.read("two").getBalancePaise()).isEqualTo(1_000);
    }

    /** FR-4. */
    @Test
    void aCancellationGivesTheMoneyBackOnceAndIsNeverForgotten() {
        bank.open("back", 1_000);
        assertThat(bank.pay(0, "b-1", 1, "back", 600).getApproved()).isTrue();
        bank.cancel(1, "b-1", "back", 600);
        bank.cancel(0, "b-1", "back", 600);
        bank.cancel(0, "b-early", "back", 100);

        assertThat(bank.read("back").getBalancePaise()).isEqualTo(1_000);
        assertThat(bank.pay(0, "b-1", 2, "back", 600).getReason()).isEqualTo(Reason.ALREADY_CANCELLED);
        assertThat(bank.pay(0, "b-early", 1, "back", 100).getReason()).isEqualTo(Reason.ALREADY_CANCELLED);
        assertThat(bank.ledgerOf("back")).isEqualTo(1_000);
    }

    @Test
    void anUnknownAccountGetsANoThatStays() {
        assertThat(bank.pay(0, "u-1", 1, "later", 100).getReason()).isEqualTo(Reason.ACCOUNT_UNKNOWN);
        bank.cancel(0, "u-2", "later", 100);

        bank.open("later", 1_000);

        assertThat(bank.pay(1, "u-1", 2, "later", 100).getReason()).isEqualTo(Reason.ACCOUNT_UNKNOWN);
        assertThat(bank.pay(1, "u-2", 1, "later", 100).getReason()).isEqualTo(Reason.ALREADY_CANCELLED);
        assertThat(bank.pay(1, "u-3", 1, "later", 100).getApproved()).isTrue();
    }

    /** FR-6. */
    @Test
    void aFrozenAccountPaysNothingUntilItIsUnfrozen() {
        bank.open("ice", 1_000);
        assertThat(bank.pay(0, "i-1", 1, "ice", 100).getApproved()).isTrue();

        AccountState frozen = bank.accounts(0).freeze(request("ice"));
        assertThat(frozen)
                .isEqualTo(AccountState.newBuilder()
                        .setAccountId("ice")
                        .setBalancePaise(900)
                        .setFrozen(true)
                        .build());
        assertThat(bank.accounts(1).freeze(request("ice"))).isEqualTo(frozen);
        assertThat(bank.pay(1, "i-2", 1, "ice", 100).getReason()).isEqualTo(Reason.ACCOUNT_FROZEN);
        // What was approved before stays approved, and can still be cancelled.
        assertThat(bank.pay(1, "i-1", 2, "ice", 100).getApproved()).isTrue();
        bank.cancel(1, "i-1", "ice", 100);

        assertThat(bank.accounts(1).unfreeze(request("ice")).getFrozen()).isFalse();
        assertThat(bank.pay(1, "i-3", 1, "ice", 1_000).getApproved()).isTrue();
    }

    @Test
    void accountsAreOpenedOnceAndUnknownOnesAreNotInvented() {
        bank.open("first", 70);
        bank.open("empty", 0);

        assertThat(errorOf(() -> bank.open("first", 80))).isEqualTo(Status.Code.ALREADY_EXISTS);
        assertThat(bank.read("first").getBalancePaise()).isEqualTo(70);
        assertThat(bank.ledgerOf("first")).isEqualTo(70);
        assertThat(errorOf(() -> bank.read("nobody"))).isEqualTo(Status.Code.NOT_FOUND);
        assertThat(errorOf(() -> bank.accounts(0).freeze(request("nobody")))).isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void nonsenseIsRefused() {
        bank.open("sense", 1_000);
        for (Runnable nonsense : List.<Runnable>of(
                () -> bank.pay(0, "n-1", 1, "sense", 0),
                () -> bank.pay(0, "n-1", 1, "sense", -5),
                () -> bank.pay(0, "n-1", 0, "sense", 5),
                () -> bank.pay(0, "n-1", Integer.MAX_VALUE, "sense", 5),
                () -> bank.pay(0, "", 1, "sense", 5),
                () -> bank.pay(0, "n-1\0", 1, "sense", 5),
                () -> bank.pay(0, "n".repeat(65), 1, "sense", 5),
                () -> bank.cancel(0, "n-1", "sense", 0),
                () -> bank.open("minus", -1))) {
            assertThat(errorOf(nonsense)).isEqualTo(Status.Code.INVALID_ARGUMENT);
        }
        assertThat(bank.pay(0, "n-1", 1, "sense", Long.MAX_VALUE).getReason()).isEqualTo(Reason.NOT_ENOUGH_MONEY);
    }

    @Test
    void healthAndMeasurementsAreThere() throws Exception {
        assertThat(bank.actuator(0, "health")).contains("UP");
        assertThat(bank.actuator(1, "prometheus"))
                .contains("stepney_permission_left_seconds ", "hikaricp_connections ");
    }

    // --- Who may answer

    @Test
    void withoutPermissionNothingIsAnsweredAndNothingIsSaved() {
        bank.open("closed", 1_000);
        for (Phase phase : List.of(Phase.TO_BACKUP, Phase.BACKUP, Phase.TO_MAIN)) {
            bank.change(phase, Cover.UNCOVERED);
            for (Runnable call : List.<Runnable>of(
                    () -> bank.pay(0, "c-1", 1, "closed", 100),
                    () -> bank.cancel(1, "c-1", "closed", 100),
                    () -> bank.accounts(0).freeze(request("closed")),
                    () -> bank.read("closed"))) {
                assertThat(errorOf(call)).isEqualTo(Status.Code.FAILED_PRECONDITION);
            }
        }
        assertThat(bank.number("SELECT count(*) FROM payments WHERE id = 'c-1'"))
                .isZero();
    }

    /** FR-21. The main bank cannot push updates yet, so a yes above the ceiling stays inside. */
    @Test
    void whileCoveredAYesAboveTheCeilingDoesNotLeave() {
        bank.open("held", 1_000_000);
        bank.change(Phase.MAIN, Cover.COVERED);

        assertThat(bank.pay(0, "h-1", 1, "held", 200_000).getApproved()).isTrue();
        assertThat(errorOf(() -> bank.pay(0, "h-2", 1, "held", 1))).isEqualTo(Status.Code.UNAVAILABLE);
        assertThat(errorOf(() -> bank.accounts(0).freeze(request("held")))).isEqualTo(Status.Code.UNAVAILABLE);
        // A no can leave. It costs nobody anything.
        assertThat(bank.pay(0, "h-3", 1, "held", 1).getReason()).isEqualTo(Reason.ACCOUNT_FROZEN);

        bank.change(Phase.MAIN, Cover.UNCOVERED);
        assertThat(bank.pay(0, "h-2", 2, "held", 1).getApproved()).isTrue();
        assertThat(bank.read("held").getBalancePaise()).isEqualTo(799_999);
    }

    // --- Races

    @Test
    void ofFiftyPaymentsAtOnceExactlyTenGetTheMoneyForTen() throws Exception {
        bank.open("race", 1_000);

        List<PayAnswer> answers = atOnce(50, i -> bank.pay(i, "race-" + i, 1, "race", 100));

        assertThat(answers).filteredOn(PayAnswer::getApproved).hasSize(10);
        assertThat(answers).filteredOn(a -> !a.getApproved()).allMatch(a -> a.getReason() == Reason.NOT_ENOUGH_MONEY);
        assertThat(bank.read("race").getBalancePaise()).isZero();
        assertThat(bank.ledgerOf("race")).isZero();
    }

    @Test
    void equalTriesAtBothCopiesAreOnePayment() throws Exception {
        bank.open("twins", 100_000);
        for (int round = 0; round < 20; round++) {
            String payment = "twins-" + round;
            assertThat(atOnce(8, i -> bank.pay(i, payment, i + 1, "twins", 1_000)))
                    .allMatch(PayAnswer::getApproved);
            assertThat(newestTry(payment)).isEqualTo(8);
        }
        assertThat(bank.read("twins").getBalancePaise()).isEqualTo(80_000);
        assertThat(bank.ledgerOf("twins")).isEqualTo(80_000);
    }

    /** No row is common to these calls, so only the primary key stands between them. */
    @Test
    void oneIdForTwoAccountsAtOnceBelongsToOneOfThem() throws Exception {
        bank.open("left", 100_000);
        bank.open("right", 100_000);
        for (int round = 0; round < 20; round++) {
            String payment = "sides-" + round;
            List<Object> results = atOnce(6, i -> {
                String account = List.of("left", "right", "missing").get(i % 3);
                try {
                    return bank.pay(i / 3, payment, 1, account, 1_000);
                } catch (io.grpc.StatusRuntimeException e) {
                    return e.getStatus().getCode();
                }
            });
            assertThat(results)
                    .filteredOn(r -> r == Status.Code.INVALID_ARGUMENT)
                    .hasSize(4);
            assertThat(results).filteredOn(PayAnswer.class::isInstance).hasSize(2);
        }
        long paid = bank.number("SELECT count(*) FROM payments WHERE id LIKE 'sides-%' AND state = 'YES'");
        assertThat(bank.read("left").getBalancePaise() + bank.read("right").getBalancePaise())
                .isEqualTo(200_000 - paid * 1_000);
    }

    @Test
    void aCancellationWinsAgainstItsPaymentInEitherOrder() throws Exception {
        bank.open("undo", 1_000);
        for (int round = 0; round < 30; round++) {
            String payment = "undo-" + round;
            var _ = atOnce(4, i -> {
                if (i % 2 == 0) {
                    return bank.pay(i / 2, payment, 1, "undo", 1_000).getApproved();
                }
                bank.cancel(i / 2, payment, "undo", 1_000);
                return true;
            });
            assertThat(bank.pay(0, payment, 2, "undo", 1_000).getReason()).isEqualTo(Reason.ALREADY_CANCELLED);
            assertThat(bank.read("undo").getBalancePaise()).isEqualTo(1_000);
        }
        assertThat(bank.ledgerOf("undo")).isEqualTo(1_000);
    }

    /** G4 and G5 for one bank: whatever happens at once, the books end up with what the shops were told last. */
    @Test
    void afterAThousandMixedCallsTheBooksMatchWhatWasHeard() throws Exception {
        List<String> accounts = List.of("mix-0", "mix-1", "mix-2");
        accounts.forEach(a -> bank.open(a, 60_000));
        List<AtomicLong> heard = accounts.stream().map(_ -> new AtomicLong()).toList();

        var _ = atOnce(300, i -> {
            Random random = new Random(i);
            int account = random.nextInt(3);
            long amount = random.nextLong(1, 2_001);
            String payment = "mix-pay-" + i;
            boolean approved = false;
            int tries = 1 + random.nextInt(4);
            for (int t = 1; t <= tries; t++) {
                boolean now = bank.pay(random.nextInt(2), payment, t, accounts.get(account), amount)
                        .getApproved();
                assertThat(t == 1 || now == approved).isTrue();
                approved = now;
            }
            if (random.nextInt(4) == 0) {
                bank.cancel(random.nextInt(2), payment, accounts.get(account), amount);
                approved = false;
            }
            if (approved) {
                heard.get(account).addAndGet(amount);
            }
            return tries;
        });

        for (int i = 0; i < 3; i++) {
            long balance = bank.read(accounts.get(i)).getBalancePaise();
            assertThat(balance).isNotNegative().isEqualTo(60_000 - heard.get(i).get());
            assertThat(bank.ledgerOf(accounts.get(i))).isEqualTo(balance);
        }
        // The amounts must be large enough that some payments were refused.
        assertThat(bank.number("SELECT count(*) FROM payments WHERE id LIKE 'mix-pay-%' AND state = 'NO'"))
                .isPositive();
    }

    // --- When something hangs

    /** A copy that freezes inside a transaction keeps the account locked. */
    @Test
    void aLockedAccountStopsOnlyItselfAndOnlyForSeconds() throws SQLException {
        bank.open("stuck", 1_000);
        bank.open("free", 1_000);
        String options = "?options=-c%20idle_in_transaction_session_timeout=2000ms";
        try (Connection frozen = DriverManager.getConnection(
                bank.postgres.url() + options, PostgresServer.SERVICE, PostgresServer.PASSWORD)) {
            frozen.setAutoCommit(false);
            try (var statement = frozen.createStatement()) {
                statement.execute("SELECT * FROM accounts WHERE id = 'stuck' FOR UPDATE");
            }

            assertThat(errorOf(() -> bank.pay(0, "stuck-1", 1, "stuck", 100))).isEqualTo(Status.Code.UNAVAILABLE);
            assertThat(bank.pay(0, "free-1", 1, "free", 100).getApproved()).isTrue();

            RunningBank.sleep(1_500);
            assertThat(bank.pay(0, "stuck-1", 2, "stuck", 100).getApproved()).isTrue();
        }
    }

    @Test
    void aSilentDatabaseIsNoAnswerAndNeverANo() {
        bank.open("silent", 1_000);
        bank.postgres.freeze();
        try {
            assertThat(errorOf(() -> bank.pay(0, "silent-1", 1, "silent", 100)))
                    .isIn(Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED);
        } finally {
            bank.postgres.wakeUp();
        }
        // Broken connections are noticed and replaced.
        for (int i = 0; i < 20; i++) {
            try {
                assertThat(bank.pay(i, "silent-1", i + 2, "silent", 100).getApproved())
                        .isTrue();
                break;
            } catch (io.grpc.StatusRuntimeException e) {
                RunningBank.sleep(200);
            }
        }
        assertThat(bank.read("silent").getBalancePaise()).isEqualTo(900);
    }

    // --- What the database refuses by itself (G6)

    @Test
    void nobodyCanChangeTheLedger() {
        bank.open("final", 1_000);
        JdbcClient service = JdbcClient.create(
                new DriverManagerDataSource(bank.postgres.url(), PostgresServer.SERVICE, PostgresServer.PASSWORD));
        for (String change : List.of(
                "UPDATE ledger_entries SET amount_paise = 5 WHERE account_id = 'final'",
                "DELETE FROM ledger_entries WHERE account_id = 'final'",
                "TRUNCATE ledger_entries")) {
            assertThatThrownBy(() -> service.sql(change).update()).hasMessageContaining("permission denied");
            assertThatThrownBy(() -> bank.owner.sql(change).update())
                    .hasMessageContaining("ledger entries are never changed");
        }
        for (String change : List.of(
                "ALTER TABLE ledger_entries DISABLE TRIGGER ALL",
                "DROP TABLE ledger_entries",
                "DELETE FROM payments",
                "DELETE FROM accounts")) {
            assertThatThrownBy(() -> service.sql(change).update()).isInstanceOf(DataAccessException.class);
        }
        assertThat(bank.ledgerOf("final")).isEqualTo(1_000);
    }

    @Test
    void theDatabaseRefusesWhatTheRulesNeverDo() {
        bank.open("guard", 1_000);
        assertThat(bank.pay(0, "g-1", 3, "guard", 400).getApproved()).isTrue();
        bank.cancel(0, "g-2", "guard", 5);

        for (String change : List.of(
                // One entry without its other half
                "INSERT INTO ledger_entries (transfer_id, book, account_id, amount_paise, payment_id, why)"
                        + " VALUES (-1, 'CUSTOMER', 'guard', 5, 'x', 'MERGED')",
                // The same payment a second time
                "INSERT INTO ledger_entries (transfer_id, book, account_id, amount_paise, payment_id, why)"
                        + " VALUES (-2, 'CUSTOMER', 'guard', -400, 'g-1', 'PAYMENT'),"
                        + " (-2, 'SHOPS', NULL, 400, 'g-1', 'PAYMENT')",
                "UPDATE payments SET newest_try = 2 WHERE id = 'g-1'",
                "UPDATE payments SET amount_paise = 1 WHERE id = 'g-1'",
                "UPDATE payments SET state = 'YES' WHERE id = 'g-2'",
                "UPDATE accounts SET balance_paise = 7 WHERE id = 'guard'",
                "UPDATE accounts SET version = 0 WHERE id = 'guard'",
                "UPDATE accounts SET spent_paise = 0, version = version + 1 WHERE id = 'guard'",
                "UPDATE accounts SET seen_paise = spent_paise + 1 WHERE id = 'guard'")) {
            assertThatThrownBy(() -> bank.owner.sql(change).update())
                    .as(change)
                    .isInstanceOf(DataAccessException.class);
        }
        assertThat(bank.read("guard").getBalancePaise()).isEqualTo(600);
    }

    private long newestTry(String payment) {
        return bank.number("SELECT newest_try FROM payments WHERE id = ?", payment);
    }

    /** Runs all of them on 24 threads, and fails if one of them fails. */
    private static <T> List<T> atOnce(int count, Work<T> work) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(24)) {
            List<Callable<T>> calls = IntStream.range(0, count)
                    .<Callable<T>>mapToObj(i -> () -> work.run(i))
                    .toList();
            List<T> results = new java.util.ArrayList<>();
            for (Future<T> result : threads.invokeAll(calls)) {
                results.add(result.get());
            }
            return results;
        }
    }

    private interface Work<T> {
        T run(int number) throws Exception;
    }
}
