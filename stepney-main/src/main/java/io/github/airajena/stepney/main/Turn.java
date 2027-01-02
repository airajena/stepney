package io.github.airajena.stepney.main;

import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.PaymentRules;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.Optional;

/** Whether it is the main bank's turn: asked once before it decides, and once more before the answer leaves. */
final class Turn {

    private final PermissionKeeper permissions;

    Turn(PermissionKeeper permissions) {
        this.permissions = permissions;
    }

    /** The record, if this copy may answer now (FR-11). */
    SharedRecord require() {
        return permissions
                .record()
                .filter(r -> r.activeBank().orElse(null) == Bank.MAIN)
                .orElseThrow(() -> error(
                        Status.FAILED_PRECONDITION, "the main bank may not answer, or does not know whether it may"));
    }

    /** Fails if the saved answer may not leave. The caller then hears nothing, and tries again. */
    SharedRecord requireLeave(Outcome saved) {
        SharedRecord record = require();
        Optional<Permission> newest = permissions.newest();
        if (newest.isEmpty()
                || !PaymentRules.mayLeave(saved.payment(), saved.account(), newest.get(), System.nanoTime())) {
            throw held();
        }
        return record;
    }

    /** A backup that relies on its copy must know of a freeze before anybody else does (FR-22). */
    void requireFreezeMayLeave() {
        if (require().cover() != Cover.UNCOVERED) {
            throw held();
        }
    }

    /** Until the main bank can push updates (M5), nobody makes sure that the backup will know. */
    private static StatusRuntimeException held() {
        return error(Status.UNAVAILABLE, "saved, but the backup has to store it first");
    }

    private static StatusRuntimeException error(Status status, String why) {
        return status.withDescription(why).asRuntimeException();
    }
}
