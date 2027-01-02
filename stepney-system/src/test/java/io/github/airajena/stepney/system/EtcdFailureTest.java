package io.github.airajena.stepney.system;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.airajena.stepney.permit.NeedsDocker;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.sim.live.Heard;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

/** What happens to payments when the referee or etcd fails (NFR-7). */
@NeedsDocker
class EtcdFailureTest {

    @Test
    void oneNodeOrBothRefereesMayFailButNotTwoNodes() throws Exception {
        try (RunningSystem system = new RunningSystem(100);
                PermissionKeeper keeper = new PermissionKeeper(system.store)) {
            Thread.sleep(2_000);

            long start = system.network.now();
            int leader = system.etcd.leader();
            system.etcd.freeze(leader);
            Duration shortest = shortestPermission(keeper, 8_000);
            long frozenLeader = longestSilence(system, start);
            system.etcd.wakeUp(leader);
            Thread.sleep(3_000);

            start = system.network.now();
            system.referees.forEach(ConfigurableApplicationContext::close);
            Thread.sleep(4_000);
            long noReferee = longestSilence(system, start);

            start = system.network.now();
            int dead = system.etcd.leader();
            system.etcd.kill(dead);
            shortest = min(shortest, shortestPermission(keeper, 8_000));
            long deadLeader = longestSilence(system, start);

            // The second of three nodes. Now nobody can be sure of anything, so both banks must stop.
            int second = (dead + 1) % 3;
            long lost = system.network.now();
            system.etcd.freeze(second);
            Thread.sleep(6_000);
            long stopped = last(system).at();
            system.etcd.wakeUp(second);
            long back = system.network.now();
            Thread.sleep(6_000);
            long goesOn = system.network.heard().stream()
                    .mapToLong(Heard::at)
                    .filter(at -> at > back)
                    .findFirst()
                    .orElseThrow();

            System.out.printf(
                    "Longest silence: leader frozen %d ms, leader killed %d ms, no referee %d ms.%n"
                            + "The shortest permission during this was %d ms of 3,000.%n"
                            + "Two nodes gone: last answer after %d ms, first one %d ms after a node was back.%n",
                    frozenLeader, deadLeader, noReferee, shortest.toMillis(), stopped - lost, goesOn - back);
            assertThat(List.of(frozenLeader, deadLeader, noReferee)).allMatch(ms -> ms <= 1_000);
            assertThat(stopped - lost).isBetween(1_000L, 3_200L);
            assertThat(goesOn - back).isLessThan(5_000);
        }
    }

    private static Duration shortestPermission(PermissionKeeper keeper, long millis) throws InterruptedException {
        Duration shortest = keeper.left();
        for (long end = System.nanoTime() + millis * 1_000_000; System.nanoTime() - end < 0; Thread.sleep(5)) {
            shortest = min(shortest, keeper.left());
        }
        return shortest;
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) < 0 ? a : b;
    }

    private static long longestSilence(RunningSystem system, long from) {
        long before = from;
        long longest = 0;
        for (Heard h : system.network.heard()) {
            if (h.at() > from) {
                longest = Math.max(longest, h.at() - before);
                before = h.at();
            }
        }
        return Math.max(longest, system.network.now() - before);
    }

    private static Heard last(RunningSystem system) {
        return system.network.heard().getLast();
    }
}
