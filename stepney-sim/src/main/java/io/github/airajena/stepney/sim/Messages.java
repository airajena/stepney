package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.Money;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What the services say to each other. The two banks share no types, so reasons travel by name. */
final class Messages {

    private Messages() {}

    record Try(String payment, String account, Money amount, int number) {}

    /**
     * An answer on its way to the network.
     *
     * @param refusal empty for a yes
     */
    record Answer(Bank bank, long term, @Nullable String refusal) {}

    /** The newest state of one account, and the answer that caused it, if any. */
    record Update(
            long id,
            String account,
            Money balance,
            boolean frozen,
            long version,
            long mergedUpTo,
            Money spent,
            @Nullable Told told) {}

    record Told(String payment, Money amount, @Nullable String refusal) {}

    enum Kind {
        YES,
        NO,
        CANCEL,
        FREEZE
    }

    /** One decision of the backup. For a freeze, only account and number mean something. */
    record Numbered(
            String account,
            long number,
            Kind kind,
            String payment,
            int tryNumber,
            Money amount,
            @Nullable String refusal) {}

    /** For each account: the last number, and count and sum for each kind. */
    record Summary(Map<String, Map<Kind, Tally>> accounts) {

        static Summary of(Map<String, List<Numbered>> decisions) {
            Map<String, Map<Kind, Tally>> accounts = new java.util.TreeMap<>();
            decisions.forEach((account, list) -> {
                Map<Kind, Tally> tallies = new java.util.EnumMap<>(Kind.class);
                for (Numbered d : list) {
                    tallies.merge(d.kind(), new Tally(1, d.amount(), d.number()), Tally::plus);
                }
                accounts.put(account, tallies);
            });
            return new Summary(accounts);
        }
    }

    record Tally(long count, Money sum, long lastNumber) {

        Tally plus(Tally other) {
            return new Tally(count + other.count, sum.plus(other.sum), Math.max(lastNumber, other.lastNumber));
        }
    }
}
