package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/** One numbered decision for one account. It is never changed (FR-34). */
public sealed interface Decision {

    /** 1, 2, 3 … for each account, without gaps. */
    long number();

    /**
     * A yes or a no, for the first time or repeated for a newer try.
     *
     * @param reason empty for a yes
     */
    record Answered(
            long number,
            int tryNumber,
            Money amount,
            @Nullable Reason reason) implements Decision {}

    record Cancelled(long number, Money amount) implements Decision {}

    record Frozen(long number) implements Decision {}
}
