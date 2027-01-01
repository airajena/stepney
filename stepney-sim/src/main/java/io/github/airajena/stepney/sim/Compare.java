package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.backup.rules.BackupRules;
import io.github.airajena.stepney.backup.rules.Limit;
import io.github.airajena.stepney.backup.rules.Usage;
import io.github.airajena.stepney.backup.rules.View;
import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.main.rules.PaymentRules;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.LongStream;

/**
 * Experiment E1: one outage, replayed against four designs of a backup. All four use the real rule classes and differ
 * only in what the backup knows, in its limit, and in whether the main bank holds answers.
 *
 * <p>Customers, balances and payments are invented, so only the comparison means something. The crash is at time 0, and
 * the seconds of the takeover itself are left out, because every design loses them.
 */
public final class Compare {

    private static final int OUTAGES = 200;
    private static final int CUSTOMERS = 20_000;
    private static final int ABUSERS = 20;
    private static final long WARM_UP = 600_000;
    private static final long FIXED_LIMIT = 500_00;

    /** From a broken link to a record that says so, and from a working link to a covered backup. */
    private static final long UNTIL_UNCOVERED = 1_500;

    private static final long UNTIL_COVERED = 6_500;

    private enum Design {
        FIXED,
        OLD_BALANCE,
        BALANCE_AND_LIMIT,
        STEPNEY
    }

    /**
     * What one row of the results changes.
     *
     * @param late how old the backup's balances are, in milliseconds
     * @param shortOfMoney share of customers with less than ₹1,000
     * @param broken share of the time in which the link between the banks does not work
     * @param breaksBefore the link also breaks so long before the crash, or never if negative
     */
    private record Setting(
            long ceiling, long late, double shortOfMoney, long outage, double broken, long breaksBefore) {

        static final Setting USUAL = new Setting(2_000_00, 1_000, .05, 600_000, 0, -1);
    }

    private record Paid(long at, int customer, long amount) {}

    /** What happened in one invented outage, before any design has touched it. */
    private record Outage(List<Long> balances, List<Paid> payments, List<Span> brokenLink) {}

    private record Result(long good, long saved, long overspent, long worst, long approved, long held) {}

    /** One customer, as each bank sees them. */
    private static final class Customer {
        private final long opening;
        private Account account;
        private View view;
        private Usage usage = Usage.NONE;
        private long heard;
        private final Deque<Sent> onTheWay = new ArrayDeque<>();

        Customer(long opening) {
            this.opening = opening;
            account = Account.open(Money.ofPaise(opening));
            view = new View(Money.ofPaise(opening), false, 0, 0);
        }

        void receive(long now) {
            while (!onTheWay.isEmpty() && onTheWay.getFirst().arrives <= now) {
                store(onTheWay.removeFirst().account);
            }
        }

        void store(Account update) {
            account = account.confirmed(update.spent());
            View next = new View(update.balance(), false, update.version(), 0);
            if (BackupRules.isNewer(view, next)) {
                view = next;
            }
        }
    }

    private record Sent(long arrives, Account account) {}

    private Compare() {}

    public static void main(String[] args) {
        System.out.println(
                "Average of " + OUTAGES + " outages. Good payments saved / overspent / worst account of all\n");
        Setting usual = Setting.USUAL;
        table(
                "Ceiling",
                List.of(500L, 1_000L, 2_000L, 5_000L, 10_000L),
                v -> "₹%,d".formatted(v),
                v -> new Setting(v * 100, usual.late, usual.shortOfMoney, usual.outage, 0, -1));
        table(
                "Age of the updates",
                List.of(100L, 1_000L, 10_000L, 60_000L),
                v -> v / 1000.0 + " s",
                v -> new Setting(usual.ceiling, v, usual.shortOfMoney, usual.outage, 0, -1));
        table(
                "Customers short of money",
                List.of(1L, 5L, 20L, 50L),
                v -> v + "%",
                v -> new Setting(usual.ceiling, usual.late, v / 100.0, usual.outage, 0, -1));
        table(
                "Length of the outage",
                List.of(1L, 10L, 60L),
                v -> v + " min",
                v -> new Setting(usual.ceiling, usual.late, usual.shortOfMoney, v * 60_000, 0, -1));
        table(
                "Time with a broken link",
                List.of(0L, 1L, 5L, 20L, 50L, 100L),
                v -> v + "%",
                v -> new Setting(usual.ceiling, usual.late, usual.shortOfMoney, usual.outage, v / 100.0, -1));
        table(
                "Link breaks before the crash",
                List.of(1_000L, 10_000L, 300_000L),
                v -> v / 1000 + " s",
                v -> new Setting(usual.ceiling, usual.late, usual.shortOfMoney, usual.outage, 0, v));
    }

