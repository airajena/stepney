package io.github.airajena.stepney.main;

import io.github.airajena.stepney.contract.Bank;
import io.github.airajena.stepney.contract.CancelAnswer;
import io.github.airajena.stepney.contract.CancelRequest;
import io.github.airajena.stepney.contract.PayAnswer;
import io.github.airajena.stepney.contract.PayRequest;
import io.github.airajena.stepney.contract.PaymentsGrpc;
import io.github.airajena.stepney.main.rules.Outcome;
import io.github.airajena.stepney.main.rules.Reason;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.SharedRecord;
import io.grpc.stub.StreamObserver;
import org.jspecify.annotations.Nullable;

/** Payments and cancellations, as they come from the routers. */
final class PaymentCalls extends PaymentsGrpc.PaymentsImplBase {

    /** Far above what a network would ever try, and far below the number that stands for "cancelled". */
    private static final int MOST_TRIES = 1_000_000;

    private final Books books;
    private final Turn turn;

    PaymentCalls(Books books, Turn turn) {
        this.books = books;
        this.turn = turn;
    }

    @Override
    public void pay(PayRequest request, StreamObserver<PayAnswer> reply) {
        Calls.answer(reply, () -> {
            String payment = Calls.requireId(request.getPaymentId(), "payment_id");
            String account = Calls.requireId(request.getAccountId(), "account_id");
            Money amount = amount(request.getAmountPaise());
            int tryNumber = request.getTryNumber();
            Calls.require(tryNumber >= 1 && tryNumber <= MOST_TRIES, "try_number must be between 1 and " + MOST_TRIES);

            long term = turn.require().term();
            Outcome saved = books.pay(payment, account, tryNumber, amount, term);
            SharedRecord now = turn.requireLeave(saved);

            Reason refusal = saved.payment().refusal();
            return PayAnswer.newBuilder()
                    .setApproved(refusal == null)
                    .setReason(reason(refusal))
                    .setBank(Bank.MAIN_BANK)
                    .setTerm(now.term())
                    .build();
        });
    }

    @Override
    public void cancel(CancelRequest request, StreamObserver<CancelAnswer> reply) {
        Calls.answer(reply, () -> {
            String payment = Calls.requireId(request.getPaymentId(), "payment_id");
            String account = Calls.requireId(request.getAccountId(), "account_id");
            Money amount = amount(request.getAmountPaise());

            // Nothing is checked again afterwards. Once it is saved, it counts in the merge, whichever bank is open.
            books.cancel(payment, account, amount, turn.require().term());
            return CancelAnswer.getDefaultInstance();
        });
    }

    private static Money amount(long paise) {
        Calls.require(paise > 0, "amount_paise must be above zero");
        return Money.ofPaise(paise);
    }

    private static io.github.airajena.stepney.contract.Reason reason(@Nullable Reason refusal) {
        return switch (refusal) {
            case null -> io.github.airajena.stepney.contract.Reason.REASON_UNSPECIFIED;
            case NOT_ENOUGH_MONEY -> io.github.airajena.stepney.contract.Reason.NOT_ENOUGH_MONEY;
            case ACCOUNT_FROZEN -> io.github.airajena.stepney.contract.Reason.ACCOUNT_FROZEN;
            case ACCOUNT_UNKNOWN -> io.github.airajena.stepney.contract.Reason.ACCOUNT_UNKNOWN;
            case ALREADY_CANCELLED -> io.github.airajena.stepney.contract.Reason.ALREADY_CANCELLED;
            case ABOVE_BACKUP_LIMIT -> io.github.airajena.stepney.contract.Reason.ABOVE_BACKUP_LIMIT;
        };
    }
}
