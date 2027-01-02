package io.github.airajena.stepney.system;

import io.github.airajena.stepney.contract.CancelAnswer;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * A copy of a bank that approves everything, as long as it has permission. It can freeze at the worst place: after it
 * has checked its permission and before it answers.
 */
final class DummyBank extends PaymentsGrpc.PaymentsImplBase implements AutoCloseable {

    private final Bank bank;
    private final RecordStore store;
    private final PermissionKeeper permissions;
    private final RunningServer server;
    private final Object ice = new Object();
    private boolean frozen;

    DummyBank(Bank bank, List<String> etcd) throws IOException {
        this.bank = bank;
        store = new RecordStore(etcd);
        permissions = new PermissionKeeper(store);
        server = RunningServer.start("127.0.0.1", 0, this);
    }

    String address() {
        return "127.0.0.1:" + server.port();
    }

    void freeze() {
        synchronized (ice) {
            frozen = true;
        }
    }

    void wakeUp() {
        synchronized (ice) {
            frozen = false;
            ice.notifyAll();
        }
    }

    @Override
    public void pay(PayRequest request, StreamObserver<PayAnswer> reply) {
        ifActive(
                reply,
                record -> reply.onNext(PayAnswer.newBuilder()
                        .setApproved(true)
                        .setBank(
                                bank == Bank.MAIN
                                        ? io.github.airajena.stepney.contract.Bank.MAIN_BANK
                                        : io.github.airajena.stepney.contract.Bank.BACKUP_BANK)
                        .setTerm(record.term())
                        .build()));
    }

    @Override
    public void cancel(CancelRequest request, StreamObserver<CancelAnswer> reply) {
        ifActive(reply, _ -> reply.onNext(CancelAnswer.getDefaultInstance()));
    }

    private void ifActive(StreamObserver<?> reply, Consumer<SharedRecord> answer) {
        Optional<SharedRecord> record =
                permissions.record().filter(r -> r.activeBank().orElse(null) == bank);
        // The check is done. Whatever happens from here on, this copy believes that it may answer.
        waitWhileFrozen();
        if (record.isEmpty()) {
            reply.onError(Status.FAILED_PRECONDITION.asRuntimeException());
            return;
        }
        answer.accept(record.get());
        reply.onCompleted();
    }

    private void waitWhileFrozen() {
        synchronized (ice) {
            while (frozen) {
                try {
                    ice.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        wakeUp();
        server.close();
        permissions.close();
        store.close();
    }
}
