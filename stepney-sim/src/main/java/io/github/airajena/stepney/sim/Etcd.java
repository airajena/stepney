package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.SharedRecord;

/** The record with its revision. Reads never return an old value, and a write needs the revision that was read. */
final class Etcd {

    record Versioned(SharedRecord record, long revision) {}

    private Versioned now;
    private Bank lastActive = Bank.MAIN;

    Etcd(SharedRecord first) {
        now = new Versioned(first, 1);
    }

    Versioned read() {
        return now;
    }

    boolean write(SharedRecord next, long ifRevision) {
        if (now.revision() != ifRevision) {
            return false;
        }
        now = new Versioned(next, ifRevision + 1);
        lastActive = next.activeBank().orElse(lastActive);
        return true;
    }

    Bank lastActive() {
        return lastActive;
    }
}
