package io.github.airajena.stepney.referee.rules;

/**
 * What the routers saw of the main bank in half a second, added up.
 *
 * @param tries payments that were sent to the main bank
 * @param answered how many of them got a yes or a no within a second
 * @param testCallAnswered whether the test call of at least one router got a reply within a second
 */
public record Slot(int tries, int answered, boolean testCallAnswered) {

    public Slot {
        if (answered < 0 || answered > tries) {
            throw new IllegalArgumentException(answered + " answers to " + tries + " tries");
        }
    }

    boolean mostTriesUnanswered() {
        return 2 * answered < tries;
    }
}
