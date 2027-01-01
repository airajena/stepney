package io.github.airajena.stepney.sim;

import java.util.List;

/** One process, as the simulation sees it: whether it runs, and what its own timer says. */
final class Node {

    final String name;
    private final List<Span> freezes;
    private final double speed;
    private final long timerStart;
    private boolean up = true;
    private int life;

    /**
     * Creates a running process.
     *
     * @param speed of its timer. 1.02 means two percent too fast (assumption A2).
     */
    Node(String name, List<Span> freezes, double speed, long timerStart) {
        this.name = name;
        this.freezes = freezes;
        this.speed = speed;
        this.timerStart = timerStart;
    }

    /** What {@link System#nanoTime()} would say in this process. */
    long nanos(long now) {
        return timerStart + (long) (now * 1_000_000 * speed);
    }

    long frozenUntil(long now) {
        long until = now;
        for (Span freeze : freezes) {
            if (freeze.contains(until)) {
                until = freeze.to();
            }
        }
        return until;
    }

    boolean isUp() {
        return up;
    }

    /** Goes up with each crash. What was planned in an earlier life never happens. */
    int life() {
        return life;
    }

    void crash() {
        up = false;
        life++;
    }

    void restart() {
        up = true;
    }
}
