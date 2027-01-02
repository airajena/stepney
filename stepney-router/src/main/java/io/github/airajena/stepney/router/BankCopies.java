package io.github.airajena.stepney.router;

import io.github.airajena.stepney.contract.net.Channels;
import io.github.airajena.stepney.router.rules.CopyChoice;
import io.grpc.Channel;
import io.grpc.ManagedChannel;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Connections to all copies of one bank. */
final class BankCopies implements AutoCloseable {

    private final List<ManagedChannel> copies;
    private final AtomicInteger turn = new AtomicInteger();
    private final ScheduledExecutorService connector = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("connector").daemon().factory());

    BankCopies(List<String> addresses) {
        copies = addresses.stream().map(Channels::open).toList();
        // A connection also exists before the first payment needs it.
        copies.forEach(Channels::connectAgain);
        var _ = connector.scheduleWithFixedDelay(
                () -> copies.forEach(Channels::connectAgain), 500, 500, TimeUnit.MILLISECONDS);
    }

    Channel next() {
        List<Boolean> connected = copies.stream().map(Channels::isConnected).toList();
        return copies.get(CopyChoice.next(turn.getAndIncrement(), connected));
    }

    boolean isConnected(int copy) {
        return Channels.isConnected(copies.get(copy));
    }

    @Override
    public void close() {
        connector.shutdownNow();
        copies.forEach(ManagedChannel::shutdownNow);
    }
}
