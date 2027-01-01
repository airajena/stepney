package io.github.airajena.stepney.sim;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

/** Runs the simulation from the command line: {@code --seed 42} shows one run, {@code --seeds 100000} checks many. */
public final class Simulate {

    private Simulate() {}

    public static void main(String[] args) {
        if (args.length == 2 && args[0].equals("--seed")) {
            long seed = Long.parseLong(args[1]);
            World.Result result = World.run(Scenario.random(seed), Conduct.REAL, seed, null, System.out::println);
            System.out.println(result.counts());
            System.out.println(result.broken().isEmpty() ? "All guarantees kept" : "BROKEN: " + result.broken());
        } else if (args.length == 2 && args[0].equals("--seeds")) {
            many(Long.parseLong(args[1]));
        } else {
            System.err.println("Use --seed <number> or --seeds <how many>");
            System.exit(2);
        }
    }

    private static void many(long seeds) {
        long started = System.nanoTime();
        AtomicInteger broken = new AtomicInteger();
        Map<String, Integer> counts = new TreeMap<>();
        LongStream.range(0, seeds).parallel().forEach(seed -> {
            World.Result result = World.run(seed);
            if (!result.broken().isEmpty() && broken.incrementAndGet() <= 10) {
                System.out.println("seed " + seed + ": " + result.broken());
            }
            synchronized (counts) {
                result.counts().forEach((what, count) -> counts.merge(what, count, Integer::sum));
            }
        });
        counts.forEach((what, count) -> System.out.printf("%,15d  %s%n", count, what));
        System.out.printf(
                "%,d runs, %d with a broken guarantee, %d s%n",
                seeds, broken.get(), (System.nanoTime() - started) / 1_000_000_000);
        if (broken.get() > 0) {
            System.exit(1);
        }
    }
}
