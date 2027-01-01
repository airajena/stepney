package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.SharedRecord;

/** How far the backup may go with one account in this outage. */
public record Limit(boolean covered, Money ceiling) {

    public static Limit of(SharedRecord record) {
        return new Limit(record.cover() == Cover.COVERED, record.ceiling());
    }

    /** If the takeover was covered, the known balance is good enough, and there is no other limit (FR-32). */
    boolean allows(Money used) {
        return covered || !used.isAbove(ceiling);
    }
}
