package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.backup.rules.KnownAnswer;
import io.github.airajena.stepney.backup.rules.Usage;
import io.github.airajena.stepney.backup.rules.View;
import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.BackupDecision;
import io.github.airajena.stepney.main.rules.MergeResult;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import java.time.Duration;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** The real rules with exactly one of them broken. The simulation must notice every one (test plan, section 4). */
enum Mistake implements Conduct {
    OPEN_BACKUP_WITHOUT_WAIT("G1") {
        @Override
        public Optional<SharedRecord> openBackup(SharedRecord now, Duration seenFor) {
            return super.openBackup(now, LONG_AGO);
        }
    },

    OPEN_MAIN_WITHOUT_WAIT("G1") {
        @Override
        public Optional<SharedRecord> openMain(SharedRecord now, boolean totalsAgree, Duration gateClosedFor) {
            return super.openMain(now, totalsAgree, LONG_AGO);
        }
    },

    ANSWER_BEFORE_BACKUP_KNOWS("G2") {
        @Override
        public boolean mayLeave(
                Payment payment, Account account, Permission permission, long now, boolean backupReachable) {
            return mainBankIsOpen(permission, now);
        }
    },

    NO_LIMIT_WHEN_UNCOVERED("G2") {
        @Override
        public io.github.airajena.stepney.backup.rules.Outcome payAtBackup(
                String accountId,
                @Nullable View view,
                Usage usage,
                io.github.airajena.stepney.backup.rules.@Nullable Payment own,
                @Nullable KnownAnswer known,
                int tryNumber,
                Money amount,
                SharedRecord record) {
            SharedRecord covered = new SharedRecord(record.phase(), record.term(), Cover.COVERED, record.ceiling());
            return super.payAtBackup(accountId, view, usage, own, known, tryNumber, amount, covered);
        }
    },

    COVERED_WITHOUT_WAIT("G2") {
        @Override
        public Optional<SharedRecord> cover(SharedRecord now, Duration seenForWhenAsked, Money largestUnseen) {
            return super.cover(now, LONG_AGO, largestUnseen);
        }
    },

    STOP_HOLDING_WITHOUT_TELLING("G2") {
        @Override
        public boolean mayLeave(
                Payment payment, Account account, Permission permission, long now, boolean backupReachable) {
            return super.mayLeave(payment, account, permission, now, backupReachable)
                    || (!backupReachable && mainBankIsOpen(permission, now));
        }
    },

    RESET_CEILING_WHEN_MERGE_ENDS("G2") {
        @Override
        public void mainOpened(BackupDatabase backup) {
            backup.usages()
                    .replaceAll(
                            (_, u) -> new Usage(u.lastNumber(), u.open(), Money.ZERO, u.lastNumber(), u.frozenHere()));
        }
    },

    REPEAT_LATE_YES_UNCHECKED("G2") {
        @Override
        public io.github.airajena.stepney.backup.rules.Outcome payAtBackup(
                String accountId,
                @Nullable View view,
                Usage usage,
                io.github.airajena.stepney.backup.rules.@Nullable Payment own,
                @Nullable KnownAnswer known,
                int tryNumber,
                Money amount,
                SharedRecord record) {
            return own == null && known != null && known.refusal() == null
                    ? new io.github.airajena.stepney.backup.rules.Outcome(usage, null, null, null)
                    : super.payAtBackup(accountId, view, usage, own, known, tryNumber, amount, record);
        }
    },

    OPEN_MAIN_WITHOUT_TOTALS("G3") {
        @Override
        public Optional<SharedRecord> openMain(SharedRecord now, boolean totalsAgree, Duration gateClosedFor) {
            return super.openMain(now, true, gateClosedFor);
        }
    },

    APPLY_DECISION_TWICE("G4") {
        @Override
        public MergeResult merge(String accountId, Account account, @Nullable Payment before, BackupDecision decision) {
            MergeResult result = super.merge(accountId, account, before, decision);
            if (!(result instanceof MergeResult.AlreadyApplied)) {
                return result;
            }
            Account earlier = mergedUpTo(account, decision.number() - 1);
            return super.merge(accountId, earlier, null, decision) instanceof MergeResult.Applied again
                    ? new MergeResult.Applied(
                            mergedUpTo(again.account(), account.mergedUpTo()), again.payment(), again.openCase())
                    : result;
        }
    },

    FORGET_CANCELLATION_OF_UNKNOWN("G5") {
        @Override
        public @Nullable Outcome cancel(String accountId, Account account, @Nullable Payment before, Money amount) {
            return before == null ? null : super.cancel(accountId, account, before, amount);
        }
    },

    ALWAYS_BELIEVE_BACKUP("G5") {
        @Override
        public MergeResult merge(String accountId, Account account, @Nullable Payment before, BackupDecision decision) {
            if (before != null && decision instanceof BackupDecision.Answered a) {
                Payment older = new Payment(
                        before.account(), before.amount(), before.state(), before.reason(), 1, before.mark());
                BackupDecision newer =
                        new BackupDecision.Answered(a.number(), Math.max(2, a.tryNumber()), a.amount(), a.reason());
                return super.merge(accountId, account, older, newer);
            }
            return super.merge(accountId, account, before, decision);
        }
    },

    KEEP_YES_AFTER_NO("G5") {
        @Override
        public MergeResult merge(String accountId, Account account, @Nullable Payment before, BackupDecision decision) {
            if (before != null
                    && before.state() == Payment.State.YES
                    && decision instanceof BackupDecision.Answered a
                    && a.reason() != null) {
                return super.merge(
                        accountId, account, before, new BackupDecision.Answered(a.number(), 1, a.amount(), a.reason()));
            }
            return super.merge(accountId, account, before, decision);
        }
    },

    REPEAT_WITHOUT_SAVING_TRY("G5") {
        @Override
        public Outcome pay(String accountId, Account account, @Nullable Payment before, int tryNumber, Money amount) {
            Outcome outcome = super.pay(accountId, account, before, tryNumber, amount);
            return before == null ? outcome : new Outcome(outcome.account(), before);
        }
    };

    private static final Duration LONG_AGO = Duration.ofDays(1);

    /** The guarantee that this mistake breaks. */
    final String breaks;

    Mistake(String breaks) {
        this.breaks = breaks;
    }

    boolean isCaughtBy(World.Result result) {
        return result.broken().stream().anyMatch(line -> line.startsWith(breaks));
    }

    private static boolean mainBankIsOpen(Permission permission, long now) {
        return permission.activeBankAt(now).filter(b -> b == Bank.MAIN).isPresent();
    }

    private static Account mergedUpTo(Account a, long number) {
        return new Account(a.balance(), a.frozen(), a.version(), a.spent(), a.seen(), number);
    }
}
