package io.github.airajena.stepney.backup.rules;

import org.jspecify.annotations.Nullable;

/**
 * What to save in one transaction, and what to answer.
 *
 * @param payment what is saved for the payment now. Empty if only the main bank has answered it.
 * @param decision the new numbered decision, if there is one
 * @param refusal what the network hears: empty for a yes or for an accepted cancellation
 */
public record Outcome(
        Usage usage,
        @Nullable Payment payment,
        @Nullable Decision decision,
        @Nullable Reason refusal) {}
