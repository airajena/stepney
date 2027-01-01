package io.github.airajena.stepney.main.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.main.rules.MergeResult.Applied;
import io.github.airajena.stepney.main.rules.MergeResult.CaseKind;
import io.github.airajena.stepney.permit.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The table of design section 7, row by row. The payment is ₹300, and the account has ₹1,000 without it. */
class MergeRulesTest {

    private static final String RIYA = "riya";
    private static final Money AMOUNT = Money.ofPaise(30_000);
    private static final Money WITHOUT = Money.ofPaise(100_000);
    private static final Money WITH = Money.ofPaise(70_000);
    private static final Money SPENT = Money.ofPaise(40_000);

    @ParameterizedTest(name = "main {0} try {1}, backup {2} try {3}: {4} try {5}")
    @CsvSource({
        // Nothing at the main bank
        "-, 0, YES, 1, YES, 1",
        "-, 0, NO, 1, NO, 1",
        // The backup answered a newer try
        "YES, 1, YES, 2, YES, 2",
        "YES, 1, NO, 2, NO, 2",
        "NO, 1, YES, 2, YES, 2",
        "NO, 1, NO, 2, NO, 2",
        // The main bank answered a newer try: an old one reached the backup late
        "YES, 2, YES, 1, YES, 2",
        "YES, 2, NO, 1, YES, 2",
        "NO, 2, YES, 1, NO, 2",
        "NO, 2, NO, 1, NO, 2",
        // Cancelled always counts
        "CANCELLED, 0, YES, 9, CANCELLED, 2147483647",
        "CANCELLED, 0, NO, 9, CANCELLED, 2147483647",
        "-, 0, CANCELLED, 0, CANCELLED, 2147483647",
        "YES, 5, CANCELLED, 0, CANCELLED, 2147483647",
        "NO, 5, CANCELLED, 0, CANCELLED, 2147483647",
        "CANCELLED, 0, CANCELLED, 0, CANCELLED, 2147483647"
    })
    void theNewestTryCounts(
            String main, int mainTry, String backup, int backupTry, Payment.State state, int newestTry) {
        Payment before = main.equals("-") ? null : payment(Payment.State.valueOf(main), Math.max(1, mainTry));
        Account account = account(before);

        Applied applied = apply(account, before, decision(Payment.State.valueOf(backup), 4, backupTry));

        Payment after = Objects.requireNonNull(applied.payment());
        assertThat(after.state()).isEqualTo(state);
        assertThat(after.newestTry()).isEqualTo(newestTry);
        assertThat(after.amount()).isEqualTo(AMOUNT);
        assertThat(applied.openCase()).isNull();
        // The balance follows the state, the version and the number go up by one, and nothing else moves.
        assertThat(applied.account())
                .isEqualTo(new Account(state == Payment.State.YES ? WITH : WITHOUT, false, 11, SPENT, Money.ZERO, 4));
    }

    @Test
    void aMergeCanTakeAnAccountBelowZero() {
        Account account = new Account(Money.ofPaise(10_000), false, 10, SPENT, Money.ZERO, 3);

        assertThat(apply(account, null, decision(Payment.State.YES, 4, 1))
                        .account()
                        .balance())
                .isEqualTo(Money.ofPaise(-20_000));
    }

    @Test
    void aDecisionIsAppliedOnceAndInOrder() {
        Account account = account(null);

        assertThat(MergeRules.merge(RIYA, account, null, decision(Payment.State.YES, 3, 1)))
                .isInstanceOf(MergeResult.AlreadyApplied.class);
        assertThat(MergeRules.merge(RIYA, account, null, decision(Payment.State.YES, 1, 1)))
                .isInstanceOf(MergeResult.AlreadyApplied.class);
        assertThat(MergeRules.merge(RIYA, account, null, decision(Payment.State.YES, 5, 1)))
                .isInstanceOf(MergeResult.TooEarly.class);
    }

    @Test
    void anAccountThatTheBackupFrozeStaysFrozen() {
        Applied frozen = apply(account(null), null, new BackupDecision.Frozen(4));

        assertThat(frozen.payment()).isNull();
        assertThat(frozen.openCase()).isNull();
        assertThat(frozen.account()).isEqualTo(new Account(WITHOUT, true, 11, SPENT, Money.ZERO, 4));
        assertThat(apply(frozen.account(), null, decision(Payment.State.NO, 5, 1))
                        .account()
                        .frozen())
                .isTrue();
    }

