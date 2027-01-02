package io.github.airajena.stepney.system;

import io.github.airajena.stepney.contract.net.RunningServer;
import io.github.airajena.stepney.permit.Bank;
import io.github.airajena.stepney.permit.EtcdCluster;
import io.github.airajena.stepney.permit.etcd.RecordStore;
import io.github.airajena.stepney.referee.Referee;
import io.github.airajena.stepney.referee.RefereeApplication;
import io.github.airajena.stepney.router.RouterApplication;
import io.github.airajena.stepney.sim.live.PaymentNetwork;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** Three etcd nodes, and two copies of everything else. */
final class RunningSystem implements AutoCloseable {

    final EtcdCluster etcd = EtcdCluster.start(3);
    final RecordStore store = new RecordStore(etcd.addresses());
    final List<DummyBank> mainBank = new ArrayList<>();
    final List<DummyBank> backupBank = new ArrayList<>();
    final List<ConfigurableApplicationContext> referees = new ArrayList<>();
    final List<ConfigurableApplicationContext> routers = new ArrayList<>();
    final PaymentNetwork network;

    RunningSystem(double paymentsPerSecond) throws IOException, InterruptedException {
        RefereeApplication.createRecord(store);
        for (int i = 0; i < 2; i++) {
            mainBank.add(new DummyBank(Bank.MAIN, etcd.addresses()));
            backupBank.add(new DummyBank(Bank.BACKUP, etcd.addresses()));
        }
        String nodes = String.join(",", etcd.addresses());
        for (int i = 1; i <= 2; i++) {
            referees.add(start(
                    RefereeApplication.class,
                    "--stepney.referee.name=referee-" + i,
                    "--stepney.referee.etcd=" + nodes));
            routers.add(start(
                    RouterApplication.class,
                    "--stepney.router.address=127.0.0.1",
                    "--stepney.router.port=0",
                    "--stepney.router.etcd=" + nodes,
                    "--stepney.router.main-bank=" + addresses(mainBank),
                    "--stepney.router.backup-bank=" + addresses(backupBank)));
        }
        // Every copy has read the record once.
        Thread.sleep(1_000);
        network = new PaymentNetwork(
                routers.stream()
                        .map(r -> "127.0.0.1:" + r.getBean(RunningServer.class).port())
                        .toList(),
                paymentsPerSecond,
                42);
    }

    Referee referee(int number) {
        return referees.get(number).getBean(Referee.class);
    }

    @Override
    public void close() {
        network.close();
        routers.forEach(ConfigurableApplicationContext::close);
        referees.forEach(ConfigurableApplicationContext::close);
        mainBank.forEach(DummyBank::close);
        backupBank.forEach(DummyBank::close);
        store.close();
        etcd.close();
    }

    private static String addresses(List<DummyBank> copies) {
        return copies.stream().map(DummyBank::address).collect(Collectors.joining(","));
    }

    private static ConfigurableApplicationContext start(Class<?> application, String... settings) {
        // Both services bring an application.yaml, and only one of them would be found. So everything is given here.
        List<String> all = new ArrayList<>(List.of(settings));
        all.add("--spring.config.name=none");
        all.add("--spring.main.banner-mode=off");
        all.add("--server.port=0");
        // The main bank's libraries are on the same class path, but router and referee have no database.
        all.add("--spring.autoconfigure.exclude="
                + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration");
        return new SpringApplicationBuilder(application).run(all.toArray(String[]::new));
    }
}
