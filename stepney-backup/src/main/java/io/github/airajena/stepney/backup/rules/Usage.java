package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;

/**
 * What the backup itself did with an account. It exists also for accounts that the main bank never mentioned.
 *
 * @param lastNumber the number of the newest decision, 0 if there is none
 * @param open own approvals that are not in the known balance yet
 * @param used own approvals that count against the ceiling
 * @param resetAt decisions up to this number no longer count against the ceiling
 * @param frozenHere whether the account was frozen during this outage
 */
public record Usage(long lastNumber, Money open, Money used, long resetAt, boolean frozenHere) {

    public static final Usage NONE = new Usage(0, Money.ZERO, Money.ZERO, 0, false);

    Usage nextNumber() {
        return new Usage(lastNumber + 1, open, used, resetAt, frozenHere);
    }

    Usage plus(Money amount) {
        return new Usage(lastNumber, open.plus(amount), used.plus(amount), resetAt, frozenHere);
    }

    Usage minus(Money fromOpen, Money fromUsed) {
        return new Usage(lastNumber, open.minus(fromOpen), used.minus(fromUsed), resetAt, frozenHere);
    }

    Usage freeze() {
        return new Usage(lastNumber, open, used, resetAt, true);
    }
}
