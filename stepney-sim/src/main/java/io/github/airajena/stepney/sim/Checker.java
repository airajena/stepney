package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.sim.AnswerKey.Heard;
import io.github.airajena.stepney.sim.AnswerKey.Word;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Compares the main bank's books with the answer key. It knows none of the rules of the banks. */
final class Checker {

    private Checker() {}

    /**
     * Every broken guarantee, one line each.
     *
     * @param finalBalances as the main bank shows them at the end
     */
    static List<String> check(
            Scenario scenario, AnswerKey key, List<MainDatabase.Entry> ledger, Map<String, Long> finalBalances) {
        List<String> broken = new ArrayList<>();
        Map<String, Long> promised = new HashMap<>();
        Set<String> approvedByBackup = new HashSet<>();
        for (Heard h : key.heard()) {
            if (h.by() != h.active()) {
                broken.add("G1 " + h.by() + " was heard for " + h.payment() + " while " + h.active() + " was open");
            }
            if (h.word() == Word.YES) {
                if (h.by() == Bank.BACKUP) {
                    approvedByBackup.add(h.payment());
                }
                long sum = promised.merge(h.account(), h.amount(), Long::sum);
                long most = Objects.requireNonNull(scenario.balances().get(h.account())) + scenario.largestCeiling();
                if (sum > most) {
                    broken.add("G2 shops were promised " + sum + " from " + h.account() + ", at most " + most);
                }
            }
        }

        Map<String, Long> taken = new HashMap<>();
        Map<String, Long> balances = new HashMap<>(scenario.balances());
        for (MainDatabase.Entry entry : ledger) {
            taken.merge(entry.payment(), entry.taken(), Long::sum);
            balances.merge(entry.account(), -entry.taken(), Long::sum);
        }
        for (Scenario.Payment p : scenario.payments()) {
            long inTheBooks = taken.getOrDefault(p.id(), 0L);
            long expected = key.lastWords().get(p.id()) == Word.YES ? p.amount() : 0;
            if (inTheBooks != expected) {
                boolean lost = inTheBooks == 0 && approvedByBackup.contains(p.id());
                String rule = lost ? "G3" : inTheBooks > p.amount() ? "G4" : "G5";
                broken.add(rule + " " + p.id() + ": the last word was "
                        + key.lastWords().get(p.id()) + ", but the books took " + inTheBooks + " of " + p.amount());
            }
        }
        if (!finalBalances.equals(balances)) {
            broken.add("G4 the balances " + finalBalances + " do not match the ledger " + balances);
        }
        return broken;
    }
}
