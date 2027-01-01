package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.BackupDecision;
import io.github.airajena.stepney.main.rules.MergeResult;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.main.rules.Reason;
import io.github.airajena.stepney.permit.Money;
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
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/** The main bank's database. It survives crashes, and each public method is one transaction. */
final class MainDatabase {

    /** Money that left an account, or came back to it if negative. */
    record Entry(String account, String payment, long taken) {}

    private final Conduct conduct;
    private final Map<String, Account> accounts = new TreeMap<>();
    private final Map<String, Payment> payments = new HashMap<>();
    private final List<Entry> ledger = new ArrayList<>();
    private final TreeMap<Long, Update> outbox = new TreeMap<>();
    private final Map<String, List<Numbered>> backupAnswers = new TreeMap<>();
    private final Map<MergeResult.CaseKind, Integer> cases = new TreeMap<>();
    private long lastUpdate;

    MainDatabase(Conduct conduct, Map<String, Long> balances) {
        this.conduct = conduct;
        balances.forEach((account, balance) -> accounts.put(account, Account.open(Money.ofPaise(balance))));
    }

    void pay(Try t) {
        Payment before = payments.get(t.payment());
        Outcome outcome = conduct.pay(t.account(), account(t.account()), before, t.number(), t.amount());
        save(t.account(), t.payment(), outcome.account(), outcome.payment(), before == null);
    }

    void cancel(Try t) {
        Outcome outcome = conduct.cancel(t.account(), account(t.account()), payments.get(t.payment()), t.amount());
        if (outcome != null) {
            save(t.account(), t.payment(), outcome.account(), outcome.payment(), false);
        }
    }

    void freeze(String account) {
        save(account, null, account(account).freeze(), null, false);
    }

    void merge(Numbered d) {
        BackupDecision decision = switch (d.kind()) {
            case YES -> new BackupDecision.Answered(d.number(), d.tryNumber(), d.amount(), null);
            case NO ->
                new BackupDecision.Answered(
                        d.number(), d.tryNumber(), d.amount(), Reason.valueOf(Objects.requireNonNull(d.refusal())));
            case CANCEL -> new BackupDecision.Cancelled(d.number(), d.amount());
            case FREEZE -> new BackupDecision.Frozen(d.number());
        };
        Payment before = d.kind() == Kind.FREEZE ? null : payments.get(d.payment());
        MergeResult result = conduct.merge(d.account(), account(d.account()), before, decision);
        if (result instanceof MergeResult.Applied applied) {
            save(d.account(), d.payment(), applied.account(), applied.payment(), false);
            List<Numbered> answers = backupAnswers.computeIfAbsent(d.account(), _ -> new ArrayList<>());
            if (answers.size() < d.number()) {
                answers.add(d);
            }
            if (applied.openCase() != null) {
                cases.merge(applied.openCase(), 1, Integer::sum);
            }
        }
    }

    void confirmed(String account, Money spent) {
        accounts.put(account, account(account).confirmed(spent));
    }

    void sent(List<Update> updates) {
        updates.forEach(update -> outbox.remove(update.id()));
    }

    List<Update> toSend() {
        return outbox.values().stream().limit(100).toList();
    }

    /** The account as it is now, for a direct push. */
    Update newest(String account, @Nullable String payment) {
        return update(0, account, account(account), payment == null ? null : told(payment, payment(payment)));
    }

    Account account(String id) {
        return Objects.requireNonNull(accounts.get(id));
    }

    Payment payment(String id) {
        return Objects.requireNonNull(payments.get(id));
    }

    Money largestUnseen() {
        return accounts.values().stream().map(Account::unseen).reduce(Money.ZERO, Money::larger);
    }

    Map<String, Long> mergedUpTo() {
        Map<String, Long> numbers = new TreeMap<>();
        accounts.forEach((id, account) -> numbers.put(id, account.mergedUpTo()));
        return numbers;
    }

    Summary totals() {
        return Summary.of(backupAnswers);
    }

    List<Entry> ledger() {
        return ledger;
    }

    Map<MergeResult.CaseKind, Integer> cases() {
        return cases;
    }

    private void save(
            String id, @Nullable String paymentId, Account after, @Nullable Payment payment, boolean tellAnswer) {
        Account before = account(id);
        accounts.put(id, after);
        if (payment != null && paymentId != null) {
            payments.put(paymentId, payment);
        }
        long taken = before.balance().minus(after.balance()).paise();
        if (taken != 0) {
            ledger.add(new Entry(id, Objects.requireNonNull(paymentId), taken));
        }
        if (after.version() != before.version()) {
            Told told = tellAnswer && payment != null && paymentId != null ? told(paymentId, payment) : null;
            outbox.put(++lastUpdate, update(lastUpdate, id, after, told));
        }
    }

    private static Told told(String id, Payment payment) {
        Reason refusal = payment.refusal();
        return new Told(id, payment.amount(), refusal == null ? null : refusal.name());
    }

    private static Update update(long id, String account, Account a, @Nullable Told told) {
        return new Update(id, account, a.balance(), a.frozen(), a.version(), a.mergedUpTo(), a.spent(), told);
    }
}
