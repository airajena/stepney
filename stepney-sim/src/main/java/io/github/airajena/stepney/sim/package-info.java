/**
 * The seeded simulation. All services run their real rules on one thread and a simulated clock, so the same seed always
 * gives the same run. Databases, network and etcd are imitated. See {@code docs/07-test-plan.md}, section 3.
 */
@NullMarked
package io.github.airajena.stepney.sim;

import org.jspecify.annotations.NullMarked;
