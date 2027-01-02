package io.github.airajena.stepney.permit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;

/** A real etcd in Docker, with one or three nodes. */
public final class EtcdCluster implements AutoCloseable {

    private static final String IMAGE = "gcr.io/etcd-development/etcd:v3.7.5";
    private static final Pattern MEMBER = Pattern.compile("\"member_id\":(\\d+)");
    private static final Pattern LEADER = Pattern.compile("\"leader\":(\\d+)");

    private final Network network = Network.newNetwork();
    private final List<Node> nodes;

    /** One node. Its own class, because GenericContainer asks for a type parameter. */
    private static final class Node extends GenericContainer<Node> {
        Node() {
            super(IMAGE);
        }
    }

    private EtcdCluster(int size) {
        String all = IntStream.range(0, size)
                .mapToObj(i -> "n" + i + "=http://n" + i + ":2380")
                .collect(Collectors.joining(","));
        nodes = IntStream.range(0, size).mapToObj(i -> node("n" + i, all)).toList();
    }

    public static EtcdCluster start(int size) {
        EtcdCluster cluster = new EtcdCluster(size);
        // Together, because no node is ready before it has found the others.
        Startables.deepStart(cluster.nodes).join();
        return cluster;
    }

    private Node node(String name, String all) {
        return new Node()
                .withNetwork(network)
                .withNetworkAliases(name)
                .withExposedPorts(2379)
                .withCommand(
                        "/usr/local/bin/etcd",
                        "--name=" + name,
                        "--data-dir=/data/etcd",
                        // The data is thrown away. Keeping it in memory instead would cost 64 MB for each node.
                        "--unsafe-no-fsync",
                        // Half of the defaults, so that choosing a new leader uses less of the 3 s of a permission.
                        "--heartbeat-interval=50",
                        "--election-timeout=500",
                        "--listen-client-urls=http://0.0.0.0:2379",
                        "--advertise-client-urls=http://" + name + ":2379",
                        "--listen-peer-urls=http://0.0.0.0:2380",
                        "--initial-advertise-peer-urls=http://" + name + ":2380",
                        "--initial-cluster=" + all)
                .waitingFor(Wait.forLogMessage(".*ready to serve client requests.*", 1))
                .withStartupTimeout(Duration.ofSeconds(60));
    }

    /** Host and port of each node, for clients outside of Docker. */
    public List<String> addresses() {
        return nodes.stream()
                .map(n -> n.getHost() + ":" + n.getMappedPort(2379))
                .toList();
    }

    /** The number of the node that leads now. */
    public int leader() {
        for (int i = 0; i < nodes.size(); i++) {
            String status = run(i, "/usr/local/bin/etcdctl", "endpoint", "status", "-w", "json");
            Matcher member = MEMBER.matcher(status);
            Matcher leader = LEADER.matcher(status);
            if (member.find() && leader.find() && member.group(1).equals(leader.group(1))) {
                return i;
            }
        }
        throw new IllegalStateException("no node leads");
    }

    /** Writes a key as somebody would who does not use our code. */
    public void put(String key, String value) {
        run(0, "/usr/local/bin/etcdctl", "put", key, value);
    }

    /** All keys and values that start with this, one after the other. */
    public String get(String prefix) {
        return run(0, "/usr/local/bin/etcdctl", "get", "--prefix", prefix);
    }

    /** The node stays connected, but says nothing any more. */
    public void freeze(int node) {
        nodes.get(node)
                .getDockerClient()
                .pauseContainerCmd(nodes.get(node).getContainerId())
                .exec();
    }

    public void wakeUp(int node) {
        nodes.get(node)
                .getDockerClient()
                .unpauseContainerCmd(nodes.get(node).getContainerId())
                .exec();
    }

    public void kill(int node) {
        nodes.get(node)
                .getDockerClient()
                .killContainerCmd(nodes.get(node).getContainerId())
                .exec();
    }

    @Override
    public void close() {
        nodes.forEach(GenericContainer::stop);
        network.close();
    }

    private String run(int node, String... command) {
        try {
            return nodes.get(node).execInContainer(command).getStdout();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
