package io.github.airajena.stepney.router;

import io.github.airajena.stepney.contract.CancelAnswer;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.grpc.CallOptions;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Passes each call to one copy of the active bank, once, and passes the answer back. It decides nothing and changes
 * nothing. No thread waits for a bank, so a bank that hangs cannot use up the router.
 */
final class PaymentRouting extends PaymentsGrpc.PaymentsImplBase {

    /** For callers without a deadline. Otherwise theirs counts, and gRPC takes it over by itself. */
    private static final long LONGEST_CALL_SECONDS = 60;

    private final PermissionKeeper permissions;
    private final BankCopies mainBank;
    private final BankCopies backupBank;

    PaymentRouting(PermissionKeeper permissions, BankCopies mainBank, BankCopies backupBank) {
        this.permissions = permissions;
        this.mainBank = mainBank;
        this.backupBank = backupBank;
    }

    @Override
    public void pay(PayRequest request, StreamObserver<PayAnswer> reply) {
        passOn(PaymentsGrpc.getPayMethod(), request, reply);
    }

    @Override
    public void cancel(CancelRequest request, StreamObserver<CancelAnswer> reply) {
        passOn(PaymentsGrpc.getCancelMethod(), request, reply);
    }

    private <Q, A> void passOn(MethodDescriptor<Q, A> method, Q request, StreamObserver<A> reply) {
        // Without this, answering a caller that has hung up would throw.
        ((ServerCallStreamObserver<A>) reply).setOnCancelHandler(() -> {});
        Optional<Bank> active = permissions.record().flatMap(SharedRecord::activeBank);
        if (active.isEmpty()) {
            reply.onError(Status.FAILED_PRECONDITION
                    .withDescription("no bank is active, or this router does not know which")
                    .asRuntimeException());
            return;
        }
        BankCopies bank = active.get() == Bank.MAIN ? mainBank : backupBank;
        CallOptions options = CallOptions.DEFAULT.withDeadlineAfter(LONGEST_CALL_SECONDS, TimeUnit.SECONDS);
        ClientCalls.asyncUnaryCall(bank.next().newCall(method, options), request, reply);
    }
}
