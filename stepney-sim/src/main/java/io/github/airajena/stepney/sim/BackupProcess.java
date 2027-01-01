package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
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

/** One copy of the backup bank. */
final class BackupProcess {

    final Node node;
    private final World world;
    private final Watcher watcher;

    BackupProcess(World world, Node node) {
        this.world = world;
        this.node = node;
        watcher = new Watcher(world, node);
    }

    void start() {
        watcher.start();
    }

    void pay(Try t, Node router, Consumer<Answer> reply) {
        activeRecord()
                .ifPresent(record -> step(() -> {
                    BackupDatabase.Result result = world.backupDatabase.pay(t, record);
                    if (result != null) {
                        Answer answer = new Answer(Bank.BACKUP, record.term(), result.refusal());
                        step(() -> world.reply(node, router, "answer", () -> reply.accept(answer)));
                    }
                }));
    }

    void cancel(Try t, Node router, Runnable reply) {
        activeRecord()
                .ifPresent(record -> step(() -> {
                    if (world.backupDatabase.cancel(t, record)) {
                        step(() -> world.reply(node, router, "cancelled", reply));
                    }
                }));
    }

    void freeze(String account, Node router, Runnable reply) {
        activeRecord()
                .ifPresent(record -> step(() -> {
                    if (world.backupDatabase.freeze(account, record)) {
                        step(() -> world.reply(node, router, "frozen", reply));
                    }
                }));
    }

    void store(List<Update> updates, Node main, Runnable stored) {
        step(() -> {
            world.backupDatabase.store(updates);
            step(() -> world.reply(node, main, "stored", stored));
        });
    }

    void ready(Node referee, Runnable reply) {
        if (watcher.record().isPresent()) {
            world.reply(node, referee, "ready", reply);
        }
    }

    void close(long term, Node referee, Consumer<Summary> reply) {
        step(() -> {
            Summary summary = world.backupDatabase.close(term);
            step(() -> world.reply(node, referee, "closed", () -> reply.accept(summary)));
        });
    }

    void decisionsAfter(Map<String, Long> numbers, Node asker, Consumer<List<Numbered>> reply) {
        List<Numbered> decisions = world.backupDatabase.decisionsAfter(numbers);
        world.reply(node, asker, "decisions", () -> reply.accept(decisions));
    }

    private Optional<SharedRecord> activeRecord() {
        return watcher.record().filter(r -> r.activeBank().orElse(null) == Bank.BACKUP);
    }

    private void step(Runnable next) {
        world.after(world.dice.between(1, 80), node, next);
    }
}
