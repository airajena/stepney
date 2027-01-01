package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Bank;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What the shops heard, written down by the network itself. The checker believes only this and the ledger. */
final class AnswerKey {

    enum Word {
        YES,
        NO,
        CANCELLED
    }

    /**
     * An answer that a shop listened to.
     *
     * @param active the bank that was open at this moment, or that was open last
     */
    record Heard(long at, String payment, String account, long amount, Bank by, Bank active, Word word) {}

    private final List<Heard> heard = new ArrayList<>();
    private final Map<String, Word> lastWords = new TreeMap<>();

    void hear(Heard answer) {
        heard.add(answer);
        lastWords.put(answer.payment(), answer.word());
    }

    void giveUp(String payment) {
        lastWords.put(payment, Word.CANCELLED);
    }

    List<Heard> heard() {
        return heard;
    }

    Map<String, Word> lastWords() {
        return lastWords;
    }
}
