-- docs/05-data-model.md, section 1. The service locks the account row first, so nothing here refers to it with a
-- foreign key: PostgreSQL would lock that row once more for every payment.

CREATE TABLE accounts (
    id            TEXT PRIMARY KEY,
    balance_paise BIGINT  NOT NULL,
    frozen        BOOLEAN NOT NULL,
    version       BIGINT  NOT NULL CHECK (version >= 0),
    spent_paise   BIGINT  NOT NULL,
    seen_paise    BIGINT  NOT NULL CHECK (seen_paise BETWEEN 0 AND spent_paise),
    merged_up_to  BIGINT  NOT NULL CHECK (merged_up_to >= 0)
) WITH (fillfactor = 70); -- Room for the next version of a row beside the old one. Every payment makes one.

CREATE TABLE payments (
    id              TEXT PRIMARY KEY,
    account_id      TEXT    NOT NULL,
    amount_paise    BIGINT  NOT NULL CHECK (amount_paise > 0),
    state           TEXT    NOT NULL CHECK (state IN ('YES', 'NO', 'CANCELLED')),
    reason          TEXT,
    newest_try      INTEGER NOT NULL CHECK (newest_try >= 1),
    mark_paise      BIGINT  NOT NULL CHECK (mark_paise >= 0),
    decided_by      TEXT    NOT NULL CHECK (decided_by IN ('MAIN', 'BACKUP')),
    decided_in_term BIGINT  NOT NULL CHECK (decided_in_term >= 1),
    saved_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((state = 'NO') = (reason IS NOT NULL))
);

CREATE TABLE ledger_entries (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_id  BIGINT NOT NULL,
    book         TEXT   NOT NULL CHECK (book IN ('CUSTOMER', 'SHOPS', 'OPENING')),
    account_id   TEXT,
    amount_paise BIGINT NOT NULL CHECK (amount_paise <> 0),
    payment_id   TEXT,
    why          TEXT   NOT NULL CHECK (why IN ('OPENING', 'PAYMENT', 'CANCELLED', 'MERGED', 'MERGE_REVERSED')),
    saved_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((book = 'CUSTOMER') = (account_id IS NOT NULL)),
    CHECK ((why = 'OPENING') = (payment_id IS NULL))
);

CREATE SEQUENCE transfers;

CREATE INDEX ledger_of_a_transfer ON ledger_entries (transfer_id);
CREATE INDEX ledger_of_an_account ON ledger_entries (account_id, id) WHERE account_id IS NOT NULL;

-- This bank takes the money for a payment once, and gives it back once (G4). It also finds a payment in the ledger.
CREATE UNIQUE INDEX ledger_once ON ledger_entries (payment_id, why, book) WHERE why IN ('PAYMENT', 'CANCELLED');

CREATE FUNCTION accounts_go_forward() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.id <> OLD.id OR NEW.version < OLD.version OR NEW.spent_paise < OLD.spent_paise
        OR NEW.seen_paise < OLD.seen_paise OR NEW.merged_up_to < OLD.merged_up_to THEN
        RAISE EXCEPTION 'account % would go back', OLD.id USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF NEW.version = OLD.version
        AND (NEW.balance_paise, NEW.frozen, NEW.spent_paise) IS DISTINCT FROM
            (OLD.balance_paise, OLD.frozen, OLD.spent_paise) THEN
        RAISE EXCEPTION 'account % would change without a new version', OLD.id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER accounts_go_forward BEFORE UPDATE ON accounts
    FOR EACH ROW EXECUTE FUNCTION accounts_go_forward();

CREATE FUNCTION payments_go_forward() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.id, NEW.account_id, NEW.amount_paise) IS DISTINCT FROM (OLD.id, OLD.account_id, OLD.amount_paise)
        OR NEW.newest_try < OLD.newest_try
        OR (OLD.state = 'CANCELLED' AND NEW.state <> 'CANCELLED') THEN
        RAISE EXCEPTION 'payment % would go back', OLD.id USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER payments_go_forward BEFORE UPDATE ON payments
    FOR EACH ROW EXECUTE FUNCTION payments_go_forward();

CREATE FUNCTION ledger_is_final() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger entries are never changed' USING ERRCODE = 'integrity_constraint_violation';
END
$$;

CREATE TRIGGER ledger_is_final BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION ledger_is_final();

CREATE FUNCTION ledger_adds_up() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT sum(amount_paise) FROM ledger_entries WHERE transfer_id = NEW.transfer_id) <> 0 THEN
        RAISE EXCEPTION 'transfer % does not add up to zero', NEW.transfer_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER ledger_adds_up AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION ledger_adds_up();

-- The service is not the owner. It cannot remove a rule above, and cannot change or delete an entry.
GRANT SELECT, INSERT, UPDATE ON accounts, payments TO ${service};
GRANT SELECT, INSERT ON ledger_entries TO ${service};
GRANT USAGE ON SEQUENCE transfers TO ${service};
