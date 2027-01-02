package io.github.airajena.stepney.referee;

import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.github.airajena.stepney.permit.etcd.RecordUnavailableException;
import io.github.airajena.stepney.permit.etcd.Versioned;
import io.github.airajena.stepney.referee.rules.RecordChanges;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Looks at the record four times a second and takes the next step of a switch when it is time. All copies do the same,
 * and etcd refuses the one that comes second. So there is no leader, and a copy can stop at any moment.
 */
public final class Referee implements AutoCloseable {

    /** What became of a request. */
    public enum Result {
        STARTED,
        /** The term is over, a switch is running, or somebody else was faster. */
        CONFLICT
    }

    private static final Logger LOG = LoggerFactory.getLogger(Referee.class);
    private static final long LOOK_EVERY_MILLIS = 250;

    private final RecordStore store;
    private final String name;
    private final ScheduledExecutorService looker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("referee").factory());

    // Only the thread above uses these.
    private @Nullable Versioned seen;
    private long seenSince;
    private boolean failing;

    Referee(RecordStore store, String name) {
        this.store = store;
        this.name = name;
        var _ = looker.scheduleWithFixedDelay(this::look, 0, LOOK_EVERY_MILLIS, TimeUnit.MILLISECONDS);
    }

    /**
     * Starts to close the main bank. The backup opens by itself after the full wait.
     *
     * @param term that the caller has seen. Two people who press at the same time start one switch.
     * @throws RecordUnavailableException if etcd does not answer. The change may have been stored.
     */
    public Result takeOver(long term, String reason, String by) {
        Versioned now = store.readNow();
        if (now.record().term() != term) {
            return Result.CONFLICT;
        }
        return change(now, RecordChanges.closeMain(now.record()), reason, by) ? Result.STARTED : Result.CONFLICT;
    }

    /** A referee that stops in the middle of a switch does no harm. The next one starts the wait again (FR-12). */
    @Override
    public void close() {
        looker.shutdownNow();
    }

    private void look() {
        try {
            Versioned now = store.readNow();
            if (failing) {
                failing = false;
                LOG.info("The record can be read again");
            }
            if (seen == null || seen.revision() != now.revision()) {
                // Counted from now, after the read, and not from when the change was made: nobody here saw that.
                seenSince = System.nanoTime();
                seen = now;
                LOG.info("The record is now {}", now.record());
            }
            act(now, Duration.ofNanos(System.nanoTime() - seenSince));
        } catch (RecordUnavailableException e) {
            if (!failing) {
                failing = true;
                LOG.warn("The record cannot be read or written. Nothing will be switched.", e);
            }
        } catch (RuntimeException e) {
            // Must not get out, or nobody would look again.
            LOG.error("Looking at the record failed", e);
        }
    }

    private void act(Versioned now, Duration seenFor) {
        switch (now.record().phase()) {
            case TO_BACKUP -> {
                boolean _ = change(now, RecordChanges.openBackup(now.record(), seenFor), "the full wait is over", name);
            }
            // Detecting a silent main bank comes with M7, the return with M8.
            case MAIN, BACKUP, TO_MAIN -> {}
        }
    }

    private boolean change(Versioned from, Optional<SharedRecord> to, String reason, String by) {
        if (to.isEmpty() || !store.write(to.get(), from.revision(), reason, by)) {
            return false;
        }
        LOG.info("Changed the record to {}: {}, by {}", to.get(), reason, by);
        return true;
    }
}
