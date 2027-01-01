package io.github.airajena.stepney.main.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/** One numbered decision of the backup for one account, as the main bank receives it. */
public sealed interface BackupDecision {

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
            @Nullable Reason reason) implements BackupDecision {}

    record Cancelled(long number, Money amount) implements BackupDecision {}

    record Frozen(long number) implements BackupDecision {}
}
