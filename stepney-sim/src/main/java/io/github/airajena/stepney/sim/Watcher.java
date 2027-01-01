package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Permission;
import io.github.airajena.stepney.permit.SharedRecord;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Reads the record twice a second and keeps the newest permission. Every router and bank copy has one. */
final class Watcher {

    private final World world;
    private final Node node;
    private @Nullable Permission permission;

    Watcher(World world, Node node) {
        this.world = world;
        this.node = node;
    }

    void start() {
        permission = null;
        world.every(500, node, () -> {
            long started = node.nanos(world.now());
            world.read(node, value -> {
                Permission read = new Permission(value.record(), started);
                permission = permission == null ? read : permission.orNewer(read);
            });
        });
    }

    @Nullable
    Permission permission() {
        return permission;
    }

    Optional<SharedRecord> record() {
        return Optional.ofNullable(permission).flatMap(p -> p.recordAt(node.nanos(world.now())));
    }
}
