package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/** What the backup answers with old information, and how it learns from updates. */
public final class BackupRules {

    private BackupRules() {}

    /**
     * Answers one try of a payment.
     *
     * @param view empty if the main bank never mentioned this account
     * @param own what the backup has answered for this payment ID, if anything
     * @param known what the main bank has answered, if the backup was told
     * @throws ContradictionException if the same ID was used for another account or amount
     */
    public static Outcome pay(
            String accountId,
            @Nullable View view,
            Usage usage,
            @Nullable Payment own,
            @Nullable KnownAnswer known,
            int tryNumber,
            Money amount,
            Limit limit) {
        requireSame(own, known, accountId, amount);
        if (own != null) {
            return repeat(usage, own, tryNumber);
        }
        if (known != null) {
            return repeatMainBank(accountId, view, usage, known, tryNumber);
        }
        Reason refusal = refusal(view, usage, amount, limit);
        Usage after = refusal == null ? usage.nextNumber().plus(amount) : usage.nextNumber();
        long number = after.lastNumber();
        Payment.State state = refusal == null ? Payment.State.YES : Payment.State.NO;
        return new Outcome(
                after,
                new Payment(accountId, amount, state, refusal, tryNumber, number),
                new Decision.Answered(number, tryNumber, amount, refusal),
                refusal);
    }

    /** Accepted also for a payment that nobody here has heard of (FR-4). */
    public static Outcome cancel(
            String accountId,
            @Nullable View view,
            Usage usage,
            @Nullable Payment own,
            @Nullable KnownAnswer known,
            Money amount) {
        requireSame(own, known, accountId, amount);
        if (own != null && own.state() == Payment.State.CANCELLED) {
            return new Outcome(usage, own, null, null);
        }
        Usage after = usage.nextNumber();
        if (own != null) {
            // Only what this bank took, and what still counts. Money that the main bank took comes back in the merge.
            after = after.minus(own.takenAfter(mergedUpTo(view)), own.takenAfter(usage.resetAt()));
        }
        long number = after.lastNumber();
        return new Outcome(
                after, Payment.cancelled(accountId, amount, number), new Decision.Cancelled(number, amount), null);
    }

    /** The decision is empty if the account was frozen here before. */
    public static Outcome freeze(Usage usage) {
        if (usage.frozenHere()) {
            return new Outcome(usage, null, null, null);
        }
        Usage after = usage.nextNumber().freeze();
        return new Outcome(after, null, new Decision.Frozen(after.lastNumber()), null);
    }

    /** Whether the values of an update are newer than what the backup has. Its known answer is kept in any case. */
    public static boolean isNewer(@Nullable View before, View update) {
        return before == null || update.version() > before.version();
    }

    /**
     * What the backup's own side looks like after it has stored a newer view.
     *
     * @param openAfterUpdate the sum of {@link Payment#takenAfter} with {@link View#mergedUpTo()} of the new view, over
     *     all payments of the account
     */
    public static Usage stored(View update, Usage usage, Money openAfterUpdate) {
        if (update.mergedUpTo() < usage.lastNumber()) {
            return new Usage(usage.lastNumber(), openAfterUpdate, usage.used(), usage.resetAt(), usage.frozenHere());
        }
        // The balance contains everything that this bank did. Only now does the ceiling start again (FR-33).
        return new Usage(usage.lastNumber(), openAfterUpdate, Money.ZERO, usage.lastNumber(), false);
    }

    private static @Nullable Reason refusal(@Nullable View view, Usage usage, Money amount, Limit limit) {
        if (view == null) {
            return Reason.ACCOUNT_UNKNOWN;
        }
        if (view.frozen() || usage.frozenHere()) {
            return Reason.ACCOUNT_FROZEN;
        }
        if (amount.isAbove(view.balance().minus(usage.open()))) {
            return Reason.NOT_ENOUGH_MONEY;
        }
        return limit.allows(usage.used().plus(amount)) ? null : Reason.ABOVE_BACKUP_LIMIT;
    }

    private static Outcome repeat(Usage usage, Payment own, int tryNumber) {
        Reason refusal = own.state() == Payment.State.CANCELLED ? Reason.ALREADY_CANCELLED : own.reason();
        if (tryNumber <= own.newestTry()) {
            return new Outcome(usage, own, null, refusal);
        }
        // The answer is old, but the merge must learn that the shop heard it for a newer try (FR-3).
        Usage after = usage.nextNumber();
        return new Outcome(
                after,
                own.answeredAgain(tryNumber),
                new Decision.Answered(after.lastNumber(), tryNumber, own.amount(), own.reason()),
                refusal);
    }

    /**
     * Repeats what the main bank has saved, but a yes only if it still fits. No shop has heard that yes, or there would
     * be no new try. The update that tells of it may have come late, after this bank gave the same money to somebody
     * else. Either way it is a decision, because the merge must know what the shop heard for which try.
     */
    private static Outcome repeatMainBank(
            String accountId, @Nullable View view, Usage usage, KnownAnswer known, int tryNumber) {
        // The known balance came with the answer or later. So the payment is already subtracted from it.
        boolean fits = view != null && !usage.open().isAbove(view.balance());
        Reason refusal = known.refusal() == null && !fits ? Reason.NOT_ENOUGH_MONEY : known.refusal();
        Usage after = usage.nextNumber();
        Payment.State state = refusal == null ? Payment.State.YES : Payment.State.NO;
        return new Outcome(
                after,
                new Payment(accountId, known.amount(), state, refusal, tryNumber, Payment.TAKEN_BY_MAIN_BANK),
                new Decision.Answered(after.lastNumber(), tryNumber, known.amount(), refusal),
                refusal);
    }

    private static long mergedUpTo(@Nullable View view) {
        return view == null ? 0 : view.mergedUpTo();
    }

    private static void requireSame(
            @Nullable Payment own, @Nullable KnownAnswer known, String accountId, Money amount) {
        boolean sameAsOwn = own == null || own.isFor(accountId, amount);
        boolean sameAsKnown = known == null
                || (known.account().equals(accountId) && known.amount().equals(amount));
        if (!sameAsOwn || !sameAsKnown) {
            throw new ContradictionException("the ID belongs to another account or amount");
        }
    }
}
