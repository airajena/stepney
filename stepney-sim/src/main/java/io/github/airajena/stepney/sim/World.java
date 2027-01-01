package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** One run: all processes, all messages and the faults between them, in the order of a simulated clock. */
final class World {

    /** What one run ended with. */
    record Result(List<String> broken, Map<String, Integer> counts) {}

    /** How long messages take. Tests write their own to build one exact sequence. */
    interface Delays {
        long of(String from, String to, String what);
    }

    private static final int ANY_LIFE = -1;

    /** After everything has healed, the system must come to rest within this time. */
    private static final long PATIENCE = 180_000;

    /** Longer than the slowest message, so that nothing is on its way when the books are compared. */
    private static final long SETTLE = 40_000;

    private record Event(long time, long order, Node node, int life, Runnable action) {}

    final Scenario scenario;
    final Conduct conduct;
    final Dice dice;
    final Etcd etcd;
    final MainDatabase mainDatabase;
    final BackupDatabase backupDatabase;
    final AnswerKey key = new AnswerKey();

    private final Delays delays;
    private final @Nullable Consumer<String> log;
    private final Map<String, Node> nodes = new TreeMap<>();
    private final PriorityQueue<Event> events = new PriorityQueue<>(
            (a, b) -> a.time != b.time ? Long.compare(a.time, b.time) : Long.compare(a.order, b.order));
    private final Map<String, Integer> counts = new TreeMap<>();
    private final List<RouterProcess> routers = new ArrayList<>();
    private final List<RefereeProcess> referees = new ArrayList<>();
    private final List<MainProcess> mains = new ArrayList<>();
    private final List<BackupProcess> backups = new ArrayList<>();
    private final Network network;
    private final MergeProcess merge;
    private long now;
    private long order;
    private long term = 1;

    private World(
            Scenario scenario, Conduct conduct, long seed, @Nullable Delays delays, @Nullable Consumer<String> log) {
        this.scenario = scenario;
        this.conduct = conduct;
        this.log = log;
        dice = new Dice(seed);
        this.delays = delays != null ? delays : (_, to, _) -> usualDelay(to);
        etcd = new Etcd(new SharedRecord(Phase.MAIN, 1, Cover.COVERED, Money.ofPaise(scenario.ceiling())));
        mainDatabase = new MainDatabase(conduct, scenario.balances());
        backupDatabase = new BackupDatabase(conduct, scenario.balances());
        for (String copy : List.of("1", "2")) {
            routers.add(new RouterProcess(this, node("router" + copy)));
            referees.add(new RefereeProcess(this, node("referee" + copy)));
            mains.add(new MainProcess(this, node("main" + copy)));
            backups.add(new BackupProcess(this, node("backup" + copy)));
        }
        merge = new MergeProcess(this, node("merge"));
        node("etcd");
        network = new Network(this, node("network"));
    }

    static Result run(long seed) {
        return run(Scenario.random(seed), Conduct.REAL, seed, null, null);
    }

    static Result run(
            Scenario scenario, Conduct conduct, long seed, @Nullable Delays delays, @Nullable Consumer<String> log) {
        return new World(scenario, conduct, seed, delays, log).run();
    }

    private Result run() {
        Map<Node, Runnable> starts = new LinkedHashMap<>();
        routers.forEach(p -> starts.put(p.node, p::start));
        referees.forEach(p -> starts.put(p.node, p::start));
        mains.forEach(p -> starts.put(p.node, p::start));
        backups.forEach(p -> starts.put(p.node, p::start));
        starts.put(merge.node, merge::start);
        starts.forEach((node, start) -> {
            String name = node.name;
            at(0, node, start);
            for (Span crash : spans(scenario.crashes(), name)) {
                outside(crash.from(), () -> {
                    log(name + " crashes");
                    node.crash();
                });
                outside(crash.to(), () -> {
                    // Two crashes can overlap. The process comes back after the longer one.
                    if (!node.isUp() && spans(scenario.crashes(), name).stream().noneMatch(s -> s.contains(now))) {
                        log(name + " starts again");
                        node.restart();
                        at(now, node, start);
                    }
                });
            }
            spans(scenario.freezes(), name)
                    .forEach(f -> outside(f.from(), () -> log(name + " freezes until " + f.to())));
        });
        scenario.cuts()
                .forEach(c -> outside(
                        c.span().from(),
                        () -> log("no link between " + c.a() + " and " + c.b() + " until "
                                + c.span().to())));
        network.start();

        long restSince = -1;
        long check = scenario.end();
        while (!events.isEmpty()) {
            Event event = events.remove();
            now = event.time;
            if (now >= check) {
                check = now + 500;
                boolean rest = network.isDone() && etcd.read().record().phase() == Phase.MAIN;
                restSince = rest ? (restSince < 0 ? now : restSince) : -1;
                if (rest && now - restSince > SETTLE) {
                    return new Result(check(), counts);
                }
                if (now > scenario.end() + PATIENCE) {
                    return new Result(List.of("did not come to rest"), counts);
                }
            }
            if (!event.node.isUp() || (event.life != ANY_LIFE && event.life != event.node.life())) {
                continue;
            }
            long wakesUp = event.node.frozenUntil(now);
            if (wakesUp > now) {
                events.add(new Event(wakesUp, ++order, event.node, event.life, event.action));
                continue;
            }
            event.action.run();
        }
        return new Result(List.of("nothing left to do"), counts);
    }

