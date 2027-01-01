package io.github.airajena.stepney.main.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

/** For any order of payments, answers and confirmations: what shops heard and the backup does not know is limited. */
class CeilingPropertyTest {

    private static final Money CEILING = Money.ofPaise(2_000);
    private static final Permission COVERED =
            new Permission(new SharedRecord(Phase.MAIN, 1, Cover.COVERED, CEILING), 0);

    @Property
    void whatTheBackupDoesNotKnowNeverPassesTheCeiling(
            @ForAll @Size(min = 1, max = 60) List<@IntRange(max = 3_999) Integer> steps) {
        Account account = Account.open(Money.ofPaise(50_000));
        List<Payment> payments = new ArrayList<>();
        Set<Integer> heard = new HashSet<>();
        List<Integer> sent = new ArrayList<>(); // updates on their way: how many payments each one contains
        int known = 0;

        for (int step : steps) {
            int kind = step % 4;
            int value = step / 4;
            if (kind == 0 || payments.isEmpty()) {
                Outcome outcome = PaymentRules.pay("a", account, null, 1, Money.ofPaise(value + 1L));
                account = outcome.account();
                payments.add(outcome.payment());
            } else if (kind == 1) {
                int chosen = value % payments.size();
                if (PaymentRules.mayLeave(payments.get(chosen), account, COVERED, 1)) {
                    heard.add(chosen);
                }
            } else if (kind == 2) {
                sent.add(payments.size());
            } else if (!sent.isEmpty()) {
                int contains = sent.remove(/* index */ value % sent.size());
                known = Math.max(known, contains);
                account = account.confirmed(spentAfter(payments, contains));
            }

            int backupKnows = known;
            long heardAndUnknown = heard.stream()
                    .filter(position -> position >= backupKnows)
                    .mapToLong(position -> payments.get(position).taken().paise())
                    .sum();
            assertThat(heardAndUnknown).isLessThanOrEqualTo(CEILING.paise());
        }
    }

    private static Money spentAfter(List<Payment> payments, int count) {
        return Money.ofPaise(payments.stream()
                .limit(count)
                .mapToLong(payment -> payment.taken().paise())
                .sum());
    }
}
