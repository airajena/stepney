package io.github.airajena.stepney.backup.rules;

/**
 * Whether decisions can be saved. Kept in the backup's database and read in the transaction of each decision, so that
 * even a copy that was frozen for an hour cannot save anything after the gate has closed (FR-43).
 *
 * @param openTerm 0 if the gate is closed
 * @param lastClosed the largest term that is over for good
 */
public record Gate(long openTerm, long lastClosed) {

    public static final Gate NEVER_OPENED = new Gate(0, 0);

    /** Has no effect for a term that is over. */
    public Gate open(long term) {
        return term > lastClosed && term > openTerm ? new Gate(term, lastClosed) : this;
    }

    /** Can be repeated. A term that was never opened is over as well. */
    public Gate close(long term) {
        return new Gate(openTerm > term ? openTerm : 0, Math.max(lastClosed, term));
    }

    public boolean letsIn(long term) {
        return openTerm != 0 && openTerm == term;
    }
}
