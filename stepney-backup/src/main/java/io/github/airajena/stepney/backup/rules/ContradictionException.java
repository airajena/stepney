package io.github.airajena.stepney.backup.rules;

/** The same payment ID came with another account or amount. Nothing may change (FR-2). */
public final class ContradictionException extends RuntimeException {

    private static final long serialVersionUID = 1;

    ContradictionException(String message) {
        super(message);
    }
}
