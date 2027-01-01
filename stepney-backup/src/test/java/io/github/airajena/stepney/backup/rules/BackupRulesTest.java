package io.github.airajena.stepney.backup.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class BackupRulesTest {

    private static final String RIYA = "riya";
    private static final Limit COVERED = new Limit(true, rupees(2_000));
    private static final Limit UNCOVERED = new Limit(false, rupees(2_000));

    // --- Deciding

    @ParameterizedTest(name = "₹{0} with {1} known, {2} open, {3} used, covered {4}: {5}")
    @CsvSource(
            nullValues = "yes",
            value = {
                // Covered: the whole known balance, minus what this bank has approved itself
                "50000, 50000, 0, 0, true, yes",
                "50001, 50000, 0, 0, true, NOT_ENOUGH_MONEY",
                "40000, 50000, 10000, 10000, true, yes",
                "40001, 50000, 10000, 10000, true, NOT_ENOUGH_MONEY",
                // Not covered: also within the ceiling
                "2000, 50000, 0, 0, false, yes",
                "2001, 50000, 0, 0, false, ABOVE_BACKUP_LIMIT",
                "500, 50000, 0, 1500, false, yes",
                "501, 50000, 0, 1500, false, ABOVE_BACKUP_LIMIT",
                "101, 100, 0, 0, false, NOT_ENOUGH_MONEY",
                // Below zero after an earlier outage
                "1, -300, 0, 0, true, NOT_ENOUGH_MONEY"
            })
    void saysYesWithinTheBalanceAndTheLimit(
            long amount, long balance, long open, long used, boolean covered, @Nullable Reason refusal) {
        Usage usage = new Usage(6, rupees(open), rupees(used), 2, false);

        Outcome outcome = pay(view(balance, 0), usage, null, null, 3, amount, covered ? COVERED : UNCOVERED);

        long taken = refusal == null ? amount : 0;
        assertThat(outcome.refusal()).isEqualTo(refusal);
        assertThat(outcome.usage()).isEqualTo(new Usage(7, rupees(open + taken), rupees(used + taken), 2, false));
        assertThat(outcome.decision()).isEqualTo(new Decision.Answered(7, 3, rupees(amount), refusal));
        assertThat(outcome.payment())
                .isEqualTo(new Payment(
                        RIYA, rupees(amount), refusal == null ? Payment.State.YES : Payment.State.NO, refusal, 3, 7));
    }

    @ParameterizedTest
    @EnumSource(Cover.class)
    void onlyACoveredTakeoverMayUseTheWholeBalance(Cover cover) {
        SharedRecord record = new SharedRecord(Phase.BACKUP, 8, cover, rupees(2_000));

        assertThat(pay(view(50_000, 0), Usage.NONE, null, null, 1, 30_000, Limit.of(record))
                                .refusal()
                        == null)
                .isEqualTo(cover == Cover.COVERED);
    }

    @Test
    void aFrozenAccountPaysNothingWhoeverFrozeIt() {
        View frozen = new View(rupees(1_000), true, 5, 0);
        Usage frozenHere = BackupRules.freeze(Usage.NONE).usage();

        assertThat(pay(frozen, Usage.NONE, null, null, 1, 1, COVERED).refusal()).isEqualTo(Reason.ACCOUNT_FROZEN);
        assertThat(pay(view(1_000, 0), frozenHere, null, null, 1, 1, COVERED).refusal())
                .isEqualTo(Reason.ACCOUNT_FROZEN);
    }

    /** The main bank may have approved an earlier try that nobody heard. Without a number, the merge would keep it. */
    @Test
    void aNoForAnUnknownAccountIsADecisionToo() {
        Outcome outcome = pay(null, Usage.NONE, null, null, 2, 100, COVERED);

        assertThat(outcome.refusal()).isEqualTo(Reason.ACCOUNT_UNKNOWN);
        assertThat(outcome.decision()).isEqualTo(new Decision.Answered(1, 2, rupees(100), Reason.ACCOUNT_UNKNOWN));
    }

    // --- Answering again

    @Test
    void aNewerTryGetsTheSameAnswerAndANumberOfItsOwn() {
        Outcome first = pay(view(1_000, 0), Usage.NONE, null, null, 1, 800, COVERED);

        Outcome newer = pay(view(1_000, 0), first.usage(), first.payment(), null, 3, 800, COVERED);

        assertThat(newer.refusal()).isNull();
        assertThat(newer.decision()).isEqualTo(new Decision.Answered(2, 3, rupees(800), null));
        // The money is taken once.
        assertThat(newer.usage()).isEqualTo(new Usage(2, rupees(800), rupees(800), 0, false));
        // The payment still belongs to the first number, which says whether it is in the balance.
        assertThat(newer.payment()).isEqualTo(new Payment(RIYA, rupees(800), Payment.State.YES, null, 3, 1));
    }

    @Test
    void anOlderOrEqualTryGetsTheAnswerWithoutADecision() {
        Outcome first = pay(view(100, 0), Usage.NONE, null, null, 2, 800, COVERED);

        for (int tryNumber : new int[] {1, 2}) {
            Outcome again = pay(view(100, 0), first.usage(), first.payment(), null, tryNumber, 800, COVERED);

            assertThat(again).isEqualTo(new Outcome(first.usage(), first.payment(), null, Reason.NOT_ENOUGH_MONEY));
        }
    }

    @Test
    void whatTheMainBankAnsweredIsRepeatedAndNumbered() {
        KnownAnswer yes = new KnownAnswer(RIYA, rupees(800), null);
        KnownAnswer no = new KnownAnswer(RIYA, rupees(800), Reason.ACCOUNT_FROZEN);

        assertThat(pay(view(0, 0), Usage.NONE, null, yes, 2, 800, COVERED))
                .isEqualTo(new Outcome(
                        // The money is already missing from the known balance, so nothing is taken here.
                        new Usage(1, Money.ZERO, Money.ZERO, 0, false),
                        new Payment(RIYA, rupees(800), Payment.State.YES, null, 2, 0),
                        new Decision.Answered(1, 2, rupees(800), null),
                        null));
        assertThat(pay(view(9_000, 0), Usage.NONE, null, no, 2, 800, COVERED))
                .isEqualTo(new Outcome(
                        new Usage(1, Money.ZERO, Money.ZERO, 0, false),
                        new Payment(RIYA, rupees(800), Payment.State.NO, Reason.ACCOUNT_FROZEN, 2, 0),
                        new Decision.Answered(1, 2, rupees(800), Reason.ACCOUNT_FROZEN),
                        Reason.ACCOUNT_FROZEN));
    }

    /** Found by seed 68217 of the simulation: the update came late, and the money was promised twice. */
    @ParameterizedTest(name = "known balance ₹{0}, ₹{1} approved here: {2}")
    @CsvSource({"500, 499, true", "500, 500, true", "500, 501, false", "0, 0, true", "-1, 0, false"})
    void aYesOfTheMainBankIsRepeatedOnlyIfItStillFits(long balance, long open, boolean yes) {
        KnownAnswer known = new KnownAnswer(RIYA, rupees(800), null);
        Usage usage = new Usage(3, rupees(open), rupees(open), 0, false);

        for (Limit limit : new Limit[] {COVERED, UNCOVERED}) {
            Outcome outcome = pay(view(balance, 0), usage, null, known, 2, 800, limit);

            assertThat(outcome.refusal()).isEqualTo(yes ? null : Reason.NOT_ENOUGH_MONEY);
            assertThat(outcome.usage()).isEqualTo(new Usage(4, rupees(open), rupees(open), 0, false));
            assertThat(outcome.decision()).isEqualTo(new Decision.Answered(4, 2, rupees(800), outcome.refusal()));
        }
    }

    @Test
    void aNoOfTheMainBankKeepsItsReasonAndAYesNeedsAKnownBalance() {
        KnownAnswer no = new KnownAnswer(RIYA, rupees(800), Reason.ACCOUNT_FROZEN);
        KnownAnswer yes = new KnownAnswer(RIYA, rupees(800), null);

        assertThat(pay(view(-1, 0), Usage.NONE, null, no, 2, 800, COVERED).refusal())
                .isEqualTo(Reason.ACCOUNT_FROZEN);
        assertThat(pay(null, Usage.NONE, null, yes, 2, 800, COVERED).refusal()).isEqualTo(Reason.NOT_ENOUGH_MONEY);
    }

    @Test
    void aRepeatedYesOfTheMainBankNeverCountsAsTakenHere() {
        KnownAnswer yes = new KnownAnswer(RIYA, rupees(800), null);
        Outcome repeated = pay(view(200, 0), Usage.NONE, null, yes, 2, 800, COVERED);
        Payment payment = Objects.requireNonNull(repeated.payment());

        assertThat(payment.takenAfter(0)).isEqualTo(Money.ZERO);
        assertThat(cancel(view(200, 0), repeated.usage(), payment, yes, 800).usage())
                .isEqualTo(new Usage(2, Money.ZERO, Money.ZERO, 0, false));
    }

    @Test
    void theOwnAnswerComesBeforeThatOfTheMainBank() {
        Outcome own = pay(view(100, 0), Usage.NONE, null, null, 1, 800, COVERED);
        KnownAnswer yes = new KnownAnswer(RIYA, rupees(800), null);

        assertThat(pay(view(100, 0), own.usage(), own.payment(), yes, 2, 800, COVERED)
                        .refusal())
                .isEqualTo(Reason.NOT_ENOUGH_MONEY);
    }

    @Test
    void theSameIdForSomethingElseIsRefused() {
        Payment own =
                pay(view(1_000, 0), Usage.NONE, null, null, 1, 800, COVERED).payment();

        assertThatThrownBy(() -> pay(view(1_000, 0), Usage.NONE, own, null, 2, 801, COVERED))
                .isInstanceOf(ContradictionException.class);
        assertThatThrownBy(() -> BackupRules.cancel("asha", null, Usage.NONE, own, null, rupees(800)))
                .isInstanceOf(ContradictionException.class);
        assertThatThrownBy(() -> pay(null, Usage.NONE, null, new KnownAnswer(RIYA, rupees(801), null), 2, 800, COVERED))
                .isInstanceOf(ContradictionException.class);
        assertThatThrownBy(
                        () -> pay(null, Usage.NONE, null, new KnownAnswer("asha", rupees(800), null), 2, 800, COVERED))
                .isInstanceOf(ContradictionException.class);
    }

    @Test
    void impossiblePaymentsAreRefused() {
        assertThatThrownBy(() -> pay(view(1, 0), Usage.NONE, null, null, 1, 0, COVERED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pay(view(1, 0), Usage.NONE, null, null, 0, 1, COVERED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Payment(RIYA, rupees(1), Payment.State.NO, null, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Cancelling

    @Test
    void aCancelledYesCanBeSpentAgain() {
        Outcome paid = pay(view(1_000, 0), Usage.NONE, null, null, 1, 800, UNCOVERED);

        Outcome cancelled = cancel(view(1_000, 0), paid.usage(), paid.payment(), null, 800);

        assertThat(cancelled.refusal()).isNull();
        assertThat(cancelled.decision()).isEqualTo(new Decision.Cancelled(2, rupees(800)));
        assertThat(cancelled.usage()).isEqualTo(new Usage(2, Money.ZERO, Money.ZERO, 0, false));
        assertThat(cancel(view(1_000, 0), cancelled.usage(), cancelled.payment(), null, 800))
                .isEqualTo(new Outcome(cancelled.usage(), cancelled.payment(), null, null));
    }

    @Test
    void aCancelledNoGivesNothingToSpend() {
        Outcome refused = pay(view(100, 0), Usage.NONE, null, null, 1, 800, COVERED);

        assertThat(cancel(view(100, 0), refused.usage(), refused.payment(), null, 800)
                        .usage())
                .isEqualTo(new Usage(2, Money.ZERO, Money.ZERO, 0, false));
    }

    @Test
    void aCancellationOfSomethingTheBackupNeverDecidedGivesNothingToSpend() {
        KnownAnswer yes = new KnownAnswer(RIYA, rupees(800), null);

        Outcome unknown = cancel(null, Usage.NONE, null, null, 800);
        Outcome known = cancel(view(200, 0), Usage.NONE, null, yes, 800);

        assertThat(unknown.usage()).isEqualTo(new Usage(1, Money.ZERO, Money.ZERO, 0, false));
        assertThat(known.usage()).isEqualTo(unknown.usage());
        assertThat(known.decision()).isEqualTo(new Decision.Cancelled(1, rupees(800)));
        // The payment itself may arrive later. It is refused, without another decision.
        assertThat(pay(view(1_000, 0), unknown.usage(), unknown.payment(), null, 1, 800, COVERED))
                .isEqualTo(new Outcome(unknown.usage(), unknown.payment(), null, Reason.ALREADY_CANCELLED));
    }

    @Test
    void aCancellationAfterTheMergeMovesNeitherOpenNorUsed() {
        Payment paid = new Payment(RIYA, rupees(800), Payment.State.YES, null, 1, 3);
        // Decision 3 is in the known balance, and the ceiling started again after decision 3.
        Usage usage = new Usage(3, Money.ZERO, Money.ZERO, 3, false);

        assertThat(cancel(view(200, 3), usage, paid, null, 800).usage())
                .isEqualTo(new Usage(4, Money.ZERO, Money.ZERO, 3, false));
    }

    // --- Learning from updates

    @Test
    void onlyANewerVersionReplacesTheView() {
        View version5 = new View(rupees(1), false, 5, 0);

        assertThat(BackupRules.isNewer(null, version5)).isTrue();
        assertThat(BackupRules.isNewer(new View(rupees(1), false, 4, 0), version5))
                .isTrue();
        assertThat(BackupRules.isNewer(version5, version5)).isFalse();
        assertThat(BackupRules.isNewer(new View(rupees(1), false, 6, 0), version5))
                .isFalse();
    }

    @Test
    void theCeilingStartsAgainOnlyWhenTheBalanceContainsEveryDecision() {
        Usage usage = new Usage(4, rupees(900), rupees(900), 0, true);

        assertThat(BackupRules.stored(view(100, 3), usage, rupees(200)))
                .isEqualTo(new Usage(4, rupees(200), rupees(900), 0, true));
        assertThat(BackupRules.stored(view(100, 4), usage, Money.ZERO))
                .isEqualTo(new Usage(4, Money.ZERO, Money.ZERO, 4, false));
    }

    @Test
    void aPaymentCountsUntilTheBalanceContainsIt() {
        Payment yes = new Payment(RIYA, rupees(800), Payment.State.YES, null, 1, 3);
        Payment no = new Payment(RIYA, rupees(800), Payment.State.NO, Reason.NOT_ENOUGH_MONEY, 1, 3);

        assertThat(yes.takenAfter(2)).isEqualTo(rupees(800));
        assertThat(yes.takenAfter(3)).isEqualTo(Money.ZERO);
        assertThat(no.takenAfter(2)).isEqualTo(Money.ZERO);
    }

    // --- Freezing

    @Test
    void freezingTwiceIsOneDecision() {
        Outcome first = BackupRules.freeze(Usage.NONE);

        assertThat(first.decision()).isEqualTo(new Decision.Frozen(1));
        assertThat(first.usage()).isEqualTo(new Usage(1, Money.ZERO, Money.ZERO, 0, true));
        assertThat(BackupRules.freeze(first.usage())).isEqualTo(new Outcome(first.usage(), null, null, null));
    }

    private static Outcome pay(
            @Nullable View view,
            Usage usage,
            @Nullable Payment own,
            @Nullable KnownAnswer known,
            int tryNumber,
            long amount,
            Limit limit) {
        return BackupRules.pay(RIYA, view, usage, own, known, tryNumber, rupees(amount), limit);
    }

    private static Outcome cancel(
            @Nullable View view, Usage usage, @Nullable Payment own, @Nullable KnownAnswer known, long amount) {
        return BackupRules.cancel(RIYA, view, usage, own, known, rupees(amount));
    }

    private static View view(long balance, long mergedUpTo) {
        return new View(rupees(balance), false, 5, mergedUpTo);
    }

    private static Money rupees(long rupees) {
        return Money.ofPaise(rupees * 100);
    }
}
