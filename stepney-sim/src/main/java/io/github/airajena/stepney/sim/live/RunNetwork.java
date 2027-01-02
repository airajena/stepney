package io.github.airajena.stepney.sim.live;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Sends payments to running routers and prints once a second what the shops hear. */
public final class RunNetwork {

    private RunNetwork() {}

    /**
     * Runs until it is stopped.
     *
     * @param args the routers with commas in between, and payments per second
     */
    public static void main(String[] args) throws InterruptedException {
        if (args.length != 2) {
            System.err.println("Use <router>,<router> <payments per second>, for example 127.0.0.1:7001 50");
            System.exit(2);
        }
        try (PaymentNetwork network =
                new PaymentNetwork(List.of(args[0].split(",", -1)), Double.parseDouble(args[1]), System.nanoTime())) {
            int before = 0;
            while (true) {
                Thread.sleep(1_000);
                List<Heard> heard = network.heard();
                Map<String, Long> byBank = heard.stream()
                        .skip(before)
                        .collect(Collectors.groupingBy(h -> h.bank() + " in term " + h.term(), Collectors.counting()));
                before = heard.size();
                System.out.printf(
                        "%5d s  heard %s, %d open, %d ignored%n",
                        network.now() / 1_000,
                        byBank,
                        network.open(),
                        network.ignored().size());
            }
        }
    }
}
