package io.github.airajena.stepney.referee.rules;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.FixedTimes;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.time.Duration;
import java.util.Optional;

/**
 * Every allowed change of the shared record. An empty result means: not now, or not from here.
 *
 * <p>"Seen for" is how long this referee has known exactly this version of the record. A referee that has just started
 * has seen it for zero seconds, and so waits the full time again (FR-12).
 */
public final class RecordChanges {

    private RecordChanges() {}

    // --- From the main bank to the backup

    public static Optional<SharedRecord> closeMain(SharedRecord now) {
        return from(now, Phase.MAIN).map(r -> with(r, Phase.TO_BACKUP, r.term(), r.cover()));
    }

    /** Only after no answer of the main bank can be heard any more. The cover stays as it was at the crash. */
    public static Optional<SharedRecord> openBackup(SharedRecord now, Duration seenFor) {
        return from(now, Phase.TO_BACKUP)
                .filter(r -> isOver(FixedTimes.FULL_WAIT, seenFor))
                .map(r -> with(r, Phase.BACKUP, r.term() + 1, r.cover()));
    }

    // --- From the backup to the main bank

    public static Optional<SharedRecord> closeBackup(SharedRecord now) {
        return from(now, Phase.BACKUP).map(r -> with(r, Phase.TO_MAIN, r.term(), r.cover()));
    }

    /**
     * Only if nothing is missing, and no answer of the backup can be heard any more.
     *
     * @param totalsAgree whether the main bank has every decision of the backup (FR-44)
     * @param gateClosedFor how long ago the backup confirmed that it saves nothing more
     */
    public static Optional<SharedRecord> openMain(SharedRecord now, boolean totalsAgree, Duration gateClosedFor) {
        return from(now, Phase.TO_MAIN)
                .filter(r -> totalsAgree && isOver(FixedTimes.RETURN_WAIT, gateClosedFor))
                .map(r -> with(r, Phase.MAIN, r.term() + 1, Cover.UNCOVERED));
    }

    /** Needs no wait, because the main bank was never opened. */
    public static Optional<SharedRecord> reopenBackup(SharedRecord now) {
        return from(now, Phase.TO_MAIN).map(r -> with(r, Phase.BACKUP, r.term() + 1, r.cover()));
    }

    // --- Cover, only while the main bank is active

    /** The main bank cannot reach the backup and wants to answer without it. */
    public static Optional<SharedRecord> uncover(SharedRecord now) {
        return from(now, Phase.MAIN).filter(r -> r.cover() != Cover.UNCOVERED).map(r -> cover(r, Cover.UNCOVERED));
    }

    /** The main bank can reach the backup again and holds answers from now on. */
    public static Optional<SharedRecord> rejoin(SharedRecord now) {
        return from(now, Phase.MAIN).filter(r -> r.cover() == Cover.UNCOVERED).map(r -> cover(r, Cover.REJOINING));
    }

    /**
     * The backup may rely on its balances again.
     *
     * @param seenForWhenAsked how long the record had been seen <b>when the main bank was asked</b> for its largest
     *     unseen spending. An earlier look would miss an answer that left in between (FR-24).
     */
    public static Optional<SharedRecord> cover(SharedRecord now, Duration seenForWhenAsked, Money largestUnseen) {
        return from(now, Phase.MAIN)
                .filter(r -> r.cover() == Cover.REJOINING)
                .filter(r -> isOver(FixedTimes.FULL_WAIT, seenForWhenAsked))
                .filter(r -> !largestUnseen.isAbove(r.ceiling()))
                .map(r -> cover(r, Cover.COVERED));
    }

    /** Some copies still hold answers by the old ceiling, so the backup must not rely on the new one yet (FR-25). */
    public static Optional<SharedRecord> changeCeiling(SharedRecord now, Money ceiling) {
        return from(now, Phase.MAIN)
                .map(r -> new SharedRecord(
                        r.phase(),
                        r.term(),
                        r.cover() == Cover.UNCOVERED ? Cover.UNCOVERED : Cover.REJOINING,
                        ceiling));
    }

    private static Optional<SharedRecord> from(SharedRecord now, Phase phase) {
        return now.phase() == phase ? Optional.of(now) : Optional.empty();
    }

    private static boolean isOver(Duration wait, Duration passed) {
        return passed.compareTo(wait) >= 0;
    }

    private static SharedRecord cover(SharedRecord r, Cover cover) {
        return with(r, r.phase(), r.term(), cover);
    }

    private static SharedRecord with(SharedRecord r, Phase phase, long term, Cover cover) {
        return new SharedRecord(phase, term, cover, r.ceiling());
    }
}
