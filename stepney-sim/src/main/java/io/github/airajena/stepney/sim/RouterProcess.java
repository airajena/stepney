package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.referee.rules.Slot;
import io.github.airajena.stepney.sim.Messages.Answer;
import io.github.airajena.stepney.sim.Messages.Try;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** Sends each try to the active bank, once, and counts what comes back from the main bank. */
final class RouterProcess {

    /** A try without a reply for this long counts as unanswered. */
    private static final long SILENT_AFTER = 1_000;

    private static final long SLOT = 500;

    private static final class Counter {
        private final boolean mainBankWasOpen;
        private int tries;
        private int answered;
        private boolean testCallAnswered;

        Counter(boolean mainBankWasOpen) {
            this.mainBankWasOpen = mainBankWasOpen;
        }
    }

    final Node node;
    private final World world;
    private final Watcher watcher;
    private final Deque<Counter> slots = new ArrayDeque<>();

    RouterProcess(World world, Node node) {
        this.world = world;
        this.node = node;
        watcher = new Watcher(world, node);
    }

    void start() {
        slots.clear();
        watcher.start();
        world.every(SLOT, node, () -> {
            Counter slot = new Counter(active() == Bank.MAIN);
            slots.addFirst(slot);
            if (slots.size() > 7) {
                slots.removeLast();
            }
            MainProcess main = world.main();
            long sent = world.now();
            world.send(
                    node,
                    main.node,
                    "test call",
                    () -> main.testCall(node, () -> {
                        slot.testCallAnswered |= world.now() - sent <= SILENT_AFTER;
                    }));
        });
    }

    void pay(Try t, Consumer<Answer> reply) {
        Consumer<Answer> back = answer -> world.reply(node, network(), "answer", () -> reply.accept(answer));
        Bank active = active();
        if (active == Bank.MAIN) {
            Counter slot = slots.getFirst();
            slot.tries++;
            long sent = world.now();
            MainProcess main = world.main();
            world.send(
                    node,
                    main.node,
                    "pay " + t.payment() + " " + t.number(),
                    () -> main.pay(t, node, answer -> {
                        if (world.now() - sent <= SILENT_AFTER) {
                            slot.answered++;
                        }
                        back.accept(answer);
                    }));
        } else if (active == Bank.BACKUP) {
            BackupProcess backup = world.backup();
            world.send(node, backup.node, "pay " + t.payment() + " " + t.number(), () -> backup.pay(t, node, back));
        }
    }

    void cancel(Try t, Runnable accepted) {
        Runnable back = () -> world.reply(node, network(), "cancelled", accepted);
        Bank active = active();
        if (active == Bank.MAIN) {
            MainProcess main = world.main();
            world.send(node, main.node, "cancel " + t.payment(), () -> main.cancel(t, node, back));
        } else if (active == Bank.BACKUP) {
            BackupProcess backup = world.backup();
            world.send(node, backup.node, "cancel " + t.payment(), () -> backup.cancel(t, node, back));
        }
    }

    void freeze(String account, Runnable confirmed) {
        Runnable back = () -> world.reply(node, network(), "frozen", confirmed);
        Bank active = active();
        if (active == Bank.MAIN) {
            MainProcess main = world.main();
            world.send(node, main.node, "freeze", () -> main.freeze(account, node, back));
        } else if (active == Bank.BACKUP) {
            BackupProcess backup = world.backup();
            world.send(node, backup.node, "freeze", () -> backup.freeze(account, node, back));
        }
    }

    /**
     * The newest four slots for which the time for answers is over. Empty if this router was not allowed to use the main
     * bank in one of them: a bank that may not answer is not silent.
     */
    List<Slot> report() {
        List<Counter> judged = slots.stream().skip(3).toList();
        boolean usable = judged.size() == 4 && judged.stream().allMatch(c -> c.mainBankWasOpen);
        return usable
                ? judged.stream()
                        .map(c -> new Slot(c.tries, c.answered, c.testCallAnswered))
                        .toList()
                : List.of();
    }

    private @Nullable Bank active() {
        Optional<SharedRecord> record = watcher.record();
        return record.flatMap(SharedRecord::activeBank).orElse(null);
    }

    private Node network() {
        return world.outsideNode();
    }
}
