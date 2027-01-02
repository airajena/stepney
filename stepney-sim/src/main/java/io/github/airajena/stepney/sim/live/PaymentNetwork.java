package io.github.airajena.stepney.sim.live;

import io.github.airajena.stepney.contract.CancelAnswer;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.contract.net.Channels;
import io.grpc.ManagedChannel;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The payment network. It keeps the promises of assumption A3 and nothing more: it waits two seconds for an answer,
 * listens only to its newest try, and repeats a cancellation until a bank accepts it.
 *
 * <p>The rate of new payments is fixed. It does not slow down when the system does.
 */
public final class PaymentNetwork implements AutoCloseable {

    private static final long ANSWER_DEADLINE = 2_000;
    private static final long CANCEL_AGAIN = 2_500;
    private static final int MOST_TRIES = 6;

    /** Much longer than the deadline, so that late answers arrive here and can be counted. */
    private static final Duration KEEP_LISTENING = Duration.ofSeconds(50);

    private final List<ManagedChannel> routers;
    private final double perSecond;
    private final SplittableRandom dice;
    private final Customers customers;
    private final ConcurrentLinkedQueue<Heard> heard = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Heard> ignored = new ConcurrentLinkedQueue<>();
    private final AtomicInteger open = new AtomicInteger();
    private final AtomicInteger cancelled = new AtomicInteger();
    private final long started = System.nanoTime();

    /** Everything happens in this one thread, so a payment needs no lock. */
    private final ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("network").daemon().factory());

    private double nextPayment;
    private int payments;
    private boolean stopped;

    /**
     * Starts to send payments.
     *
     * @param routers host and port of each router
     */
    public PaymentNetwork(List<String> routers, double perSecond, long seed) {
        this.routers = routers.stream().map(Channels::open).toList();
        this.perSecond = perSecond;
        dice = new SplittableRandom(seed);
        customers = new Customers(dice);
        thread.execute(this::newPayment);
    }

    /** Sends no new payments, and waits until every old one has its last word. */
    public boolean finish(Duration patience) throws InterruptedException {
        thread.execute(() -> stopped = true);
        long end = System.nanoTime() + patience.toNanos();
        while (open.get() > 0 && System.nanoTime() - end < 0) {
            Thread.sleep(50);
        }
        return open.get() == 0;
    }

    /** Every answer that a shop heard, in this order. */
    public List<Heard> heard() {
        return List.copyOf(heard);
    }

    /** Answers that came too late, or to an old try. No shop heard them. */
    public List<Heard> ignored() {
        return List.copyOf(ignored);
    }

    /** Payments without a last word. */
    public int open() {
        return open.get();
    }

    public int cancelled() {
        return cancelled.get();
    }

    /** Milliseconds since the start. */
    public long now() {
        return (System.nanoTime() - started) / 1_000_000;
    }

    @Override
    public void close() {
        thread.shutdownNow();
        routers.forEach(ManagedChannel::shutdownNow);
    }

    private void newPayment() {
        if (stopped) {
            return;
        }
        open.incrementAndGet();
        new Attempt("pay-" + payments++, customers.account(), customers.amountPaise()).next();
        // From the planned time and not from now, so that a slow moment does not lower the rate.
        nextPayment += dice.nextExponential() * 1_000 / perSecond;
        later(Math.max(0, (long) nextPayment - now()), this::newPayment);
    }

    private ManagedChannel router() {
        routers.forEach(Channels::connectAgain);
        return routers.get(dice.nextInt(routers.size()));
    }

    private void later(long millis, Runnable what) {
        var _ = thread.schedule(what, millis, TimeUnit.MILLISECONDS);
    }

    /** One payment until its last word. */
    private final class Attempt {

        private final String id;
        private final String account;
        private final long amount;
        private final int tries = dice.nextInt(2, MOST_TRIES + 1);
        private int number;
        private boolean finished;
        private boolean cancelAccepted;

        Attempt(String id, String account, long amount) {
            this.id = id;
            this.account = account;
            this.amount = amount;
        }

        void next() {
            number++;
            int mine = number;
            long sent = now();
            PayRequest request = PayRequest.newBuilder()
                    .setPaymentId(id)
                    .setTryNumber(mine)
                    .setAccountId(account)
                    .setAmountPaise(amount)
                    .build();
            PaymentsGrpc.newStub(router())
                    .withDeadlineAfter(KEEP_LISTENING)
                    .pay(request, answer(a -> hear(a, mine, sent)));
            later(ANSWER_DEADLINE + 1, () -> {
                if (finished || number != mine) {
                    return;
                }
                if (mine < tries) {
                    next();
                } else {
                    finished = true;
                    cancel();
                }
            });
        }

        private void hear(PayAnswer answer, int of, long sent) {
            Heard word = new Heard(now(), id, of, answer.getBank(), answer.getTerm(), answer.getApproved());
            if (finished || of != number || word.at() - sent > ANSWER_DEADLINE) {
                ignored.add(word);
                return;
            }
            finished = true;
            open.decrementAndGet();
            heard.add(word);
        }

        private void cancel() {
            if (cancelAccepted) {
                return;
            }
            CancelRequest request = CancelRequest.newBuilder()
                    .setPaymentId(id)
                    .setAccountId(account)
                    .setAmountPaise(amount)
                    .build();
            PaymentsGrpc.newStub(router())
                    .withDeadlineAfter(KEEP_LISTENING)
                    .cancel(request, this.<CancelAnswer>answer(_ -> {
                        if (!cancelAccepted) {
                            cancelAccepted = true;
                            cancelled.incrementAndGet();
                            open.decrementAndGet();
                        }
                    }));
            later(CANCEL_AGAIN, this::cancel);
        }

        /** An error is not an answer. The network waits and tries again. */
        private <A> StreamObserver<A> answer(Consumer<A> then) {
            return new StreamObserver<>() {
                @Override
                public void onNext(A answer) {
                    if (!thread.isShutdown()) {
                        thread.execute(() -> then.accept(answer));
                    }
                }

                @Override
                public void onError(Throwable e) {}

                @Override
                public void onCompleted() {}
            };
        }
    }
}
