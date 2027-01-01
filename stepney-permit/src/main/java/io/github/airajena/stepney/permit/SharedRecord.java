package io.github.airajena.stepney.permit;

import java.util.Optional;

/**
 * What both banks must agree on. There is exactly one, in etcd, and only the referee changes it.
 *
 * @param term goes up by one each time a bank is opened
 * @param ceiling the most that one account can be overspent
 */
public record SharedRecord(Phase phase, long term, Cover cover, Money ceiling) {

    public SharedRecord {
        if (term < 1) {
            throw new IllegalArgumentException("term must be at least 1, not " + term);
        }
        if (!ceiling.isPositive()) {
            throw new IllegalArgumentException("ceiling must be above zero, not " + ceiling);
        }
    }

    /** The bank that may answer, or none during a switch. */
    public Optional<Bank> activeBank() {
        return switch (phase) {
            case MAIN -> Optional.of(Bank.MAIN);
            case BACKUP -> Optional.of(Bank.BACKUP);
            case TO_BACKUP, TO_MAIN -> Optional.empty();
        };
    }
}
