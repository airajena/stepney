package io.github.airajena.stepney.main;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the main bank.
 *
 * @param address where it listens for the routers
 * @param port 0 takes any free one
 * @param etcd host and port of each node
 */
@ConfigurationProperties("stepney.main")
record MainSettings(String address, int port, List<String> etcd) {}
