package io.github.airajena.stepney.referee;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the referee.
 *
 * @param name of this copy, for the history
 * @param etcd host and port of each node
 */
@ConfigurationProperties("stepney.referee")
record RefereeSettings(String name, List<String> etcd) {}
