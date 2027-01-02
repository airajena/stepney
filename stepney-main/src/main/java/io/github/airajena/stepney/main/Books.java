package io.github.airajena.stepney.main;

import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.main.rules.PaymentRules;
import io.github.airajena.stepney.main.rules.Reason;
import io.github.airajena.stepney.permit.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The main bank's database. Each method that is not private is one transaction.
 *
 * <p>Every change locks the account first and the payment second. So everything about one account happens one after the
 * other, also if it arrives at two copies, and no two transactions can wait for each other.
 */
final class Books {

    private enum Why {
        PAYMENT,
        CANCELLED
    }

    private final JdbcClient sql;
    private final TransactionTemplate transaction;

    Books(JdbcClient sql, TransactionTemplate transaction) {
        this.sql = sql;
        this.transaction = transaction;
    }

    /** Answers one try, and saves the answer. */
    Outcome pay(String paymentId, String accountId, int tryNumber, Money amount, long term) {
        return inTransaction(() -> {
            Optional<Account> account = lockAccount(accountId);
            Payment before = lockPayment(paymentId);
            if (account.isEmpty()) {
                Payment no = PaymentRules.payFromUnknownAccount(accountId, before, tryNumber, amount);
                savePayment(paymentId, before, no, term);
                return withoutAccount(no);
            }
            Outcome after = PaymentRules.pay(accountId, account.get(), before, tryNumber, amount);
            savePayment(paymentId, before, after.payment(), term);
            saveAccount(accountId, account.get(), after.account());
            book(accountId, account.get(), after.account(), paymentId, Why.PAYMENT);
            return after;
        });
    }

    /** Gives the money back if it was taken, and remembers the cancellation in any case (FR-4). */
    Outcome cancel(String paymentId, String accountId, Money amount, long term) {
        return inTransaction(() -> {
            Optional<Account> account = lockAccount(accountId);
            Payment before = lockPayment(paymentId);
            if (account.isEmpty()) {
                Payment cancelled = PaymentRules.cancelForUnknownAccount(accountId, before, amount);
                savePayment(paymentId, before, cancelled, term);
                return withoutAccount(cancelled);
            }
            Outcome after = PaymentRules.cancel(accountId, account.get(), before, amount);
            savePayment(paymentId, before, after.payment(), term);
            saveAccount(accountId, account.get(), after.account());
            book(accountId, account.get(), after.account(), paymentId, Why.CANCELLED);
            return after;
        });
    }

    /** False if there is such an account. */
    boolean open(String accountId, Account account) {
        return inTransaction(() -> {
            int added = sql.sql("""
                            INSERT INTO accounts
                                (id, balance_paise, frozen, version, spent_paise, seen_paise, merged_up_to)
                            VALUES (:id, :balance, FALSE, 0, 0, 0, 0)
                            ON CONFLICT (id) DO NOTHING
                            """)
                    .param("id", accountId)
                    .param("balance", account.balance().paise())
                    .update();
            if (added == 1 && account.balance().isPositive()) {
                transfer(accountId, account.balance(), "OPENING", null, "OPENING");
            }
            return added == 1;
        });
    }

    Optional<Account> read(String accountId) {
        return account(accountId, "");
    }

    /** Changes an account without moving money. */
    Optional<Account> change(String accountId, UnaryOperator<Account> change) {
        return inTransaction(() -> {
            Optional<Account> before = lockAccount(accountId);
            Optional<Account> after = before.map(change);
            after.ifPresent(a -> saveAccount(accountId, before.orElseThrow(), a));
            return after;
        });
    }

    /**
     * The same new payment ID can arrive twice at the same moment for different accounts, or for one that does not
     * exist. Then no common row is locked, and the second one fails when it is saved. The first one is stored by then,
     * so once more is enough.
     */
    private <T> T inTransaction(Supplier<T> work) {
        try {
            return transaction.execute(_ -> work.get());
        } catch (DuplicateKeyException e) {
            return transaction.execute(_ -> work.get());
        }
    }

    private Optional<Account> lockAccount(String id) {
        return account(id, "FOR UPDATE");
    }

