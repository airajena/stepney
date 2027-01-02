package io.github.airajena.stepney.permit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** A real PostgreSQL in Docker with an empty database, its owner, and a user for the service that owns nothing. */
public final class PostgresServer implements AutoCloseable {

    public static final String OWNER = "owner";
    public static final String SERVICE = "service";
    public static final String PASSWORD = "only-for-tests";

    private static final String IMAGE = "postgres:18.3";

    private final Server server = new Server();

    /** Its own class, because GenericContainer asks for a type parameter. */
    private static final class Server extends GenericContainer<Server> {
        Server() {
            super(IMAGE);
        }
    }

    private PostgresServer() {
        server.withExposedPorts(5432)
                .withEnv("POSTGRES_USER", OWNER)
                .withEnv("POSTGRES_PASSWORD", PASSWORD)
                .withEnv("POSTGRES_DB", "bank")
                // The data is thrown away, so it need not survive a power cut.
                .withCommand("postgres", "-c", "fsync=off", "-c", "shared_buffers=32MB")
                // The first time it is only ready for its own setup.
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2))
                .withStartupTimeout(Duration.ofSeconds(60));
    }

    public static PostgresServer start() {
        PostgresServer postgres = new PostgresServer();
        postgres.server.start();
        postgres.run("CREATE ROLE " + SERVICE + " LOGIN PASSWORD '" + PASSWORD + "'");
        return postgres;
    }

    public String url() {
        return "jdbc:postgresql://" + server.getHost() + ":" + server.getMappedPort(5432) + "/bank";
    }

    /** The server stays connected, but says nothing any more. */
    public void freeze() {
        server.getDockerClient().pauseContainerCmd(server.getContainerId()).exec();
    }

    public void wakeUp() {
        server.getDockerClient().unpauseContainerCmd(server.getContainerId()).exec();
    }

    @Override
    public void close() {
        server.stop();
    }

    private void run(String sql) {
        try {
            var result = server.execInContainer("psql", "-v", "ON_ERROR_STOP=1", "-U", OWNER, "-d", "bank", "-c", sql);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException(result.getStderr());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
