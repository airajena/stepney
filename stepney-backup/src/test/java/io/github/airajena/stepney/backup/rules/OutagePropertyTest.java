package io.github.airajena.stepney.backup.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.Money;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;
import org.jspecify.annotations.Nullable;

/** Any mix of payments, tries, cancellations and partial merges on one account, during one outage. */
class OutagePropertyTest {

    private static final String RIYA = "riya";
    private static final Money CEILING = Money.ofPaise(2_000);

    @Property
    void neverApprovesMoreThanBalanceAndLimit(
            @ForAll @LongRange(min = -500, max = 6_000) long balance,
            @ForAll boolean covered,
            @ForAll @Size(max = 80) List<@IntRange(max = 9_999) Integer> steps) {
        View view = new View(Money.ofPaise(balance), false, 1, 0);
        Usage usage = Usage.NONE;
        Map<Integer, Payment> payments = new TreeMap<>();

        for (int step : steps) {
            int id = step / 10 % 20;
            Money amount = Money.ofPaise(100L * (id + 1));
            @Nullable Payment before = payments.get(id);
            Outcome outcome;
            if (step % 10 < 7) {
                int tryNumber = step / 200 % 5 + 1;
                outcome = BackupRules.pay(
                        RIYA, view, usage, before, null, tryNumber, amount, new Limit(covered, CEILING));
            } else if (step % 10 < 9) {
                outcome = BackupRules.cancel(RIYA, view, usage, before, null, amount);
            } else {
                // The main bank has merged some more decisions and sends the new balance.
                long upTo = Math.min(usage.lastNumber(), view.mergedUpTo() + step / 10 % 5);
                long merged = payments.values().stream()
                        .mapToLong(p -> p.amount().paise() - p.takenAfter(upTo).paise() - notTaken(p))
                        .sum();
                view = new View(Money.ofPaise(balance - merged), false, view.version() + 1, upTo);
                usage = BackupRules.stored(view, usage, open(payments, upTo));
                continue;
            }
            if (outcome.decision() != null) {
                assertThat(outcome.decision().number()).isEqualTo(usage.lastNumber() + 1);
            }
            usage = outcome.usage();
            Payment after = outcome.payment();
            if (after != null) {
                payments.put(id, after);
            }

            long approved = payments.values().stream()
                    .mapToLong(p -> p.takenAfter(0).paise())
                    .sum();
            assertThat(approved).isLessThanOrEqualTo(Math.max(0, balance));
            assertThat(usage.open()).isEqualTo(open(payments, view.mergedUpTo()));
            assertThat(usage.used()).isEqualTo(open(payments, usage.resetAt()));
            if (!covered) {
                assertThat(usage.used()).isLessThanOrEqualTo(CEILING);
            }
        }
    }

    private static long notTaken(Payment payment) {
        return payment.state() == Payment.State.YES ? 0 : payment.amount().paise();
    }

    private static Money open(Map<Integer, Payment> payments, long after) {
        return payments.values().stream().map(p -> p.takenAfter(after)).reduce(Money.ZERO, Money::plus);
    }
}
