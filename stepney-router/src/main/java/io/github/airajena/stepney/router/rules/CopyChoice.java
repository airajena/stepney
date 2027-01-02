package io.github.airajena.stepney.router.rules;

import java.util.List;

/** Which copy of a bank gets the next try. A try goes to one copy, once, also if that fails (FR-5). */
public final class CopyChoice {

    private CopyChoice() {}

    /**
     * Takes turns, and leaves out copies without a connection.
     *
     * @param turn a number that grows with every try. It may overflow.
     * @param connected one entry for each copy
     * @return the number of a copy. If none has a connection, simply the next one, because one may be back.
     */
    public static int next(int turn, List<Boolean> connected) {
        int copies = connected.size();
        int first = Math.floorMod(turn, copies);
        for (int i = 0; i < copies; i++) {
            int copy = (first + i) % copies;
            if (connected.get(copy)) {
                return copy;
            }
        }
        return first;
    }
}
