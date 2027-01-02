package io.github.airajena.stepney.sim.live;

import java.util.random.RandomGenerator;

/** Who pays, and how much. The values are invented, see {@code docs/09-simulator.md}, section 2. */
final class Customers {

    static final int ACCOUNTS = 20_000;
    private static final int BUSY_ACCOUNTS = 10;

    private final RandomGenerator dice;

    Customers(RandomGenerator dice) {
        this.dice = dice;
    }

    String account() {
        return "acc-" + (dice.nextDouble() < .05 ? dice.nextInt(BUSY_ACCOUNTS) : dice.nextInt(ACCOUNTS));
    }

    /** Median ₹300, one in ten above ₹1,200. */
    long amountPaise() {
        return 100 * Math.max(1, (long) (300 * Math.exp(1.1 * dice.nextGaussian())));
    }
}