    private List<String> check() {
        Map<String, Long> balances = new HashMap<>();
        scenario.balances()
                .keySet()
                .forEach(a -> balances.put(a, mainDatabase.account(a).balance().paise()));
        for (Long balance : balances.values()) {
            count(balance < 0 ? "accounts overspent" : "accounts not overspent");
        }
        mainDatabase.cases().forEach((kind, n) -> counts.merge("case " + kind, n, Integer::sum));
        return Checker.check(scenario, key, mainDatabase.ledger(), balances);
    }

    // --- Time

    long now() {
        return now;
    }

    void at(long time, Node node, Runnable action) {
        events.add(new Event(Math.max(time, now), ++order, node, node.life(), action));
    }

    void after(long delay, Node node, Runnable action) {
        at(now + delay, node, action);
    }

    /** Repeats until the process crashes. */
    void every(long period, Node node, Runnable action) {
        action.run();
        after(period, node, () -> every(period, node, action));
    }

    /** Something that no process does, and that no freeze can hold up. */
    private void outside(long time, Runnable action) {
        at(time, node("network"), action);
    }

    // --- Messages

    /** Sends a request that may be late, or never arrive. Whatever runs there by then gets it. */
    void send(Node from, Node to, String what, Runnable onArrival) {
        deliver(from, to, what, ANY_LIFE, onArrival);
    }

    /** Sends a reply. If the process that waits for it crashes, nobody gets it. */
    void reply(Node from, Node to, String what, Runnable onArrival) {
        deliver(from, to, what, to.life(), onArrival);
    }

    private void deliver(Node from, Node to, String what, int life, Runnable onArrival) {
        for (Scenario.Cut cut : scenario.cuts()) {
            if (cut.blocks(from.name, to.name, now)) {
                return;
            }
        }
        if (!dice.chance(.003)) {
            long arrival = now + delays.of(from.name, to.name, what);
            events.add(new Event(arrival, ++order, to, life, onArrival));
        }
    }

    void read(Node node, Consumer<Etcd.Versioned> then) {
        Node store = node("etcd");
        send(node, store, "read", () -> {
            Etcd.Versioned value = etcd.read();
            reply(store, node, "record", () -> then.accept(value));
        });
    }

    void write(Node node, SharedRecord next, long ifRevision) {
        send(node, node("etcd"), "write", () -> {
            if (etcd.write(next, ifRevision)) {
                log("record: " + next.phase() + " " + next.term() + " " + next.cover() + " " + next.ceiling());
                if (next.phase() == Phase.BACKUP) {
                    count("backup opened " + next.cover());
                }
                if (next.phase() == Phase.MAIN && next.cover() == Cover.COVERED) {
                    count("covered again");
                }
                if (next.phase() == Phase.MAIN && next.cover() == Cover.UNCOVERED && next.term() > term) {
                    conduct.mainOpened(backupDatabase);
                }
                term = next.term();
            }
        });
    }

    private long usualDelay(String to) {
        return to.equals("etcd") || dice.chance(.5) ? dice.between(1, 40) : dice.messageDelay();
    }

    // --- Who is where

    RouterProcess router() {
        return dice.pick(routers.get(0), routers.get(1));
    }

    List<RouterProcess> bothRouters() {
        return routers;
    }

    RefereeProcess referee() {
        return dice.pick(referees.get(0), referees.get(1));
    }

    MainProcess main() {
        return dice.pick(mains.get(0), mains.get(1));
    }

    BackupProcess backup() {
        return dice.pick(backups.get(0), backups.get(1));
    }

    Node outsideNode() {
        return node("network");
    }

    private Node node(String name) {
        Node node = nodes.get(name);
        if (node == null) {
            // Timers start anywhere, also just before they wrap around, and run up to two percent wrong.
            long timerStart =
                    dice.chance(.2) ? Long.MAX_VALUE - dice.between(0, 60_000_000_000L) : dice.between(0, 1L << 60);
            node = new Node(name, spans(scenario.freezes(), name), dice.uniform(.98, 1.02), timerStart);
            nodes.put(name, node);
        }
        return node;
    }

    /** What was planned for this copy, and for both copies. */
    private static List<Span> spans(Map<String, List<Span>> all, String name) {
        List<Span> spans = new ArrayList<>(all.getOrDefault(name, List.of()));
        spans.addAll(all.getOrDefault(name.replaceAll("\\d", ""), List.of()).stream()
                .filter(_ -> name.matches(".*\\d"))
                .toList());
        return spans;
    }

    // --- For people

    void count(String what) {
        counts.merge(what, 1, Integer::sum);
    }

    void log(String what) {
        if (log != null) {
            log.accept("%8.3f s  %s".formatted(now / 1000.0, what));
        }
    }
}
