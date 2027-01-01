package io.github.airajena.stepney.permit;

import java.util.Optional;

/**
 * What one successful read of the record allows, and for how long (FR-11).
 *
 * <p>Times are values of {@link System#nanoTime()} of this process. They can be negative and wrap around, so only
 * differences mean something.
 *
 * @param readStarted taken before the read was sent. The record can have changed since then.
 */
public record Permission(SharedRecord record, long readStarted) {

    /** The record, as long as this read still counts. */
    public Optional<SharedRecord> recordAt(long now) {
        return now - readStarted < FixedTimes.PERMISSION.toNanos() ? Optional.of(record) : Optional.empty();
    }

    /** The bank that may answer now, if any. */
    public Optional<Bank> activeBankAt(long now) {
        return recordAt(now).flatMap(SharedRecord::activeBank);
    }

    /** Reads can overtake each other. The one that started later knows more. */
    public Permission orNewer(Permission other) {
        return other.readStarted - readStarted > 0 ? other : this;
    }
}
