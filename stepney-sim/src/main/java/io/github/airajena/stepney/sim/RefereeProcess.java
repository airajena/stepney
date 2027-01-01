package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.referee.rules.FailureDetector;
import io.github.airajena.stepney.referee.rules.RecordChanges;
import io.github.airajena.stepney.referee.rules.Slot;
import io.github.airajena.stepney.sim.Messages.Summary;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** One copy of the referee. Both copies act, and etcd refuses the one that comes second. */
final class RefereeProcess {

    /** Reports and signs of life that are older than this are not used. */
    private static final long FRESH = 700;

    /** If the merge does not finish in this time, the backup is opened again. */
    private static final Duration RETURN_PATIENCE = Duration.ofSeconds(20);

    private record Report(long at, List<Slot> slots) {}

    final Node node;
    private final World world;
    private final TreeMap<String, Report> reports = new TreeMap<>();
    private Etcd.@Nullable Versioned newest;
    private long seenSince;
    private long backupReadyAt;
    private @Nullable Summary closed;
    private long closedSince;

    RefereeProcess(World world, Node node) {
        this.world = world;
        this.node = node;
    }

    void start() {
        reports.clear();
        newest = null;
        backupReadyAt = -FRESH;
        closed = null;
        world.every(250, node, () -> {
            watch();
            world.read(node, this::act);
        });
    }

    // --- What people and the main bank ask for

    void takeOver() {
        change(RecordChanges::closeMain);
    }

    void startReturn() {
        change(RecordChanges::closeBackup);
    }

    void changeCeiling(Money ceiling) {
        change(record -> RecordChanges.changeCeiling(record, ceiling));
    }

    void uncover() {
        change(RecordChanges::uncover);
    }

    void rejoin() {
        change(RecordChanges::rejoin);
    }

    // --- What the referee does by itself

    private void watch() {
        for (RouterProcess router : world.bothRouters()) {
            world.send(node, router.node, "report", () -> {
                List<Slot> slots = router.report();
                world.reply(
                        router.node,
                        node,
                        "report",
                        () -> reports.put(router.node.name, new Report(world.now(), slots)));
            });
        }
        BackupProcess backup = world.backup();
        world.send(node, backup.node, "ready", () -> backup.ready(node, () -> backupReadyAt = world.now()));
    }

    private void act(Etcd.Versioned value) {
        if (newest != null && value.revision() < newest.revision()) {
            return; // an older read that came back later
        }
        if (newest == null || value.revision() > newest.revision()) {
            // Counted from now, and not from when the change was made: this referee did not see that (FR-12).
            seenSince = node.nanos(world.now());
            closed = null;
            newest = value;
        }
        switch (value.record().phase()) {
            case MAIN -> {
                if (isMainSilent() && world.now() - backupReadyAt <= FRESH) {
                    change(RecordChanges::closeMain);
                } else if (value.record().cover() == Cover.REJOINING) {
                    checkCover(value.revision());
                }
            }
            case TO_BACKUP -> change(record -> world.conduct.openBackup(record, since(seenSince)));
            case BACKUP -> {}
            case TO_MAIN -> bringMainBack(value);
        }
    }

    private boolean isMainSilent() {
        List<Slot> sum = new ArrayList<>();
        for (Report report : reports.values()) {
            if (world.now() - report.at() > FRESH || report.slots().isEmpty()) {
                continue;
            }
            for (int i = 0; i < report.slots().size(); i++) {
                Slot slot = report.slots().get(i);
                if (sum.size() <= i) {
                    sum.add(slot);
                } else {
                    Slot other = sum.get(i);
                    sum.set(
                            i,
                            new Slot(
                                    slot.tries() + other.tries(),
                                    slot.answered() + other.answered(),
                                    slot.testCallAnswered() || other.testCallAnswered()));
                }
            }
        }
        return FailureDetector.isSilent(sum);
    }

    private void checkCover(long revision) {
        Duration seenForWhenAsked = since(seenSince);
        MainProcess main = world.main();
        world.send(
                node,
                main.node,
                "largest unseen",
                () -> main.largestUnseen(node, largest -> {
                    if (newest != null && newest.revision() == revision) {
                        change(record -> world.conduct.cover(record, seenForWhenAsked, largest));
                    }
                }));
    }

    private void bringMainBack(Etcd.Versioned value) {
        if (since(seenSince).compareTo(RETURN_PATIENCE) > 0) {
            world.count("return given up");
            change(RecordChanges::reopenBackup);
            return;
        }
        Summary summary = closed;
        if (summary == null) {
            BackupProcess backup = world.backup();
            world.send(
                    node,
                    backup.node,
                    "close",
                    () -> backup.close(value.record().term(), node, answer -> {
                        if (newest != null && newest.revision() == value.revision() && closed == null) {
                            closed = answer;
                            closedSince = node.nanos(world.now());
                        }
                    }));
            return;
        }
        MainProcess main = world.main();
        world.send(
                node,
                main.node,
                "totals",
                () -> main.totals(node, totals -> {
                    if (newest != null && newest.revision() == value.revision()) {
                        change(record -> world.conduct.openMain(record, totals.equals(summary), since(closedSince)));
                    }
                }));
    }

    /** Works on what this referee has read last. If that is no longer true, etcd refuses the change. */
    private void change(Function<SharedRecord, Optional<SharedRecord>> rule) {
        Etcd.Versioned value = newest;
        if (value != null) {
            rule.apply(value.record()).ifPresent(next -> world.write(node, next, value.revision()));
        }
    }

    private Duration since(long started) {
        return Duration.ofNanos(node.nanos(world.now()) - started);
    }
}
