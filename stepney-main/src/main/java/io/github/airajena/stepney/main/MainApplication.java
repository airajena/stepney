package io.github.airajena.stepney.main;

import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.etcd.PermissionKeeper;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import java.io.IOException;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Starts one copy of the main bank. */
@SpringBootApplication
@EnableConfigurationProperties(MainSettings.class)
public class MainApplication {

    public static void main(String[] args) {
        // The driver sends the name of our time zone, and PostgreSQL does not know every name that Windows uses.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(MainApplication.class, args);
    }

    @Bean
    RecordStore recordStore(MainSettings settings) {
        return new RecordStore(settings.etcd());
    }

    @Bean
    PermissionKeeper permissionKeeper(RecordStore store) {
        return new PermissionKeeper(store);
    }

    @Bean
    Books books(JdbcClient sql, TransactionTemplate transaction) {
        return new Books(sql, transaction);
    }

    /** Closed first, because everything else is needed for calls that are still open. */
    @Bean
    RunningServer calls(MainSettings settings, Books books, PermissionKeeper permissions) throws IOException {
        Turn turn = new Turn(permissions);
        return RunningServer.start(
                settings.address(), settings.port(), new PaymentCalls(books, turn), new AccountCalls(books, turn));
    }
}
