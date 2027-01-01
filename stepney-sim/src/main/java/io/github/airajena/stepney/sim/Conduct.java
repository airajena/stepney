package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.backup.rules.BackupRules;
import io.github.airajena.stepney.backup.rules.KnownAnswer;
import io.github.airajena.stepney.backup.rules.Limit;
import io.github.airajena.stepney.backup.rules.Usage;
import io.github.airajena.stepney.backup.rules.View;
import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.BackupDecision;
import io.github.airajena.stepney.main.rules.MergeResult;
import io.github.airajena.stepney.main.rules.MergeRules;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.main.rules.PaymentRules;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.referee.rules.RecordChanges;
import java.time.Duration;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** The rules that the simulated services follow: the real ones. Tests replace single methods to plant mistakes. */
interface Conduct {

    Conduct REAL = new Conduct() {};

    default Optional<SharedRecord> openBackup(SharedRecord now, Duration seenFor) {
        return RecordChanges.openBackup(now, seenFor);
    }

    default Optional<SharedRecord> openMain(SharedRecord now, boolean totalsAgree, Duration gateClosedFor) {
        return RecordChanges.openMain(now, totalsAgree, gateClosedFor);
    }

    default Optional<SharedRecord> cover(SharedRecord now, Duration seenForWhenAsked, Money largestUnseen) {
        return RecordChanges.cover(now, seenForWhenAsked, largestUnseen);
    }

    /**
     * Whether an answer of the main bank may leave.
     *
     * @param backupReachable what this copy believes. The real rule does not look at it.
     */
    default boolean mayLeave(
            Payment payment, Account account, Permission permission, long now, boolean backupReachable) {
        return PaymentRules.mayLeave(payment, account, permission, now);
    }

    default Outcome pay(String accountId, Account account, @Nullable Payment before, int tryNumber, Money amount) {
        return PaymentRules.pay(accountId, account, before, tryNumber, amount);
    }

    /** What to save for a cancellation, or nothing at all. The real rule always saves it. */
    default @Nullable Outcome cancel(String accountId, Account account, @Nullable Payment before, Money amount) {
        return PaymentRules.cancel(accountId, account, before, amount);
    }

    default MergeResult merge(String accountId, Account account, @Nullable Payment before, BackupDecision decision) {
        return MergeRules.merge(accountId, account, before, decision);
    }

    default io.github.airajena.stepney.backup.rules.Outcome payAtBackup(
            String accountId,
            @Nullable View view,
            Usage usage,
            io.github.airajena.stepney.backup.rules.@Nullable Payment own,
            @Nullable KnownAnswer known,
            int tryNumber,
            Money amount,
            SharedRecord record) {
        return BackupRules.pay(accountId, view, usage, own, known, tryNumber, amount, Limit.of(record));
    }

    /** Called when the merge has ended and the main bank is active again. The real rule does nothing here. */
    default void mainOpened(BackupDatabase backup) {}
}
