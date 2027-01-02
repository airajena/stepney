package io.github.airajena.stepney.referee;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Starts the referee. With {@code --create-record} it only writes the first record of a new system and ends. */
@SpringBootApplication
@EnableConfigurationProperties(RefereeSettings.class)
public class RefereeApplication {

    private static final Money USUAL_CEILING = Money.ofPaise(200_000);

    public static void main(String[] args) {
        if (List.of(args).contains("--create-record")) {
            String etcd = System.getenv().getOrDefault("STEPNEY_ETCD", "127.0.0.1:2379");
            try (RecordStore store = new RecordStore(List.of(etcd.split(",", -1)))) {
                System.out.println(createRecord(store) ? "The record was created" : "There is a record already");
            }
            return;
        }
        SpringApplication.run(RefereeApplication.class, args);
    }

    /**
     * The first record of a new system. A running referee never does this: if the record is missing, etcd has lost its
     * data, and only a person can say which bank was active.
     *
     * @return false if there is a record already
     */
    public static boolean createRecord(RecordStore store) {
        // The backup has confirmed nothing yet.
        SharedRecord first = new SharedRecord(Phase.MAIN, 1, Cover.UNCOVERED, USUAL_CEILING);
        return store.write(first, 0, "new system", "create-record");
    }

    @Bean
    RecordStore recordStore(RefereeSettings settings) {
        return new RecordStore(settings.etcd());
    }

    @Bean
    Referee referee(RecordStore store, RefereeSettings settings) {
        return new Referee(store, settings.name());
    }
}
