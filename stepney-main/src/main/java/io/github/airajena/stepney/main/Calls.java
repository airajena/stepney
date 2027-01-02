package io.github.airajena.stepney.main;

import io.github.airajena.stepney.main.rules.ContradictionException;
import io.grpc.Context;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

/** What all calls from outside have in common. */
final class Calls {

    private static final Logger LOG = LoggerFactory.getLogger(Calls.class);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.:-]{1,64}");

    private Calls() {}

    /** Sends the result, or an error. An error is never a "no": the caller only knows that it has no answer. */
    static <A> void answer(StreamObserver<A> reply, Supplier<A> work) {
        // Without this, answering a caller that has hung up would throw.
        ((ServerCallStreamObserver<A>) reply).setOnCancelHandler(() -> {});
        if (Context.current().isCancelled()) {
            // It waited for a thread until its time was over. Work for nobody would only make the queue longer.
            return;
        }
        A answer;
        try {
            answer = work.get();
        } catch (StatusRuntimeException e) {
            reply.onError(e);
            return;
        } catch (ContradictionException e) {
            reply.onError(error(Status.INVALID_ARGUMENT, "this payment ID was used for another account or amount"));
            return;
        } catch (DataAccessException | TransactionException e) {
            LOG.warn("The database did not do its work, so there is no answer", e);
            reply.onError(error(Status.UNAVAILABLE, "the database does not answer"));
            return;
        } catch (RuntimeException e) {
            LOG.error("A call failed", e);
            reply.onError(error(Status.INTERNAL, "unexpected error"));
            return;
        }
        reply.onNext(answer);
        reply.onCompleted();
    }

    static String requireId(String id, String what) {
        require(ID.matcher(id).matches(), what + " must have 1 to 64 letters, digits, or any of _ . : -");
        return id;
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw error(Status.INVALID_ARGUMENT, message);
        }
    }

    static StatusRuntimeException error(Status status, String why) {
        return status.withDescription(why).asRuntimeException();
    }
}
