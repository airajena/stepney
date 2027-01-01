package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.main.rules.Payment;
import io.github.airajena.stepney.main.rules.Reason;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.sim.Messages.Answer;
import io.github.airajena.stepney.sim.Messages.Numbered;
import io.github.airajena.stepney.sim.Messages.Summary;
import io.github.airajena.stepney.sim.Messages.Try;
import io.github.airajena.stepney.sim.Messages.Update;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** One copy of the main bank. A freeze can fall between any two of its steps. */
final class MainProcess {

    private static final long PUSH_PATIENCE = 1_000;
    private static final long GIVE_UP_HOLDING = 3_000;

    final Node node;
    private final World world;
    private final Watcher watcher;
    private long lastConfirmation;

    MainProcess(World world, Node node) {
        this.world = world;
        this.node = node;
        watcher = new Watcher(world, node);
    }

    void start() {
        lastConfirmation = world.now();
        watcher.start();
        world.every(100, node, this::sendUpdates);
        world.every(250, node, this::askForCover);
    }

    // --- Payments

    void pay(Try t, Node router, Consumer<Answer> reply) {
        if (isActive()) {
            step(() -> {
                world.mainDatabase.pay(t);
                long started = world.now();
                step(() -> answer(t, started, 0, router, reply));
            });
        }
    }

    /** Sends the saved answer if it may leave. Otherwise the backup gets the newest update first. */
    private void answer(Try t, long started, long lastPush, Node router, Consumer<Answer> reply) {
        Permission permission = watcher.permission();
        Optional<SharedRecord> record = activeRecord();
        if (permission == null || record.isEmpty() || world.now() - started > GIVE_UP_HOLDING) {
            return;
        }
        Payment payment = world.mainDatabase.payment(t.payment());
        Account account = world.mainDatabase.account(t.account());
        if (world.conduct.mayLeave(payment, account, permission, node.nanos(world.now()), isBackupReachable())) {
            Reason refusal = payment.refusal();
            Answer answer = new Answer(Bank.MAIN, record.get().term(), refusal == null ? null : refusal.name());
            step(() -> world.reply(node, router, "answer", () -> reply.accept(answer)));
            return;
        }
        boolean push = world.now() - lastPush > 300;
        if (push) {
            world.count(lastPush == 0 ? "answers held" : "pushed again");
            push(world.mainDatabase.newest(t.account(), t.payment()), () -> {});
        }
        world.after(20, node, () -> answer(t, started, push ? world.now() : lastPush, router, reply));
    }

    void cancel(Try t, Node router, Runnable reply) {
        if (isActive()) {
            step(() -> {
                world.mainDatabase.cancel(t);
                step(() -> world.reply(node, router, "cancelled", reply));
            });
        }
    }

    void freeze(String account, Node router, Runnable reply) {
        if (isActive()) {
            step(() -> {
                world.mainDatabase.freeze(account);
                Runnable confirm = () -> world.reply(node, router, "frozen", reply);
                if (activeRecord().filter(r -> r.cover() == Cover.UNCOVERED).isPresent()) {
                    confirm.run();
                } else {
                    push(world.mainDatabase.newest(account, null), confirm);
                }
            });
        }
    }

    /** Answered only by a copy that could also answer a payment. */
    void testCall(Node router, Runnable reply) {
        if (isActive()) {
            step(() -> world.reply(node, router, "test call", reply));
        }
    }

    // --- Updates

    private void sendUpdates() {
        List<Update> updates = world.mainDatabase.toSend();
        store(updates, () -> world.mainDatabase.sent(updates));
    }

    private void push(Update update, Runnable then) {
        store(List.of(update), then);
    }

    private void store(List<Update> updates, Runnable then) {
        BackupProcess backup = world.backup();
        world.send(
                node,
                backup.node,
                "updates",
                () -> backup.store(updates, node, () -> {
                    lastConfirmation = world.now();
                    updates.forEach(u -> world.mainDatabase.confirmed(u.account(), u.spent()));
                    then.run();
                }));
    }

    private void askForCover() {
        activeRecord().ifPresent(record -> {
            RefereeProcess referee = world.referee();
            if (!isBackupReachable() && record.cover() != Cover.UNCOVERED) {
                world.send(node, referee.node, "ask", referee::uncover);
            } else if (isBackupReachable() && record.cover() == Cover.UNCOVERED) {
                world.send(node, referee.node, "ask", referee::rejoin);
            }
        });
    }

    private boolean isBackupReachable() {
        return world.now() - lastConfirmation <= PUSH_PATIENCE;
    }

    // --- Merge and return. These also work while the main bank may not answer payments.

    void mergedUpTo(Node asker, Consumer<Map<String, Long>> reply) {
        Map<String, Long> numbers = world.mainDatabase.mergedUpTo();
        world.reply(node, asker, "numbers", () -> reply.accept(numbers));
    }

    void merge(List<Numbered> decisions) {
        decisions.forEach(world.mainDatabase::merge);
    }

    void totals(Node asker, Consumer<Summary> reply) {
        Summary totals = world.mainDatabase.totals();
        world.reply(node, asker, "totals", () -> reply.accept(totals));
    }

    void largestUnseen(Node asker, Consumer<Money> reply) {
        Money largest = world.mainDatabase.largestUnseen();
        world.reply(node, asker, "largest unseen", () -> reply.accept(largest));
    }

    private boolean isActive() {
        return activeRecord().isPresent();
    }

    private Optional<SharedRecord> activeRecord() {
        return watcher.record().filter(r -> r.activeBank().orElse(null) == Bank.MAIN);
    }

    private void step(Runnable next) {
        world.after(world.dice.between(1, 80), node, next);
    }
}
