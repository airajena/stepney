package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;
import org.jspecify.annotations.Nullable;

/**
 * What the main bank answered, as far as the backup was told.
 *
 * @param refusal empty for a yes
 */
public record KnownAnswer(
        String account, Money amount, @Nullable Reason refusal) {}
