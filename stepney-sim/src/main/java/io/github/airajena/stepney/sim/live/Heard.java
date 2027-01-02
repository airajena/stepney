package io.github.airajena.stepney.sim.live;

import io.github.airajena.stepney.contract.Bank;

/**
 * An answer that a shop listened to.
 *
 * @param at milliseconds since the network started
 */
public record Heard(long at, String payment, int tryNumber, Bank bank, long term, boolean approved) {}
