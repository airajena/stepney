package io.github.airajena.stepney.main.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PaymentRulesTest {

    private static final String RIYA = "riya";
    private static final long NOW = 1_000_000_000L;
    private static final long THREE_SECONDS = 3_000_000_000L;

    // --- Deciding

    @Test
    void aYesTakesTheMoneyAndCountsAsSpent() {
        Outcome outcome = PaymentRules.pay(RIYA, Account.open(rupees(1_000)), null, 1, rupees(1_000));

        assertThat(outcome.account()).isEqualTo(new Account(Money.ZERO, false, 1, rupees(1_000), Money.ZERO, 0));
        assertThat(outcome.payment())
                .isEqualTo(new Payment(RIYA, rupees(1_000), Payment.State.YES, null, 1, rupees(1_000)));
        assertThat(outcome.payment().refusal()).isNull();
    }

    @Test
    void aNoChangesNothingButTheVersionSoThatTheBackupHearsOfIt() {
        Outcome outcome = PaymentRules.pay(RIYA, Account.open(rupees(1_000)), null, 2, rupees(1_001));

        assertThat(outcome.account()).isEqualTo(new Account(rupees(1_000), false, 1, Money.ZERO, Money.ZERO, 0));
        assertThat(outcome.payment())
                .isEqualTo(new Payment(RIYA, rupees(1_001), Payment.State.NO, Reason.NOT_ENOUGH_MONEY, 2, Money.ZERO));
    }

    @Test
    void aFrozenAccountPaysNothing() {
        Account frozen = Account.open(rupees(1_000)).freeze();

        assertThat(frozen).isEqualTo(new Account(rupees(1_000), true, 1, Money.ZERO, Money.ZERO, 0));
        assertThat(PaymentRules.pay(RIYA, frozen, null, 1, rupees(1)).payment().refusal())
                .isEqualTo(Reason.ACCOUNT_FROZEN);
    }

    @Test
    void onlyARealChangeOfTheFreezeIsANewVersion() {
        Account open = Account.open(rupees(1_000));
        Account frozen = open.freeze();

        assertThat(frozen.freeze()).isEqualTo(frozen);
        assertThat(open.unfreeze()).isEqualTo(open);
        assertThat(frozen.unfreeze()).isEqualTo(new Account(rupees(1_000), false, 2, Money.ZERO, Money.ZERO, 0));
    }

    @Test
    void anUnknownAccountGetsANoThatIsRepeated() {
        Payment no = PaymentRules.payFromUnknownAccount(RIYA, null, 2, rupees(5));

        assertThat(no).isEqualTo(new Payment(RIYA, rupees(5), Payment.State.NO, Reason.ACCOUNT_UNKNOWN, 2, Money.ZERO));
        assertThat(PaymentRules.payFromUnknownAccount(RIYA, no, 3, rupees(5)).newestTry())
                .isEqualTo(3);
        assertThatThrownBy(() -> PaymentRules.payFromUnknownAccount(RIYA, no, 3, rupees(6)))
                .isInstanceOf(ContradictionException.class);
    }

    @Test
    void aCancellationForAnUnknownAccountIsRemembered() {
        Payment cancelled = PaymentRules.cancelForUnknownAccount(RIYA, null, rupees(5));

        assertThat(cancelled.state()).isEqualTo(Payment.State.CANCELLED);
        assertThat(PaymentRules.cancelForUnknownAccount(RIYA, cancelled, rupees(5)))
                .isEqualTo(cancelled);
        assertThat(PaymentRules.payFromUnknownAccount(RIYA, cancelled, 1, rupees(5))
                        .refusal())
                .isEqualTo(Reason.ALREADY_CANCELLED);
        assertThatThrownBy(() -> PaymentRules.cancelForUnknownAccount("asha", cancelled, rupees(5)))
                .isInstanceOf(ContradictionException.class);
    }

    @Test
    void aRepeatedPaymentGetsTheOldAnswerAndTheNewTryIsSaved() {
        Outcome first = PaymentRules.pay(RIYA, Account.open(rupees(1_000)), null, 1, rupees(800));

        Outcome second = PaymentRules.pay(RIYA, first.account(), first.payment(), 3, rupees(800));
        Outcome late = PaymentRules.pay(RIYA, second.account(), second.payment(), 2, rupees(800));

        assertThat(second.account()).isEqualTo(first.account());
        assertThat(second.payment().state()).isEqualTo(Payment.State.YES);
        assertThat(second.payment().newestTry()).isEqualTo(3);
        assertThat(late.payment()).isEqualTo(second.payment());
    }

    @Test
    void theSameIdForSomethingElseIsRefused() {
        Account account = Account.open(rupees(1_000));
        Payment payment = PaymentRules.pay(RIYA, account, null, 1, rupees(800)).payment();

        assertThatThrownBy(() -> PaymentRules.pay(RIYA, account, payment, 2, rupees(801)))
                .isInstanceOf(ContradictionException.class)
                .hasMessageContaining("₹800.00");
        assertThatThrownBy(() -> PaymentRules.pay("asha", account, payment, 2, rupees(800)))
                .isInstanceOf(ContradictionException.class);
        assertThatThrownBy(() -> PaymentRules.cancel(RIYA, account, payment, rupees(801)))
                .isInstanceOf(ContradictionException.class);
    }

    @Test
    void impossiblePaymentsAreRefused() {
        Account account = Account.open(rupees(1_000));

        assertThatThrownBy(() -> PaymentRules.pay(RIYA, account, null, 1, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentRules.pay(RIYA, account, null, 0, rupees(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Payment(RIYA, rupees(1), Payment.State.NO, null, 1, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> new Payment(RIYA, rupees(1), Payment.State.YES, Reason.NOT_ENOUGH_MONEY, 1, Money.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Cancelling

    @Test
    void aCancelledYesGivesTheMoneyBackOnceButStaysCountedAsSpent() {
        Outcome paid = PaymentRules.pay(RIYA, Account.open(rupees(1_000)), null, 1, rupees(800));

        Outcome cancelled = PaymentRules.cancel(RIYA, paid.account(), paid.payment(), rupees(800));
        Outcome again = PaymentRules.cancel(RIYA, cancelled.account(), cancelled.payment(), rupees(800));

        assertThat(cancelled.account()).isEqualTo(new Account(rupees(1_000), false, 2, rupees(800), Money.ZERO, 0));
        assertThat(cancelled.payment().state()).isEqualTo(Payment.State.CANCELLED);
        assertThat(again).isEqualTo(cancelled);
    }

    @Test
    void aCancelledNoGivesNothingBack() {
        Outcome refused = PaymentRules.pay(RIYA, Account.open(rupees(100)), null, 1, rupees(800));

        assertThat(PaymentRules.cancel(RIYA, refused.account(), refused.payment(), rupees(800))
                        .account()
                        .balance())
                .isEqualTo(rupees(100));
    }

    @Test
    void aPaymentThatArrivesAfterItsCancellationIsRefused() {
        Outcome cancelled = PaymentRules.cancel(RIYA, Account.open(rupees(1_000)), null, rupees(800));

        Outcome late = PaymentRules.pay(RIYA, cancelled.account(), cancelled.payment(), 1, rupees(800));

        assertThat(cancelled.account().version()).isEqualTo(1);
        assertThat(late.account().balance()).isEqualTo(rupees(1_000));
        assertThat(late.payment().refusal()).isEqualTo(Reason.ALREADY_CANCELLED);
    }

    // --- May the answer leave?

    /** The example of design section 5, with a ceiling of ₹2,000. */
    @Test
    void riyaWaitsOnlyWhenTheBackupWouldKnowTooLittle() {
        Permission covered = permission(Phase.MAIN, Cover.COVERED);
        Account account = Account.open(rupees(50_000));

        Outcome a = PaymentRules.pay(RIYA, account, null, 1, rupees(800));
        Outcome b = PaymentRules.pay(RIYA, a.account(), null, 1, rupees(900));
        Outcome c = PaymentRules.pay(RIYA, b.account(), null, 1, rupees(400));

        assertThat(PaymentRules.mayLeave(a.payment(), c.account(), covered, NOW))
                .isTrue();
        assertThat(PaymentRules.mayLeave(b.payment(), c.account(), covered, NOW))
                .isTrue();
        assertThat(PaymentRules.mayLeave(c.payment(), c.account(), covered, NOW))
                .isFalse();

        Account confirmed = c.account().confirmed(c.account().spent());
        assertThat(PaymentRules.mayLeave(c.payment(), confirmed, covered, NOW)).isTrue();

        Outcome d = PaymentRules.pay(RIYA, confirmed, null, 1, rupees(45_000));
        assertThat(PaymentRules.mayLeave(d.payment(), d.account(), covered, NOW))
                .isFalse();
        assertThat(d.account().unseen()).isEqualTo(rupees(45_000));
    }

    @ParameterizedTest
    @CsvSource({
        "MAIN, COVERED, 2000, true",
        "MAIN, COVERED, 2001, false",
        "MAIN, REJOINING, 2000, true",
        "MAIN, REJOINING, 2001, false",
        "MAIN, UNCOVERED, 2001, true",
        "TO_BACKUP, UNCOVERED, 1, false",
        "BACKUP, UNCOVERED, 1, false",
        "TO_MAIN, UNCOVERED, 1, false"
    })
    void aYesLeavesOnlyInsideTheCeilingOrIfTheRecordSaysUncovered(
            Phase phase, Cover cover, long rupees, boolean leaves) {
        Outcome paid = PaymentRules.pay(RIYA, Account.open(rupees(9_999)), null, 1, rupees(rupees));

        assertThat(PaymentRules.mayLeave(paid.payment(), paid.account(), permission(phase, cover), NOW))
                .isEqualTo(leaves);
    }

    @Test
    void nothingLeavesAfterThePermissionHasRunOut() {
        Outcome paid = PaymentRules.pay(RIYA, Account.open(rupees(9_999)), null, 1, rupees(1));
        Permission permission = permission(Phase.MAIN, Cover.UNCOVERED);

        assertThat(PaymentRules.mayLeave(paid.payment(), paid.account(), permission, NOW + THREE_SECONDS))
                .isFalse();
    }

    @Test
    void aNoNeverWaitsForTheBackup() {
        Account account = new Account(rupees(10), false, 5, rupees(9_000), Money.ZERO, 0);
        Outcome refused = PaymentRules.pay(RIYA, account, null, 1, rupees(5_000));

        assertThat(PaymentRules.mayLeave(
                        refused.payment(), refused.account(), permission(Phase.MAIN, Cover.COVERED), NOW))
                .isTrue();
    }

    @Test
    void confirmationsCanOvertakeEachOther() {
        Account account = new Account(rupees(10), false, 5, rupees(900), Money.ZERO, 0);

        assertThat(account.confirmed(rupees(700)).confirmed(rupees(300)).seen()).isEqualTo(rupees(700));
        assertThatThrownBy(() -> account.confirmed(rupees(901))).isInstanceOf(IllegalArgumentException.class);
    }

    private static Permission permission(Phase phase, Cover cover) {
        return new Permission(new SharedRecord(phase, 7, cover, rupees(2_000)), NOW);
    }

    private static Money rupees(long rupees) {
        return Money.ofPaise(rupees * 100);
    }
}