    private static void table(
            String title, List<Long> values, Function<Long, String> name, Function<Long, Setting> setting) {
        System.out.println("| " + title + " | A fixed ₹500 | B old balance | C balance and limit | Stepney | Held |");
        System.out.println("|---|---:|---:|---:|---:|---:|");
        for (Long value : values) {
            StringBuilder row = new StringBuilder("| " + name.apply(value));
            Setting s = setting.apply(value);
            double held = 0;
            List<Map<Design, Result>> all = LongStream.range(0, OUTAGES)
                    .parallel()
                    .mapToObj(seed -> replay(invent(new Dice(seed), s), s))
                    .toList();
            for (Design design : Design.values()) {
                List<Result> results = all.stream()
                        .map(r -> Objects.requireNonNull(r.get(design)))
                        .toList();
                row.append(" | %.1f%% / ₹%,.0f / ₹%,d"
                        .formatted(
                                results.stream()
                                        .mapToDouble(r -> 100.0 * r.saved / r.good)
                                        .average()
                                        .orElseThrow(),
                                results.stream()
                                        .mapToDouble(r -> r.overspent / 100.0)
                                        .average()
                                        .orElseThrow(),
                                results.stream().mapToLong(Result::worst).max().orElseThrow() / 100));
                held = results.stream()
                        .mapToDouble(r -> 100.0 * r.held / r.approved)
                        .average()
                        .orElseThrow();
            }
            System.out.println(row + " | %.1f%% |".formatted(held));
        }
        System.out.println();
    }

    /** All designs get the same customers, the same payments and the same broken links. */
    private static Map<Design, Result> replay(Outage outage, Setting s) {
        Map<Design, Result> results = new EnumMap<>(Design.class);
        for (Design design : Design.values()) {
            results.put(design, replay(outage, s, design));
        }
        return results;
    }

    private static Result replay(Outage outage, Setting s, Design design) {
        List<Customer> customers = outage.balances.stream().map(Customer::new).toList();
        List<Paid> payments = outage.payments;
        List<Span> broken = outage.brokenLink;

        long approved = 0;
        long held = 0;
        List<Paid> again = new ArrayList<>();
        for (Paid p : payments) {
            if (p.at >= 0) {
                break;
            }
            Customer c = customers.get(p.customer);
            c.receive(p.at);
            Outcome outcome = PaymentRules.pay("", c.account, null, 1, Money.ofPaise(p.amount));
            c.account = outcome.account();
            c.onTheWay.add(new Sent(arrival(broken, p.at + s.late), c.account));
            if (outcome.payment().state() != Payment.State.YES) {
                continue;
            }
            approved++;
            if (design == Design.STEPNEY && !mayLeave(outcome.payment(), c.account, s, cover(broken, p.at))) {
                held++;
                long works = arrival(broken, p.at);
                if (works == p.at) {
                    c.store(c.account);
                } else if (Math.min(works, brokenSince(broken, p.at) + UNTIL_UNCOVERED) >= 0) {
                    // The bank crashed while it held the answer. The shop heard nothing and tries again.
                    again.add(new Paid(0, p.customer, p.amount));
                    continue;
                }
            }
            c.heard += p.amount;
        }
        customers.forEach(c -> c.receive(0));

        Limit limit = switch (design) {
            case FIXED -> new Limit(false, Money.ofPaise(FIXED_LIMIT));
            case OLD_BALANCE -> new Limit(true, Money.ZERO);
            case BALANCE_AND_LIMIT -> new Limit(false, Money.ofPaise(s.ceiling));
            case STEPNEY -> Limit.of(record(s, cover(broken, 0)));
        };
        again.addAll(payments.stream().filter(p -> p.at >= 0).toList());
        long good = 0;
        long saved = 0;
        long[] perfect = customers.stream().mapToLong(c -> c.opening - c.heard).toArray();
        for (Paid p : again) {
            boolean isGood = p.amount <= perfect[p.customer];
            if (isGood) {
                perfect[p.customer] -= p.amount;
                good++;
            }
            Customer c = customers.get(p.customer);
            View view = design == Design.FIXED ? new View(Money.ofPaise(Long.MAX_VALUE / 2), false, 0, 0) : c.view;
            var outcome = BackupRules.pay("", view, c.usage, null, null, 2, Money.ofPaise(p.amount), limit);
            c.usage = outcome.usage();
            if (outcome.refusal() == null) {
                c.heard += p.amount;
                saved += isGood ? 1 : 0;
            }
        }
        long overspent = 0;
        long worst = 0;
        for (Customer c : customers) {
            long below = Math.max(0, c.heard - c.opening);
            overspent += below;
            worst = Math.max(worst, below);
        }
        return new Result(good, saved, overspent, worst, approved, held);
    }