    private Optional<Account> account(String id, String lock) {
        return sql.sql("""
                        SELECT balance_paise, frozen, version, spent_paise, seen_paise, merged_up_to
                        FROM accounts WHERE id = :id
                        """ + lock)
                .param("id", id)
                .query((row, _) -> new Account(
                        money(row, "balance_paise"),
                        row.getBoolean("frozen"),
                        row.getLong("version"),
                        money(row, "spent_paise"),
                        money(row, "seen_paise"),
                        row.getLong("merged_up_to")))
                .optional();
    }

    private @Nullable Payment lockPayment(String id) {
        return sql.sql("""
                        SELECT account_id, amount_paise, state, reason, newest_try, mark_paise
                        FROM payments WHERE id = :id FOR UPDATE
                        """)
                .param("id", id)
                .query((row, _) -> {
                    String reason = row.getString("reason");
                    return new Payment(
                            row.getString("account_id"),
                            money(row, "amount_paise"),
                            Payment.State.valueOf(row.getString("state")),
                            reason == null ? null : Reason.valueOf(reason),
                            row.getInt("newest_try"),
                            money(row, "mark_paise"));
                })
                .optional()
                .orElse(null);
    }

    private void savePayment(String id, @Nullable Payment before, Payment after, long term) {
        if (after.equals(before)) {
            return;
        }
        Reason reason = after.reason();
        JdbcClient.StatementSpec statement = before == null
                ? sql.sql("""
                INSERT INTO payments (id, account_id, amount_paise, state, reason, newest_try, mark_paise,
                                      decided_by, decided_in_term)
                VALUES (:id, :account, :amount, :state, :reason, :try, :mark, 'MAIN', :term)
                """)
                        .param("account", after.account())
                        .param("amount", after.amount().paise())
                : sql.sql("""
                UPDATE payments
                SET state = :state, reason = :reason, newest_try = :try, mark_paise = :mark,
                    decided_by = CASE WHEN state = :state THEN decided_by ELSE 'MAIN' END,
                    decided_in_term = CASE WHEN state = :state THEN decided_in_term ELSE :term END
                WHERE id = :id
                """);
        statement
                .param("id", id)
                .param("state", after.state().name())
                .param("reason", reason == null ? null : reason.name())
                .param("try", after.newestTry())
                .param("mark", after.mark().paise())
                .param("term", term)
                .update();
    }

    private void saveAccount(String id, Account before, Account after) {
        if (after.equals(before)) {
            return;
        }
        sql.sql("""
                        UPDATE accounts
                        SET balance_paise = :balance, frozen = :frozen, version = :version, spent_paise = :spent
                        WHERE id = :id
                        """)
                .param("balance", after.balance().paise())
                .param("frozen", after.frozen())
                .param("version", after.version())
                .param("spent", after.spent().paise())
                .param("id", id)
                .update();
    }

    private void book(String accountId, Account before, Account after, String paymentId, Why why) {
        Money change = after.balance().minus(before.balance());
        if (!change.equals(Money.ZERO)) {
            transfer(accountId, change, "SHOPS", paymentId, why.name());
        }
    }

    /** Two entries that add up to zero. */
    private void transfer(
            String accountId, Money toCustomer, String otherBook, @Nullable String paymentId, String why) {
        sql.sql("""
                        WITH transfer AS (SELECT nextval('transfers') AS id)
                        INSERT INTO ledger_entries (transfer_id, book, account_id, amount_paise, payment_id, why)
                        SELECT id, 'CUSTOMER', :account, CAST(:amount AS BIGINT), :payment, :why FROM transfer
                        UNION ALL
                        SELECT id, :book, NULL, -CAST(:amount AS BIGINT), :payment, :why FROM transfer
                        """)
                .param("account", accountId)
                .param("amount", toCustomer.paise())
                .param("book", otherBook)
                .param("payment", paymentId)
                .param("why", why)
                .update();
    }

    /** Only a yes needs the account to find out whether it may leave, and this is never one. */
    private static Outcome withoutAccount(Payment payment) {
        return new Outcome(Account.open(Money.ZERO), payment);
    }

    private static Money money(ResultSet row, String column) throws SQLException {
        return Money.ofPaise(row.getLong(column));
    }
}
