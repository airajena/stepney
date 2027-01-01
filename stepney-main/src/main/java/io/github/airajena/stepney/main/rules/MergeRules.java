package io.github.airajena.stepney.main.rules;

import io.github.airajena.stepney.main.rules.MergeResult.CaseKind;
import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/**
 * How the main bank takes in one decision of the backup: the answer to the newest try counts, and a cancellation always
 * counts (FR-41).
 */
public final class MergeRules {

    private MergeRules() {}

    /**
     * Applies the next decision of an account.
     *
     * @param before what the main bank has saved for the payment of this decision, if anything
     */
    public static MergeResult merge(
            String accountId, Account account, @Nullable Payment before, BackupDecision decision) {
        if (decision.number() <= account.mergedUpTo()) {
            return new MergeResult.AlreadyApplied();
        }
        if (decision.number() > account.mergedUpTo() + 1) {
            return new MergeResult.TooEarly();
        }
        return switch (decision) {
            case BackupDecision.Frozen _ -> new MergeResult.Applied(account.merged(Money.ZERO, true), null, null);
            case BackupDecision.Cancelled cancelled ->
                before != null && !before.isFor(accountId, cancelled.amount())
                        ? keep(account, before, CaseKind.CONTRADICTION)
                        : replace(account, before, Payment.cancelled(accountId, cancelled.amount()));
            case BackupDecision.Answered answered -> merge(accountId, account, before, answered);
        };
    }

    private static MergeResult merge(
            String accountId, Account account, @Nullable Payment before, BackupDecision.Answered answered) {
        // The mark is zero, because the backup knows its own payments.
        Payment answer = answered.reason() == null
                ? Payment.yes(accountId, answered.amount(), answered.tryNumber(), Money.ZERO)
                : Payment.no(accountId, answered.amount(), answered.tryNumber(), answered.reason());
        if (before == null) {
            return replace(account, null, answer);
        }
        if (!before.isFor(accountId, answered.amount())) {
            return keep(account, before, CaseKind.CONTRADICTION);
        }
        if (before.newestTry() == answered.tryNumber() && before.state() != answer.state()) {
            return keep(account, before, CaseKind.SAME_TRY_TWO_ANSWERS);
        }
        return answered.tryNumber() > before.newestTry()
                ? replace(account, before, answer)
                : keep(account, before, null);
    }

    private static MergeResult replace(Account account, @Nullable Payment before, Payment after) {
        Money takenBefore = before == null ? Money.ZERO : before.taken();
        Money change = takenBefore.minus(after.taken());
        boolean paidWhileFrozen = account.frozen() && change.isNegative();
        return new MergeResult.Applied(
                account.merged(change, false), after, paidWhileFrozen ? CaseKind.PAID_WHILE_FROZEN : null);
    }

    private static MergeResult keep(Account account, Payment before, @Nullable CaseKind openCase) {
        return new MergeResult.Applied(account.merged(Money.ZERO, false), before, openCase);
    }
}
