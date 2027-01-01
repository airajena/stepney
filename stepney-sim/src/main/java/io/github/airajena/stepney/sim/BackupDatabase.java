package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.backup.rules.BackupRules;
import io.github.airajena.stepney.backup.rules.Decision;
import io.github.airajena.stepney.backup.rules.Gate;
import io.github.airajena.stepney.backup.rules.KnownAnswer;
import io.github.airajena.stepney.backup.rules.Outcome;
import io.github.airajena.stepney.backup.rules.Payment;
import io.github.airajena.stepney.backup.rules.Reason;
import io.github.airajena.stepney.backup.rules.Usage;
import io.github.airajena.stepney.backup.rules.View;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.sim.Messages.Kind;
import io.github.airajena.stepney.sim.Messages.Numbered;
import io.github.airajena.stepney.sim.Messages.Summary;
import io.github.airajena.stepney.sim.Messages.Told;
import io.github.airajena.stepney.sim.Messages.Try;
import io.github.airajena.stepney.sim.Messages.Update;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/** The backup bank's database. It survives crashes, and each public method is one transaction. */
final class BackupDatabase {

    private final Conduct conduct;
    private final Map<String, View> views = new TreeMap<>();
    private final Map<String, Usage> usages = new TreeMap<>();
    private final Map<String, Map<String, Payment>> payments = new TreeMap<>();
    private final Map<String, KnownAnswer> known = new HashMap<>();
    private final Map<String, List<Numbered>> decisions = new TreeMap<>();
    private Gate gate = Gate.NEVER_OPENED;

    BackupDatabase(Conduct conduct, Map<String, Long> balances) {
        this.conduct = conduct;
        balances.forEach((account, balance) -> views.put(account, new View(Money.ofPaise(balance), false, 0, 0)));
    }

    /** What the network hears. The result is empty if the gate is closed for this term. */
    @Nullable
    Result pay(Try t, SharedRecord record) {
        if (!letsIn(record.term())) {
            return null;
        }
        Outcome outcome = conduct.payAtBackup(
                t.account(),
                views.get(t.account()),
                usage(t.account()),
                payments(t.account()).get(t.payment()),
                known.get(t.payment()),
                t.number(),
                t.amount(),
                record);
        save(t.account(), t.payment(), outcome);
        Reason refusal = outcome.refusal();
        return new Result(refusal == null ? null : refusal.name());
    }

    boolean cancel(Try t, SharedRecord record) {
        if (!letsIn(record.term())) {
            return false;
        }
        save(
                t.account(),
                t.payment(),
                BackupRules.cancel(
                        t.account(),
                        views.get(t.account()),
                        usage(t.account()),
                        payments(t.account()).get(t.payment()),
                        known.get(t.payment()),
                        t.amount()));
        return true;
    }

    boolean freeze(String account, SharedRecord record) {
        if (!letsIn(record.term())) {
            return false;
        }
        save(account, "", BackupRules.freeze(usage(account)));
        return true;
    }

    void store(List<Update> updates) {
        for (Update u : updates) {
            Told told = u.told();
            if (told != null) {
                Reason refusal = told.refusal() == null ? null : Reason.valueOf(told.refusal());
                known.putIfAbsent(told.payment(), new KnownAnswer(u.account(), told.amount(), refusal));
            }
            View update = new View(u.balance(), u.frozen(), u.version(), u.mergedUpTo());
            if (BackupRules.isNewer(views.get(u.account()), update)) {
                views.put(u.account(), update);
                Money open = payments(u.account()).values().stream()
                        .map(p -> p.takenAfter(u.mergedUpTo()))
                        .reduce(Money.ZERO, Money::plus);
                usages.put(u.account(), BackupRules.stored(update, usage(u.account()), open));
            }
        }
    }

    Summary close(long term) {
        gate = gate.close(term);
        return Summary.of(decisions);
    }

    List<Numbered> decisionsAfter(Map<String, Long> numbers) {
        List<Numbered> result = new ArrayList<>();
        decisions.forEach((account, list) ->
                result.addAll(list.subList(numbers.getOrDefault(account, 0L).intValue(), list.size())));
        return result;
    }

    Map<String, Usage> usages() {
        return usages;
    }

    /** An answer of the backup. */
    record Result(@Nullable String refusal) {}

    private boolean letsIn(long term) {
        gate = gate.open(term);
        return gate.letsIn(term);
    }

    private void save(String account, String id, Outcome outcome) {
        usages.put(account, outcome.usage());
        Payment payment = outcome.payment();
        if (payment != null) {
            payments(account).put(id, payment);
        }
        Decision decision = outcome.decision();
        if (decision != null) {
            decisions.computeIfAbsent(account, _ -> new ArrayList<>()).add(numbered(account, id, decision));
        }
    }

    private static Numbered numbered(String account, String id, Decision decision) {
        return switch (decision) {
            case Decision.Answered a ->
                new Numbered(
                        account,
                        a.number(),
                        a.reason() == null ? Kind.YES : Kind.NO,
                        id,
                        a.tryNumber(),
                        a.amount(),
                        a.reason() == null ? null : a.reason().name());
            case Decision.Cancelled c -> new Numbered(account, c.number(), Kind.CANCEL, id, 0, c.amount(), null);
            case Decision.Frozen f -> new Numbered(account, f.number(), Kind.FREEZE, "", 0, Money.ZERO, null);
        };
    }

    private Usage usage(String account) {
        return usages.getOrDefault(account, Usage.NONE);
    }

    private Map<String, Payment> payments(String account) {
        return payments.computeIfAbsent(account, _ -> new HashMap<>());
    }
}
