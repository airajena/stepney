package io.github.airajena.stepney.permit.etcd;

import io.github.airajena.stepney.permit.SharedRecord;

/**
 * The record as it was read.
 *
 * @param revision of etcd when the record was last changed. No two changes have the same one.
 */
public record Versioned(SharedRecord record, long revision) {}
