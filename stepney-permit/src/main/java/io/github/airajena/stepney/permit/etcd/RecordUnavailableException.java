package io.github.airajena.stepney.permit.etcd;

import org.jspecify.annotations.Nullable;

/** The record could not be read or written, does not exist, or makes no sense. Nobody may answer because of it. */
public final class RecordUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    RecordUnavailableException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
