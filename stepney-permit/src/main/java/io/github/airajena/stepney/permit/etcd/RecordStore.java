package io.github.airajena.stepney.permit.etcd;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.protobuf.ByteString;
import io.github.airajena.stepney.contract.etcd.Compare;
import io.github.airajena.stepney.contract.etcd.KVGrpc;
import io.github.airajena.stepney.contract.etcd.KeyValue;
import io.github.airajena.stepney.contract.etcd.PutRequest;
import io.github.airajena.stepney.contract.etcd.RangeRequest;
import io.github.airajena.stepney.contract.etcd.RangeResponse;
import io.github.airajena.stepney.contract.etcd.RequestOp;
import io.github.airajena.stepney.contract.etcd.TxnRequest;
import io.github.airajena.stepney.contract.net.Channels;
import io.github.airajena.stepney.permit.FixedTimes;
import io.github.airajena.stepney.permit.SharedRecord;
import io.grpc.ManagedChannel;
import io.grpc.StatusRuntimeException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;

/** The one record in etcd. Reads are linearizable, so they never return an old value (ADR-004). */
public final class RecordStore implements AutoCloseable {

    /** Long enough for a healthy node, and short enough to ask the next one. */
    private static final long ONE_NODE_MILLIS = 500;

    /** Longer, because a change whose result is not known cannot simply be sent to the next node. */
    private static final long WRITE_MILLIS = 2_000;

    private static final ByteString KEY = ByteString.copyFromUtf8("/stepney/record");
    private static final String HISTORY = "/stepney/history/";

    private final List<ManagedChannel> nodes;
    private final AtomicInteger turn = new AtomicInteger();

    /**
     * Connects to etcd.
     *
     * @param nodes host and port of each node
     */
    public RecordStore(List<String> nodes) {
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("no etcd node is given");
        }
        this.nodes = nodes.stream().map(Channels::open).toList();
    }

    /**
     * Starts one read, at another node each time. Whoever reads regularly does not notice that one node is missing: the
     * next read goes elsewhere. A read that is answered late is still worth something, so it may take as long as it could
     * give permission.
     */
    public CompletableFuture<Versioned> read() {
        ManagedChannel node = node(turn.getAndIncrement());
        CompletableFuture<Versioned> result = new CompletableFuture<>();
        Futures.addCallback(
                KVGrpc.newFutureStub(node)
                        .withDeadlineAfter(FixedTimes.PERMISSION)
                        .range(question()),
                new FutureCallback<RangeResponse>() {
                    @Override
                    public void onSuccess(@Nullable RangeResponse response) {
                        try {
                            result.complete(record(Objects.requireNonNull(response)));
                        } catch (RecordUnavailableException e) {
                            result.completeExceptionally(e);
                        }
                    }

                    @Override
                    public void onFailure(Throwable e) {
                        result.completeExceptionally(new RecordUnavailableException("etcd does not answer", e));
                    }
                },
                MoreExecutors.directExecutor());
        return result;
    }

    /** Reads now, and asks each node once until one answers. */
    public Versioned readNow() {
        StatusRuntimeException last = null;
        for (int i = 0; i < nodes.size(); i++) {
            try {
                return record(KVGrpc.newBlockingStub(node(turn.get()))
                        .withDeadlineAfter(ONE_NODE_MILLIS, TimeUnit.MILLISECONDS)
                        .range(question()));
            } catch (StatusRuntimeException e) {
                last = e;
                turn.getAndIncrement();
            }
        }
        throw new RecordUnavailableException("no etcd node answers", last);
    }

    /**
     * Changes the record, if nobody else has changed it since it was read. The same transaction adds a line to the
     * history.
     *
     * @param ifRevision of the record that the change is based on. 0 if there must not be a record yet.
     * @param reason for people
     * @param by who wanted it, for people
     * @return false if somebody else was faster
     * @throws RecordUnavailableException if the result is not known. Read again to find out.
     */
    public boolean write(SharedRecord next, long ifRevision, String reason, String by) {
        TxnRequest change = TxnRequest.newBuilder()
                .addCompare(Compare.newBuilder()
                        .setResult(Compare.CompareResult.EQUAL)
                        .setTarget(Compare.CompareTarget.MOD)
                        .setKey(KEY)
                        .setModRevision(ifRevision))
                .addSuccess(put(KEY, RecordJson.write(next, reason, by)))
                // Each revision is followed by one change at most, so no line is ever replaced.
                .addSuccess(put(
                        ByteString.copyFromUtf8(HISTORY + "%019d".formatted(ifRevision)),
                        RecordJson.writeHistory(next, reason, by, Instant.now())))
                .build();
        try {
            return KVGrpc.newBlockingStub(node(turn.get()))
                    .withDeadlineAfter(WRITE_MILLIS, TimeUnit.MILLISECONDS)
                    .txn(change)
                    .getSucceeded();
        } catch (StatusRuntimeException e) {
            turn.getAndIncrement();
            throw new RecordUnavailableException("nobody knows whether the change was stored", e);
        }
    }

    @Override
    public void close() {
        nodes.forEach(ManagedChannel::shutdownNow);
    }

    private ManagedChannel node(int number) {
        ManagedChannel node = nodes.get(Math.floorMod(number, nodes.size()));
        Channels.connectAgain(node);
        return node;
    }

    private static RangeRequest question() {
        return RangeRequest.newBuilder().setKey(KEY).build();
    }

    private static Versioned record(RangeResponse response) {
        KeyValue found = response.getKvsCount() == 0 ? null : response.getKvs(0);
        if (found == null) {
            throw new RecordUnavailableException("there is no record", null);
        }
        return new Versioned(RecordJson.read(found.getValue().toStringUtf8()), found.getModRevision());
    }

    private static RequestOp put(ByteString key, String value) {
        return RequestOp.newBuilder()
                .setRequestPut(PutRequest.newBuilder().setKey(key).setValue(ByteString.copyFromUtf8(value)))
                .build();
    }
}