    /** One payment per customer every 15 minutes, half of them below ₹300. */
    private static Outage invent(Dice dice, Setting s) {
        List<Long> balances = new ArrayList<>();
        List<Paid> payments = new ArrayList<>();
        for (int i = 0; i < CUSTOMERS; i++) {
            double rupees = dice.chance(s.shortOfMoney) ? dice.uniform(0, 1_000) : dice.logNormal(20_000, 1);
            balances.add((long) (rupees * 100));
            double at = -WARM_UP;
            while ((at += dice.exponential(900_000)) < s.outage) {
                payments.add(new Paid((long) at, i, 100 * Math.max(1, (long) dice.logNormal(300, 1.1))));
            }
        }
        // They know about the gap: they empty the account just before the crash, and then try what each design allows.
        for (int i = CUSTOMERS; i < CUSTOMERS + ABUSERS; i++) {
            balances.add(50_000_00L);
            payments.add(new Paid(-50, i, 50_000_00));
            payments.add(new Paid(30_000, i, 50_000_00));
            payments.add(new Paid(31_000, i, s.ceiling));
            payments.add(new Paid(32_000, i, FIXED_LIMIT));
        }
        payments.sort((a, b) -> Long.compare(a.at, b.at));
        return new Outage(balances, payments, brokenLink(dice, s));
    }

    /** Breaks last a minute on average, whatever their share of the time is. */
    private static List<Span> brokenLink(Dice dice, Setting s) {
        List<Span> broken = new ArrayList<>();
        if (s.broken >= 1) {
            broken.add(new Span(-WARM_UP * 2, Long.MAX_VALUE));
        } else if (s.broken > 0) {
            long at = -WARM_UP * 2;
            while (at < 0) {
                long from = at + (long) dice.exponential(60_000 * (1 - s.broken) / s.broken);
                at = from + (long) dice.exponential(60_000);
                broken.add(new Span(from, at));
            }
        }
        if (s.breaksBefore >= 0) {
            broken.add(new Span(-s.breaksBefore, Long.MAX_VALUE));
        }
        return broken;
    }

    private static Cover cover(List<Span> broken, long now) {
        for (Span span : broken) {
            if (span.from() + UNTIL_UNCOVERED <= now && (now < span.to() || now - span.to() < UNTIL_COVERED)) {
                return now < span.to() ? Cover.UNCOVERED : Cover.REJOINING;
            }
        }
        return Cover.COVERED;
    }

    /** When something that is sent now arrives: at once, or when the link works again. */
    private static long arrival(List<Span> broken, long now) {
        return broken.stream()
                .filter(span -> span.contains(now))
                .mapToLong(Span::to)
                .findFirst()
                .orElse(now);
    }

    private static long brokenSince(List<Span> broken, long now) {
        return broken.stream()
                .filter(span -> span.contains(now))
                .mapToLong(Span::from)
                .findFirst()
                .orElse(now);
    }

    private static boolean mayLeave(Payment payment, Account account, Setting s, Cover cover) {
        return PaymentRules.mayLeave(payment, account, new Permission(record(s, cover), 0), 0);
    }

    private static SharedRecord record(Setting s, Cover cover) {
        return new SharedRecord(Phase.MAIN, 1, cover, Money.ofPaise(s.ceiling));
    }
}
