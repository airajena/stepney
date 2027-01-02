package io.github.airajena.stepney.router;

import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.io.IOException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Starts the router. */
@SpringBootApplication
@EnableConfigurationProperties(RouterSettings.class)
public class RouterApplication {

    public static void main(String[] args) {
        SpringApplication.run(RouterApplication.class, args);
    }

    @Bean
    RecordStore recordStore(RouterSettings settings) {
        return new RecordStore(settings.etcd());
    }

    @Bean
    PermissionKeeper permissionKeeper(RecordStore store) {
        return new PermissionKeeper(store);
    }

    @Bean
    MeterBinder permissionLeft(PermissionKeeper permissions) {
        return registry -> Gauge.builder(
                        "stepney.permission.left", permissions, p -> p.left().toMillis() / 1_000.0)
                .description("How long this copy may go on if etcd does not answer from now on")
                .baseUnit("seconds")
                .register(registry);
    }

    @Bean
    BankCopies mainBank(RouterSettings settings) {
        return new BankCopies(settings.mainBank());
    }

    @Bean
    BankCopies backupBank(RouterSettings settings) {
        return new BankCopies(settings.backupBank());
    }

    /** Closed first, because everything else is needed for calls that are still open. */
    @Bean
    RunningServer payments(
            RouterSettings settings, PermissionKeeper permissions, BankCopies mainBank, BankCopies backupBank)
            throws IOException {
        return RunningServer.start(
                settings.address(), settings.port(), new PaymentRouting(permissions, mainBank, backupBank));
    }
}
