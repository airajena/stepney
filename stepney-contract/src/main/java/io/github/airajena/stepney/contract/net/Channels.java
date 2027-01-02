package io.github.airajena.stepney.contract.net;

import io.grpc.ConnectivityState;
import io.grpc.ManagedChannel;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import java.util.concurrent.TimeUnit;

/** Connections to other services. */
public final class Channels {

    private Channels() {}

    /**
     * Opens a connection to one copy of a service.
     *
     * @param address host and port
     */
    public static ManagedChannel open(String address) {
        return NettyChannelBuilder.forTarget("dns:///" + address)
                .usePlaintext()
                // A hidden retry would send one try of a payment twice (FR-5).
                .disableRetry()
                // Notices that the other side is gone, also if the network says nothing.
                .keepAliveTime(10, TimeUnit.SECONDS)
                .keepAliveTimeout(2, TimeUnit.SECONDS)
                .build();
    }

    /**
     * Whether there is a connection right now. A connection that is only being tried does not count: to a copy that is
     * gone, one is tried all the time.
     */
    public static boolean isConnected(ManagedChannel channel) {
        return channel.getState(false) == ConnectivityState.READY;
    }

    /**
     * Connects again now if there is no connection. By itself gRPC only does so for the next call, and after a failure it
     * waits longer each time, up to two minutes. A bank that is back would not be used.
     */
    public static void connectAgain(ManagedChannel channel) {
        if (channel.getState(true) == ConnectivityState.TRANSIENT_FAILURE) {
            channel.resetConnectBackoff();
        }
    }
}
