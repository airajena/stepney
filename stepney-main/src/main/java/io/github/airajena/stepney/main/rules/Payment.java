package io.github.airajena.stepney.main.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/**
 * What the main bank has saved for one payment ID.
 *
 * @param reason only for a no
 * @param newestTry the newest try that was answered, by either bank
 * @param mark the value of {@link Account#spent()} right after this payment. It decides whether a yes may leave.
 */
public record Payment(
        String account, Money amount, State state, @Nullable Reason reason, int newestTry, Money mark) {

    public enum State {
        YES,
        NO,
        CANCELLED
    }

    /** A cancellation is newer than every try. */
    static final int AFTER_EVERY_TRY = Integer.MAX_VALUE;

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

    static Payment yes(String account, Money amount, int tryNumber, Money mark) {
        return new Payment(account, amount, State.YES, null, tryNumber, mark);
    }

    static Payment no(String account, Money amount, int tryNumber, Reason reason) {
        return new Payment(account, amount, State.NO, reason, tryNumber, Money.ZERO);
    }

    static Payment cancelled(String account, Money amount) {
        return new Payment(account, amount, State.CANCELLED, null, AFTER_EVERY_TRY, Money.ZERO);
    }

    /** What the network hears: nothing if approved, otherwise the reason. */
    public @Nullable Reason refusal() {
        return state == State.CANCELLED ? Reason.ALREADY_CANCELLED : reason;
    }

    /** What this payment has taken from the account. */
    Money taken() {
        return state == State.YES ? amount : Money.ZERO;
    }

    boolean isFor(String otherAccount, Money otherAmount) {
        return account.equals(otherAccount) && amount.equals(otherAmount);
    }

    Payment answeredAgain(int tryNumber) {
        return new Payment(account, amount, state, reason, Math.max(newestTry, tryNumber), mark);
    }
}
