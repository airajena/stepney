package io.github.airajena.stepney.main;

import io.github.airajena.stepney.contract.AccountRequest;
import io.github.airajena.stepney.contract.AccountState;
import io.github.airajena.stepney.contract.AccountsGrpc;
import io.github.airajena.stepney.contract.OpenRequest;
import io.github.airajena.stepney.main.rules.Account;
import io.github.airajena.stepney.permit.Money;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.Optional;

/** Opening, reading and freezing accounts, for the bank's own programs (FR-6). */
final class AccountCalls extends AccountsGrpc.AccountsImplBase {

    private final Books books;
    private final Turn turn;

    AccountCalls(Books books, Turn turn) {
        this.books = books;
        this.turn = turn;
    }

    @Override
    public void open(OpenRequest request, StreamObserver<AccountState> reply) {
        Calls.answer(reply, () -> {
            String id = Calls.requireId(request.getAccountId(), "account_id");
            Calls.require(request.getBalancePaise() >= 0, "balance_paise must not be below zero");
            turn.require();
            Account account = Account.open(Money.ofPaise(request.getBalancePaise()));
            if (!books.open(id, account)) {
                throw Calls.error(Status.ALREADY_EXISTS, "there is an account with this ID");
            }
            return state(id, account);
        });
    }

    @Override
    public void read(AccountRequest request, StreamObserver<AccountState> reply) {
        Calls.answer(reply, () -> {
            String id = Calls.requireId(request.getAccountId(), "account_id");
            turn.require();
            return state(id, books.read(id));
        });
    }

    @Override
    public void freeze(AccountRequest request, StreamObserver<AccountState> reply) {
        Calls.answer(reply, () -> {
            String id = Calls.requireId(request.getAccountId(), "account_id");
            turn.require();
            Optional<Account> saved = books.change(id, Account::freeze);
            turn.requireFreezeMayLeave();
            return state(id, saved);
        });
    }

    @Override
    public void unfreeze(AccountRequest request, StreamObserver<AccountState> reply) {
        Calls.answer(reply, () -> {
            String id = Calls.requireId(request.getAccountId(), "account_id");
            turn.require();
            return state(id, books.change(id, Account::unfreeze));
        });
    }

    private static AccountState state(String id, Optional<Account> account) {
        return state(id, account.orElseThrow(() -> Calls.error(Status.NOT_FOUND, "there is no such account")));
    }

    private static AccountState state(String id, Account account) {
        return AccountState.newBuilder()
                .setAccountId(id)
                .setBalancePaise(account.balance().paise())
                .setFrozen(account.frozen())
                .build();
    }
}
