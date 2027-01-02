package io.github.airajena.stepney.router;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the router. All addresses are host and port.
 *
 * @param address where it listens for the payment network
 * @param port 0 takes any free one
 * @param mainBank every copy of the main bank
 * @param backupBank every copy of the backup bank
 */
@ConfigurationProperties("stepney.router")
record RouterSettings(String address, int port, List<String> etcd, List<String> mainBank, List<String> backupBank) {

    RouterSettings {
        if (mainBank.isEmpty() || backupBank.isEmpty()) {
            throw new IllegalArgumentException("each bank needs at least one address");
        }
    }
}
