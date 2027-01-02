package io.github.airajena.stepney.main.rules;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import org.jspecify.annotations.Nullable;

/** How the main bank answers a payment, and when the answer may leave. */
public final class PaymentRules {

    private PaymentRules() {}

    /**
     * Answers one try of a payment.
     *
     * @param before what is saved for this payment ID, if anything
     * @throws ContradictionException if the same ID was used for another account or amount
     */
    public static Outcome pay(
            String accountId, Account account, @Nullable Payment before, int tryNumber, Money amount) {
        if (before != null) {
            requireSame(before, accountId, amount);
            // The number of the try is saved although the answer is old. The merge depends on it (FR-3).
            return new Outcome(account, before.answeredAgain(tryNumber));
        }
        if (account.frozen()) {
            return refuse(accountId, account, tryNumber, amount, Reason.ACCOUNT_FROZEN);
        }
        if (amount.isAbove(account.balance())) {
            return refuse(accountId, account, tryNumber, amount, Reason.NOT_ENOUGH_MONEY);
        }
        Account after = account.take(amount);
        return new Outcome(after, Payment.yes(accountId, amount, tryNumber, after.spent()));
    }

    /** A no that is also saved, so that the next try hears the same, even if the account is opened in between (FR-2). */
    public static Payment payFromUnknownAccount(
            String accountId, @Nullable Payment before, int tryNumber, Money amount) {
        if (before == null) {
            return Payment.no(accountId, amount, tryNumber, Reason.ACCOUNT_UNKNOWN);
        }
        requireSame(before, accountId, amount);
        return before.answeredAgain(tryNumber);
    }

    /** Remembered like any other cancellation (FR-4). There is no money to give back. */
    public static Payment cancelForUnknownAccount(String accountId, @Nullable Payment before, Money amount) {
        if (before != null) {
            requireSame(before, accountId, amount);
        }
        return Payment.cancelled(accountId, amount);
    }

    /** An unknown payment is saved as cancelled, so that it is refused if it arrives later (FR-4). */
    public static Outcome cancel(String accountId, Account account, @Nullable Payment before, Money amount) {
        if (before == null) {
            return new Outcome(account.changeBalance(Money.ZERO), Payment.cancelled(accountId, amount));
        }
        requireSame(before, accountId, amount);
        if (before.state() == Payment.State.CANCELLED) {
            return new Outcome(account, before);
        }
        return new Outcome(account.changeBalance(before.taken()), Payment.cancelled(accountId, amount));
    }

    /**
     * Whether the saved answer may leave now. If not, and the permission still counts, the account's newest update must
     * be stored by the backup first (FR-21).
     *
     * @param account as it is now, not as it was when the payment was decided
     * @param permission the newest one, also if it changed in the meantime (FR-23)
     */
    public static boolean mayLeave(Payment payment, Account account, Permission permission, long now) {
        return permission
                .recordAt(now)
                .filter(r -> r.activeBank().filter(b -> b == Bank.MAIN).isPresent())
                .filter(r -> payment.state() != Payment.State.YES
                        || r.cover() == Cover.UNCOVERED
                        || !payment.mark().minus(account.seen()).isAbove(r.ceiling()))
                .isPresent();
    }

    private static Outcome refuse(String accountId, Account account, int tryNumber, Money amount, Reason reason) {
        // The balance stays, but the backup must hear of this answer. So the account gets a new version.
        return new Outcome(account.changeBalance(Money.ZERO), Payment.no(accountId, amount, tryNumber, reason));
    }

    private static void requireSame(Payment before, String accountId, Money amount) {
        if (!before.isFor(accountId, amount)) {
            throw new ContradictionException(
                    "the ID belongs to " + before.amount() + " from account " + before.account());
        }
    }
}
