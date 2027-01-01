package io.github.airajena.stepney.backup.rules;

import io.github.airajena.stepney.permit.Money;

/**
 * What the main bank last told the backup about an account.
 *
 * @param mergedUpTo the last decision of the backup that is already in the balance
 */
public record View(Money balance, boolean frozen, long version, long mergedUpTo) {}
