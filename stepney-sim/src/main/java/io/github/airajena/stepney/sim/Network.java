package io.github.airajena.stepney.sim;

import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.sim.AnswerKey.Word;
import io.github.airajena.stepney.sim.Messages.Answer;
import io.github.airajena.stepney.sim.Messages.Try;
import java.util.ArrayList;
import java.util.List;

/** Customers, payment network and the engineer. It keeps assumption A3 and nothing more. */
final class Network {

    private static final long DEADLINE = 2_000;
    private static final long CANCEL_AGAIN = 2_500;

    private final World world;
    private final Node node;
    private int open;

    Network(World world, Node node) {
        this.world = world;
        this.node = node;
    }

    void start() {
        open = world.scenario.payments().size();
        for (Scenario.Payment p : world.scenario.payments()) {
            world.at(p.at(), node, () -> new Attempt(p).next());
        }
        world.scenario.accountFreezes().forEach(f -> world.at(f.at(), node, () -> freeze(f.account())));
        world.scenario
                .ceilingChanges()
                .forEach(c ->
                        world.at(c.at(), node, () -> askReferee(r -> r.changeCeiling(Money.ofPaise(c.ceiling())))));
        world.scenario.takeovers().forEach(t -> world.at(t, node, () -> askReferee(RefereeProcess::takeOver)));
        List<Long> returns = new ArrayList<>(world.scenario.returns());
        returns.add(world.scenario.end());
        returns.forEach(t -> world.at(t, node, this::wantReturn));
        // After the last fault, somebody keeps an eye on it.
        world.at(world.scenario.end(), node, () -> world.every(5_000, node, this::wantReturn));
    }

    boolean isDone() {
        return open == 0;
    }

    private void wantReturn() {
        if (world.etcd.read().record().phase() == Phase.BACKUP) {
            askReferee(RefereeProcess::startReturn);
        }
    }

    private void askReferee(java.util.function.Consumer<RefereeProcess> what) {
        RefereeProcess referee = world.referee();
        world.send(node, referee.node, "ask", () -> what.accept(referee));
    }

    private void freeze(String account) {
        boolean[] confirmed = new boolean[1];
        RouterProcess router = world.router();
        world.send(node, router.node, "freeze", () -> router.freeze(account, () -> confirmed[0] = true));
        world.after(3_000, node, () -> {
            if (!confirmed[0]) {
                freeze(account);
            }
        });
    }

    /** One payment until its last word. */
    private final class Attempt {

        private final Scenario.Payment payment;
        private int number;
        private boolean finished;
        private boolean cancelAccepted;

        Attempt(Scenario.Payment payment) {
            this.payment = payment;
        }

        void next() {
            number++;
            int mine = number;
            long sent = world.now();
            RouterProcess router = world.router();
            world.send(
                    node,
                    router.node,
                    "pay " + payment.id() + " " + mine,
                    () -> router.pay(message(mine), answer -> hear(answer, mine, sent)));
            world.after(DEADLINE + 1, node, () -> {
                if (finished || number != mine) {
                    return;
                }
                if (mine < payment.tries()) {
                    next();
                } else {
                    finished = true;
                    world.key.giveUp(payment.id());
                    world.log("network gives up on " + payment.id());
                    cancel();
                }
            });
        }

        private void hear(Answer answer, int of, long sent) {
            if (finished || of != number || world.now() - sent > DEADLINE) {
                world.count("answers ignored");
                return;
            }
            finished = true;
            open--;
            Word word = answer.refusal() == null ? Word.YES : Word.NO;
            world.count("heard " + word + " from " + answer.bank());
            world.log("shop hears " + word + " for " + payment.id() + " try " + of + " from " + answer.bank() + " term "
                    + answer.term() + ": " + payment.amount() + " of " + payment.account());
            world.key.hear(new AnswerKey.Heard(
                    world.now(),
                    payment.id(),
                    payment.account(),
                    payment.amount(),
                    answer.bank(),
                    world.etcd.lastActive(),
                    word));
        }

        private void cancel() {
            if (cancelAccepted) {
                return;
            }
            RouterProcess router = world.router();
            world.send(
                    node,
                    router.node,
                    "cancel " + payment.id(),
                    () -> router.cancel(message(number), () -> {
                        if (!cancelAccepted) {
                            cancelAccepted = true;
                            open--;
                            world.count("cancelled");
                        }
                    }));
            world.after(CANCEL_AGAIN, node, this::cancel);
        }

        private Try message(int of) {
            return new Try(payment.id(), payment.account(), Money.ofPaise(payment.amount()), of);
        }
    }
}
