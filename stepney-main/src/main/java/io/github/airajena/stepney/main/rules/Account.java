package io.github.airajena.stepney.main.rules;

import io.github.airajena.stepney.permit.Money;

/**
 * One account of the main bank.
 *
 * @param balance can be below zero, but only after a merge
 * @param version grows with every change, also if only the answer to a payment is new
 * @param spent grows with every payment that this bank approves, and never goes down
 * @param seen how much of {@code spent} the backup has confirmed
 * @param mergedUpTo the last decision of the backup that is already in the balance
 */
public record Account(Money balance, boolean frozen, long version, Money spent, Money seen, long mergedUpTo) {

    public Account {
        if (seen.isAbove(spent)) {
            throw new IllegalArgumentException("the backup cannot have seen " + seen + " of " + spent);
        }
    }

    public static Account open(Money balance) {
        return new Account(balance, false, 0, Money.ZERO, Money.ZERO, 0);
    }

    /** The backup has stored an update with this value. Confirmations can arrive late and in any order. */
    public Account confirmed(Money spentInUpdate) {
        return new Account(balance, frozen, version, spent, Money.larger(seen, spentInUpdate), mergedUpTo);
    }

    /** Freezing a frozen account changes nothing. */
    public Account freeze() {
        return frozen ? this : new Account(balance, true, version + 1, spent, seen, mergedUpTo);
    }

    public Account unfreeze() {
        return frozen ? new Account(balance, false, version + 1, spent, seen, mergedUpTo) : this;
    }

    /** What shops may have heard of and the backup does not know. */
    public Money unseen() {
        return spent.minus(seen);
    }

    Account take(Money amount) {
        return new Account(balance.minus(amount), frozen, version + 1, spent.plus(amount), seen, mergedUpTo);
    }

    Account changeBalance(Money change) {
        return new Account(balance.plus(change), frozen, version + 1, spent, seen, mergedUpTo);
    }

    Account merged(Money change, boolean freeze) {
        return new Account(balance.plus(change), frozen || freeze, version + 1, spent, seen, mergedUpTo + 1);
    }
}
