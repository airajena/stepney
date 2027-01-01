package io.github.airajena.stepney.main.rules;

/** What to save, in one transaction. If the account has a new version, an update for the backup belongs to it. */
public record Outcome(Account account, Payment payment) {}
