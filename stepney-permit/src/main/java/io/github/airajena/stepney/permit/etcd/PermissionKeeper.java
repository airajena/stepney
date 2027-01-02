package io.github.airajena.stepney.permit.etcd;

import io.github.airajena.stepney.permit.FixedTimes;
import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads the record twice a second and knows whether this copy may answer. If reads fail, the permission runs out by
 * itself (FR-11).
 */
public final class PermissionKeeper implements MeterBinder, AutoCloseable {

    private static final Duration READ_EVERY = Duration.ofMillis(500);

    private static final Logger LOG = LoggerFactory.getLogger(PermissionKeeper.class);

    private final RecordStore store;
    private final AtomicReference<@Nullable Throwable> lastProblem = new AtomicReference<>();
    private final AtomicReference<@Nullable Permission> newest = new AtomicReference<>();
    private final ScheduledExecutorService reader = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("record-reader").daemon().factory());

    /** Only the reader uses this. */
    private boolean hadPermission;

    /** Starts to read. The store stays open when this is closed. */
    public PermissionKeeper(RecordStore store) {
        this.store = store;
        var _ = reader.scheduleWithFixedDelay(this::read, 0, READ_EVERY.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** What both banks agree on, as long as the last successful read still counts. */
    public Optional<SharedRecord> record() {
        // The permission first, and then the time. The other way round, a pause in between would go unnoticed.
        Permission permission = newest.get();
        return permission == null ? Optional.empty() : permission.recordAt(System.nanoTime());
    }

    /** The newest permission, also if it has run out. Empty before the first read. */
    public Optional<Permission> newest() {
        return Optional.ofNullable(newest.get());
    }

    /** How long this copy may go on if no read succeeds from now on. Zero if it may not answer now. */
    public Duration left() {
        Permission permission = newest.get();
        if (permission == null) {
            return Duration.ZERO;
        }
        Duration left = FixedTimes.PERMISSION.minusNanos(System.nanoTime() - permission.readStarted());
        return left.isNegative() ? Duration.ZERO : left;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("stepney.permission.left", this, k -> k.left().toMillis() / 1_000.0)
                .description("How long this copy may go on if etcd does not answer from now on")
                .baseUnit("seconds")
                .register(registry);
    }

    @Override
    public void close() {
        reader.shutdownNow();
    }

    /** Does not wait for the answer. So a node that hangs does not keep the next read from asking another one. */
    private void read() {
        tellIfChanged();
        long started = System.nanoTime();
        var _ = store.read().handle((read, problem) -> {
            if (read == null) {
                lastProblem.set(problem);
                return null;
            }
            Permission permission = new Permission(read.record(), started);
            newest.accumulateAndGet(
                    permission, (before, next) -> before == null || next == null ? next : before.orNewer(next));
            return null;
        });
    }

    /** One node that does not answer is not worth a line. A permission that has run out is. */
    private void tellIfChanged() {
        boolean has = record().isPresent();
        if (has && !hadPermission) {
            LOG.info("This copy knows the record: {}", record().orElse(null));
        } else if (!has && hadPermission) {
            LOG.warn("The record could not be read for too long. This copy stops.", lastProblem.get());
        }
        hadPermission = has;
    }
}
