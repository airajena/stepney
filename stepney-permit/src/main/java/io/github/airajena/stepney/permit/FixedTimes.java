package io.github.airajena.stepney.permit;

import java.time.Duration;

/** The times that make a switch safe. Their home is {@code docs/02-requirements.md}, section 1. */
public final class FixedTimes {

    /** The payment network ignores an answer that comes later than this after it sent the try. */
    public static final Duration ANSWER_DEADLINE = Duration.ofSeconds(2);

    /** How long one read of the record counts, from before the read was sent. */
    public static final Duration PERMISSION = Duration.ofSeconds(3);

    /** For clocks that run at slightly different speeds. */
    public static final Duration MARGIN = Duration.ofMillis(500);

    /** After this, no answer that relied on the record before can be heard any more. */
    public static final Duration FULL_WAIT = PERMISSION.plus(ANSWER_DEADLINE).plus(MARGIN);

    /** The same when the closing side has confirmed that it stopped. */
    public static final Duration RETURN_WAIT = ANSWER_DEADLINE.plus(MARGIN);

    private FixedTimes() {}
}
