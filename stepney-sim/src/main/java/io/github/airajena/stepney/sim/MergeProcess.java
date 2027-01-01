package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Phase;

/** Carries decisions from the backup to the main bank. It remembers nothing, and sometimes does its work twice. */
final class MergeProcess {

    final Node node;
    private final World world;

    MergeProcess(World world, Node node) {
        this.world = world;
        this.node = node;
    }

    void start() {
        world.every(
                400,
                node,
                () -> world.read(node, value -> {
                    Phase phase = value.record().phase();
                    if (phase == Phase.BACKUP || phase == Phase.TO_MAIN) {
                        round();
                    }
                }));
    }

    private void round() {
        MainProcess main = world.main();
        BackupProcess backup = world.backup();
        world.send(
                node,
                main.node,
                "numbers",
                () -> main.mergedUpTo(
                        node,
                        numbers -> world.send(
                                node,
                                backup.node,
                                "decisions",
                                () -> backup.decisionsAfter(numbers, node, decisions -> {
                                    world.send(node, main.node, "merge", () -> main.merge(decisions));
                                    if (world.dice.chance(.2)) {
                                        world.send(node, main.node, "merge", () -> main.merge(decisions));
                                    }
                                }))));
    }
}
