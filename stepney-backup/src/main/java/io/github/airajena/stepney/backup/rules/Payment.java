package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/**
 * What the backup itself has answered for one payment ID.
 *
 * @param number the decision that decided it first. Repeated answers get numbers of their own. It is
 *     {@link #TAKEN_BY_MAIN_BANK} if this bank only repeated the main bank.
 */
public record Payment(
        String account, Money amount, State state, @Nullable Reason reason, int newestTry, long number) {

    public enum State {
        YES,
        NO,
        CANCELLED
    }

    /** Smaller than every decision, so the payment never counts as taken by the backup. */
    static final long TAKEN_BY_MAIN_BANK = 0;

    public Payment {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("amount must be above zero, not " + amount);
        }
        if (newestTry < 1) {
            throw new IllegalArgumentException("tries start at 1, not " + newestTry);
        }
        if ((state == State.NO) != (reason != null)) {
            throw new IllegalArgumentException("a no has a reason, and nothing else has one");
        }
    }

    static Payment cancelled(String account, Money amount, long number) {
        return new Payment(account, amount, State.CANCELLED, null, Integer.MAX_VALUE, number);
    }

    /** The amount, if this is a yes that was decided after this number. Otherwise nothing. */
    public Money takenAfter(long otherNumber) {
        return state == State.YES && number > otherNumber ? amount : Money.ZERO;
    }

    boolean isFor(String otherAccount, Money otherAmount) {
        return account.equals(otherAccount) && amount.equals(otherAmount);
    }

    Payment answeredAgain(int tryNumber) {
        return new Payment(account, amount, state, reason, tryNumber, number);
    }
}
