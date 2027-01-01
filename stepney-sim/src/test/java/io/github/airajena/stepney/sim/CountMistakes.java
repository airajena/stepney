package io.github.airajena.stepney.sim;

import java.util.stream.LongStream;

/** Prints how many of 1,000 random runs notice each planted mistake, for the table in the test plan. */
public final class CountMistakes {

    private CountMistakes() {}

    public static void main(String[] args) {
        for (Mistake mistake : Mistake.values()) {
            long caught = LongStream.range(0, 1_000)
                    .parallel()
                    .filter(seed -> mistake.isCaughtBy(World.run(Scenario.random(seed), mistake, seed, null, null)))
                    .count();
            System.out.printf("%-32s %s %,6d%n", mistake, mistake.breaks, caught);
        }
    }
}
