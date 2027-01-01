package io.github.airajena.stepney.sim;

import java.util.SplittableRandom;

/** Repeatable chance: the same seed gives the same throws. */
final class Dice {

    private final SplittableRandom random;

    Dice(long seed) {
        random = new SplittableRandom(seed);
    }

    /** Both ends are possible. */
    long between(long from, long to) {
        return random.nextLong(from, to + 1);
    }

    boolean chance(double probability) {
        return random.nextDouble() < probability;
    }

    @SafeVarargs
    final <T> T pick(T... options) {
        return options[random.nextInt(options.length)];
    }

    double uniform(double from, double to) {
        return random.nextDouble(from, to);
    }

    double exponential(double mean) {
        return random.nextExponential() * mean;
    }

    double logNormal(double median, double sigma) {
        return median * Math.exp(random.nextGaussian() * sigma);
    }

    /** From milliseconds to 15 seconds. The slow ones matter most. */
    long messageDelay() {
        double x = random.nextDouble();
        if (x < .96) {
            return pick(5L, 20L, 50L, 200L);
        }
        return x < .985 ? between(500, 3_500) : between(3_500, 15_000);
    }
}
