package io.github.airajena.stepney.referee.rules;

import java.util.List;

/** Decides when the main bank counts as silent (FR-13). A false alarm costs seconds of payments, never correctness. */
public final class FailureDetector {

    /** So many bad slots in a row, and the main bank counts as silent. */
    public static final int BAD_SLOTS = 4;

    /** With fewer tries in all these slots together, single payments prove little, and the test calls decide. */
    static final int ENOUGH_TRIES = 20;

    private FailureDetector() {}

    /**
     * Whether the main bank counts as silent.
     *
     * @param newest the newest slots, for which the time for answers is over. Slots that no router has reported are
     *     left out by the caller, which must then start again: a silent router proves nothing about the bank.
     */
    public static boolean isSilent(List<Slot> newest) {
        if (newest.size() != BAD_SLOTS) {
            return false;
        }
        boolean busy = newest.stream().mapToInt(Slot::tries).sum() >= ENOUGH_TRIES;
        return newest.stream()
                .allMatch(slot -> (busy && slot.tries() > 0) ? slot.mostTriesUnanswered() : !slot.testCallAnswered());
    }
}
