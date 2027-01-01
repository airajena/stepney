package io.github.airajena.stepney.sim;

/** From one moment to another, in milliseconds since the start of the run. The end is not included. */
record Span(long from, long to) {

    boolean contains(long time) {
        return from <= time && time < to;
    }
}
