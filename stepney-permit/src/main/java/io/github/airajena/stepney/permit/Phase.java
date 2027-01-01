package io.github.airajena.stepney.permit;

/** Which bank is active, or in which direction a switch is going. */
public enum Phase {
    MAIN,
    TO_BACKUP,
    BACKUP,
    TO_MAIN
}
