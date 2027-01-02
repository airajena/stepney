package io.github.airajena.stepney.contract.net;

import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** A gRPC server that accepts calls from its creation until it is closed. */
public final class RunningServer implements AutoCloseable {

    private static final int THREADS = 16;
    private static final int LARGEST_MESSAGE = 64 * 1024;
    private static final int OPEN_CALLS_PER_CONNECTION = 1_000;

    private final Server server;
    private final ExecutorService threads;

    private RunningServer(Server server, ExecutorService threads) {
        this.server = server;
        this.threads = threads;
    }

    /**
     * Starts a server.
     *
     * @param port 0 takes any free one
     */
    public static RunningServer start(String address, int port, BindableService... services) throws IOException {
        ExecutorService threads = Executors.newFixedThreadPool(
                THREADS, Thread.ofPlatform().name("call-", 0).factory());
        NettyServerBuilder builder = NettyServerBuilder.forAddress(new InetSocketAddress(address, port))
                .executor(threads)
                .maxInboundMessageSize(LARGEST_MESSAGE)
                .maxConcurrentCallsPerConnection(OPEN_CALLS_PER_CONNECTION)
                .permitKeepAliveTime(5, TimeUnit.SECONDS);
        for (BindableService service : services) {
            builder.addService(service);
        }
        try {
            return new RunningServer(builder.build().start(), threads);
        } catch (IOException e) {
            threads.shutdownNow();
            throw e;
        }
    }

    public int port() {
        return server.getPort();
    }

    /** Lets open calls finish for a moment. */
    @Override
    public void close() {
        server.shutdown();
        try {
            if (!server.awaitTermination(2, TimeUnit.SECONDS)) {
                server.shutdownNow();
            }
        } catch (InterruptedException e) {
            server.shutdownNow();
            Thread.currentThread().interrupt();
        }
        threads.shutdownNow();
    }
}
