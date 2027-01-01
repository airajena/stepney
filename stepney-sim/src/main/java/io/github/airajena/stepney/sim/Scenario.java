package io.github.airajena.stepney.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything that happens to the system from outside, decided before the run.
 *
 * <p>Names of processes: {@code router1}, {@code referee1}, {@code main1}, {@code backup1}, each also with a 2, and
 * {@code merge}, {@code etcd} and {@code network}. A name without a number means both copies.
 *
 * @param balances opening balances in paise
 * @param crashes the process loses its memory and starts again at the end
 * @param freezes the process does nothing and does not notice
 * @param returns from when a person wants to go back to the main bank
 * @param takeovers when a person switches to the backup, although nothing is wrong
 * @param end until here things go wrong, and afterwards everything heals
 */
record Scenario(
        long ceiling,
        Map<String, Long> balances,
        List<Payment> payments,
        List<Freeze> accountFreezes,
        List<CeilingChange> ceilingChanges,
        Map<String, List<Span>> crashes,
        Map<String, List<Span>> freezes,
        List<Cut> cuts,
        List<Long> returns,
        List<Long> takeovers,
        long end) {

    /** One payment of a customer. After so many tries, the network gives up. */
    record Payment(String id, String account, long amount, long at, int tries) {}

    record Freeze(String account, long at) {}

    record CeilingChange(long ceiling, long at) {}

    /** No message gets through between these two. */
    record Cut(String a, String b, Span span) {

        boolean blocks(String from, String to, long time) {
            return span.contains(time) && (touches(from, to) || touches(to, from));
        }

        private boolean touches(String x, String y) {
            return x.startsWith(a) && y.startsWith(b);
        }
    }

    long largestCeiling() {
        return Math.max(
                ceiling,
                ceilingChanges.stream().mapToLong(CeilingChange::ceiling).max().orElse(0));
    }

    /**
     * Two outages with many smaller faults around them. Every second seed is a hard one: the link between the banks
     * breaks at the worst moment, and somebody who knows about it empties an account before and after the crash.
     */
    static Scenario random(long seed) {
        Dice dice = new Dice(seed ^ 0x5CE7A710L);
        boolean hard = seed % 2 == 1;
        Map<String, List<Span>> crashes = new TreeMap<>();
        Map<String, List<Span>> freezes = new TreeMap<>();
        List<Cut> cuts = new ArrayList<>();
        List<Long> returns = new ArrayList<>();
        List<Long> takeovers = new ArrayList<>();
        List<Payment> payments = new ArrayList<>();
        Map<String, Long> balances = new TreeMap<>();

        long t = 0;
        for (int outage = 0; outage < 2; outage++) {
            long start = t + (hard ? dice.between(2_000, 9_000) : dice.between(9_000, 15_000));
            long back = start + dice.between(9_000, 30_000);
            switch (dice.pick("crash", "crash", "freeze", "cut", "no etcd", "by hand")) {
                case "crash" -> add(crashes, "main", new Span(start, back));
                case "freeze" -> add(freezes, "main", new Span(start, start + dice.between(2_000, 14_000)));
                case "cut" -> cuts.add(new Cut("router", "main", new Span(start, back)));
                case "no etcd" -> cuts.add(new Cut("main", "etcd", new Span(start, back)));
                default -> takeovers.add(start);
            }
            if (hard) {
                balances.put("rich" + outage, 100 * dice.pick(2_000L, 4_000L));
                breakLinkBetweenBanks(dice, start, cuts);
                String account = "rich" + outage;
                rush(dice, account, start - 2_000, start, payments);
                rush(dice, account, start + 8_000, back + 5_000, payments);
            }
            t = Math.max(back, start + 12_000) + dice.between(500, 8_000);
            returns.add(t);
            t += dice.chance(.5) ? 10_000 : 3_000;
        }
        long end = t;

        for (String kind : List.of("router", "referee", "main", "backup")) {
            for (int copy = 1; copy <= 2; copy++) {
                int count = hard && kind.equals("main") ? 12 : 4;
                for (int i = 0; i < count; i++) {
                    long from = dice.between(0, end);
                    add(freezes, kind + copy, new Span(from, Math.min(end, from + dice.between(100, 7_000))));
                }
                if (dice.chance(.4)) {
                    long from = dice.between(0, end);
                    add(crashes, kind + copy, new Span(from, Math.min(end, from + dice.between(500, 15_000))));
                }
            }
        }
        for (int i = 0; i < 3; i++) {
            cuts.add(new Cut("main", "backup", span(dice, end, 15_000)));
        }
        cuts.add(new Cut(
                dice.pick("router", "referee", "main1", "backup2", "merge"),
                dice.pick("main2", "backup", "etcd", "router1"),
                span(dice, end, 10_000)));
        cuts.add(new Cut("", "etcd", span(dice, end, dice.chance(.2) ? 8_000 : 1_500)));

        for (int i = 0; i < 6; i++) {
            balances.put(
                    "a" + i,
                    100
                            * (hard
                                    ? dice.pick(600L, 1_000L, 1_500L, 4_000L)
                                    : dice.pick(0L, 300L, 1_000L, 4_000L, 20_000L)));
        }
        int count = dice.pick(150, 250, 250, 900);
        for (int i = 0; i < count; i++) {
            long amount = 100 * dice.pick(50L, 100L, 200L, 400L);
            payments.add(new Payment(
                    "p" + i, "a" + dice.between(0, 5), amount, dice.between(1_000, end), dice.pick(2, 3, 6)));
        }
        List<Freeze> accountFreezes = new ArrayList<>();
        if (dice.chance(.3)) {
            accountFreezes.add(new Freeze("a" + dice.between(0, 5), dice.between(1_000, end)));
        }
        List<CeilingChange> ceilingChanges = new ArrayList<>();
        if (dice.chance(.3)) {
            ceilingChanges.add(new CeilingChange(100 * dice.pick(200L, 500L, 1_000L), dice.between(1_000, end)));
        }
        return new Scenario(
                100 * dice.pick(200L, 500L, 1_000L),
                balances,
                payments,
                accountFreezes,
                ceilingChanges,
                crashes,
                freezes,
                cuts,
                returns,
                takeovers,
                end);
    }

    private static void breakLinkBetweenBanks(Dice dice, long crash, List<Cut> cuts) {
        switch (dice.pick("just before", "flicker", "for long", "not")) {
            case "just before" -> cuts.add(linkCut(crash - dice.between(100, 1_800), crash + 3_000));
            case "flicker" -> {
                long breaksAgain = crash - dice.between(50, 1_500);
                long works = breaksAgain - dice.between(600, 2_500);
                cuts.add(linkCut(crash - 9_000, works));
                cuts.add(linkCut(breaksAgain, crash + 3_000));
                // One copy does not hear in time that it must hold answers again.
                cuts.add(new Cut("main1", "etcd", new Span(works, crash)));
            }
            case "for long" -> cuts.add(linkCut(crash - dice.between(1_500, 6_000), crash + 90_000));
            default -> {}
        }
    }

    private static Cut linkCut(long from, long to) {
        return new Cut("main", "backup", new Span(from, to));
    }

    private static void rush(Dice dice, String account, long from, long to, List<Payment> payments) {
        for (int i = 0; i < 12; i++) {
            long at = Math.max(1_000, dice.between(from, to));
            payments.add(new Payment("r" + payments.size(), account, 100 * dice.pick(200L, 400L, 800L), at, 3));
        }
    }

    private static Span span(Dice dice, long end, long longest) {
        long from = dice.between(0, end);
        return new Span(from, Math.min(end, from + dice.between(300, longest)));
    }

    private static void add(Map<String, List<Span>> spans, String name, Span span) {
        spans.computeIfAbsent(name, _ -> new ArrayList<>()).add(span);
    }
}
