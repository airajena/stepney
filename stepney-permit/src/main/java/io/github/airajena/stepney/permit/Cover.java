package io.github.airajena.stepney.permit;

/** Whether the backup may rely on its balances if it takes over now. */
public enum Cover {
    /** The main bank holds answers, so the unseen spending of each account is within the ceiling. */
    COVERED,
    /** The main bank answers without waiting for the backup. */
    UNCOVERED,
    /** The main bank holds answers again, but an old one could still be on its way. */
    REJOINING
}