    @Test
    void aPaymentOnAFrozenAccountStaysAndIsListed() {
        Account frozen = new Account(WITHOUT, true, 10, SPENT, Money.ZERO, 3);

        Applied paid = apply(frozen, null, decision(Payment.State.YES, 4, 1));
        Applied refused = apply(frozen, null, decision(Payment.State.NO, 4, 1));

        assertThat(paid.account().balance()).isEqualTo(WITH);
        assertThat(paid.openCase()).isEqualTo(CaseKind.PAID_WHILE_FROZEN);
        assertThat(refused.openCase()).isNull();
    }

    @Test
    void theSameIdForSomethingElseChangesNothingAndOpensACase() {
        Payment before = payment(Payment.State.YES, 1);
        Account account = account(before);
        Money other = Money.ofPaise(1);

        for (BackupDecision decision : new BackupDecision[] {
            new BackupDecision.Answered(4, 2, other, null), new BackupDecision.Cancelled(4, other)
        }) {
            Applied applied = apply(account, before, decision);

            assertThat(applied.openCase()).isEqualTo(CaseKind.CONTRADICTION);
            assertThat(applied.payment()).isEqualTo(before);
            assertThat(applied.account()).isEqualTo(new Account(WITH, false, 11, SPENT, Money.ZERO, 4));
        }
    }

    @Test
    void twoAnswersToTheSameTryOpenACase() {
        Payment before = payment(Payment.State.YES, 2);

        Applied different = apply(account(before), before, decision(Payment.State.NO, 4, 2));
        Applied same = apply(account(before), before, decision(Payment.State.YES, 4, 2));

        assertThat(different.openCase()).isEqualTo(CaseKind.SAME_TRY_TWO_ANSWERS);
        assertThat(different.payment()).isEqualTo(before);
        assertThat(same.openCase()).isNull();
        assertThat(same.payment()).isEqualTo(before);
    }

    /**
     * Test plan section 3: try 1 is stuck, try 2 gets a repeated yes from the main bank, then the main bank crashes and
     * try 1 arrives at the backup, which says no. The shop heard yes.
     */
    @Test
    void aRepeatedYesIsSafeFromAnOldTryOnlyBecauseTheNewTryWasSaved() {
        Account account = new Account(WITHOUT, false, 10, SPENT, Money.ZERO, 3);
        Outcome first = PaymentRules.pay(RIYA, account, null, 1, AMOUNT);
        Outcome repeated = PaymentRules.pay(RIYA, first.account(), first.payment(), 3, AMOUNT);

        Applied applied = apply(repeated.account(), repeated.payment(), decision(Payment.State.NO, 4, 2));

        assertThat(applied.account().balance()).isEqualTo(WITH);
        // Without the saved number, the same decision would have given the money back.
        assertThat(apply(first.account(), first.payment(), decision(Payment.State.NO, 4, 2))
                        .account()
                        .balance())
                .isEqualTo(WITHOUT);
    }

    private static Applied apply(Account account, @Nullable Payment before, BackupDecision decision) {
        MergeResult result = MergeRules.merge(RIYA, account, before, decision);
        assertThat(result).isInstanceOf(Applied.class);
        return (Applied) result;
    }

    private static Account account(@Nullable Payment before) {
        boolean paid = before != null && before.state() == Payment.State.YES;
        return new Account(paid ? WITH : WITHOUT, false, 10, SPENT, Money.ZERO, 3);
    }

    private static Payment payment(Payment.State state, int tryNumber) {
        return switch (state) {
            case YES -> Payment.yes(RIYA, AMOUNT, tryNumber, SPENT);
            case NO -> Payment.no(RIYA, AMOUNT, tryNumber, Reason.NOT_ENOUGH_MONEY);
            case CANCELLED -> Payment.cancelled(RIYA, AMOUNT);
        };
    }

    private static BackupDecision decision(Payment.State state, long number, int tryNumber) {
        return switch (state) {
            case YES -> new BackupDecision.Answered(number, tryNumber, AMOUNT, null);
            case NO -> new BackupDecision.Answered(number, tryNumber, AMOUNT, Reason.ABOVE_BACKUP_LIMIT);
            case CANCELLED -> new BackupDecision.Cancelled(number, AMOUNT);
        };
    }
}
