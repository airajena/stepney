# 04 · Interfaces

> What the services say to each other, and what an engineer can call. The `.proto` files in [`stepney-contract`](../stepney-contract/src/main/proto) and later the OpenAPI file are the exact contract, and this page explains them. Sections 3, 4, 6 and 7 are still a plan.

## 1. Rules for every call

- Between services: gRPC. Automatic retries are switched off everywhere. A hidden retry would send one try twice (FR-5).
- Money is a whole number of paise, in fields that end in `_paise`.
- Every call has a deadline. A call without an answer is **not** a "no".
- "I am not active" is an error (`FAILED_PRECONDITION`), never a "no". A shop must not hear it as a decision.

## 2. Payments

Offered by the router to the network, and by both banks to the router.

```protobuf
service Payments {
  rpc Pay(PayRequest) returns (PayAnswer);
  rpc Cancel(CancelRequest) returns (CancelAnswer);
}

message PayRequest {
  string payment_id   = 1;
  int32  try_number   = 2;   // 1, 2, 3 …
  string account_id   = 3;
  int64  amount_paise = 4;
}

message PayAnswer {
  bool   approved = 1;
  Reason reason   = 2;       // only for "no"
  Bank   bank     = 3;       // who answered, and in which term: for tests and people,
  int64  term     = 4;       // no rule reads them
}

enum Reason {
  REASON_UNSPECIFIED = 0;
  NOT_ENOUGH_MONEY   = 1;
  ACCOUNT_FROZEN     = 2;
  ACCOUNT_UNKNOWN    = 3;
  ALREADY_CANCELLED  = 4;
  ABOVE_BACKUP_LIMIT = 5;
}

message CancelRequest {
  string payment_id   = 1;
  string account_id   = 2;
  int64  amount_paise = 3;
}

message CancelAnswer {}      // accepted and saved
```

| Case | Result |
|---|---|
| Same ID, same amount and account | The earlier answer |
| Same ID, another amount or account | `INVALID_ARGUMENT`, nothing changes |
| Amount zero or negative | `INVALID_ARGUMENT` |
| Bank or router has no valid permission | `FAILED_PRECONDITION` |
| The answer is held and the push fails | No answer until the cover changes or the deadline ends |

### Accounts

Offered by the main bank to the bank's own programs, never to customers or shops. The backup offers reading and freezing too, once it exists (M6).

| Call | Result |
|---|---|
| `Open` | A new account with its first balance. `ALREADY_EXISTS` if there is one |
| `Read` | Balance, and whether it is frozen |
| `Freeze` | From now on every new payment gets a no. What was approved stays approved. Can be repeated |
| `Unfreeze` | Only in the main bank (FR-6) |

`NOT_FOUND` means that there is no such account. Like a payment, each call needs a bank that may answer. A balance read from a bank that is not active would be an old one.

### What an error means

| Error | Meaning for the caller |
|---|---|
| `INVALID_ARGUMENT` | The request can never work. Nothing was saved |
| `FAILED_PRECONDITION` | This bank may not answer |
| `UNAVAILABLE` | No answer. The payment may be saved or not. Try again with the next number |

## 3. Updates: main bank to backup

```protobuf
service Updates {
  rpc Store(UpdateBatch) returns (Stored);   // answered after the commit
}

message AccountUpdate {
  string account_id     = 1;
  int64  version        = 2;   // grows with every change of the account
  int64  balance_paise  = 3;
  bool   frozen         = 4;
  int64  spent_paise    = 5;   // the counter behind the ceiling
  int64  merged_up_to   = 6;   // last backup decision inside this balance
  KnownAnswer answer    = 7;   // the payment that caused it, if any
}
```

The background task and the direct push use the same call. The backup:

1. saves the known answer if it has none for that payment;
2. ignores the other values if it already has the same or a newer version;
3. otherwise replaces balance and freeze, and sets the used ceiling to zero if `merged_up_to` covers all its decisions.

`Stored` repeats `spent_paise` for each account. The main bank saves it as `seen`.

## 4. Decisions: backup to merge to main bank

```protobuf
service Decisions {                                     // on the backup bank
  rpc List(ListRequest)     returns (stream Decision);  // after a number, per account
  rpc Close(CloseRequest)   returns (Summary);          // closes the gate for a term
}

service MergeIn {                                       // on the main bank
  rpc Apply(ApplyRequest)   returns (Applied);          // in number order, repeats do no harm
  rpc Totals(TotalsRequest) returns (Summary);
}

message Decision {
  string account_id   = 1;
  int64  number       = 2;   // 1, 2, 3 … for each account
  Kind   kind         = 3;   // YES, NO, CANCEL, FREEZE
  string payment_id   = 4;
  int32  try_number   = 5;
  int64  amount_paise = 6;
  int64  term         = 7;
  Reason reason       = 8;   // only for NO
}
```

`Close` can be repeated. It always returns the same summary for a term.

## 5. The record in etcd

Key `/stepney/record`, value JSON:

| Field | Values |
|---|---|
| `phase` | `MAIN`, `TO_BACKUP`, `BACKUP`, `TO_MAIN` |
| `term` | Goes up by one each time a bank is opened |
| `cover` | `COVERED`, `UNCOVERED`, `REJOINING` |
| `ceilingPaise` | The ceiling |
| `reason`, `by` | For people. No rule reads them |

Each change is a transaction: "if the key still has the revision that I read, then write". The same transaction adds a line under `/stepney/history/`, with the revision that was replaced as its name.

An unknown value or a field that cannot be read counts as **no permission**.

## 6. Watching and switching

| Call | On | Purpose |
|---|---|---|
| `Counts` | Router | Per half second: tries, replies, and whether its test call was answered |
| `Probe` | Main bank | The test call of the routers. Writes one row and reads it back |
| `Ready` | Backup bank | Database writable, last update, permission readable |
| `AskForCover` | Referee | The main bank asks to go `UNCOVERED` or `REJOINING` |
| `LargestUnseen` | Main bank | The largest unseen spending of any account, read at the time of the call |

## 7. For the engineer

REST on the referee, JSON, errors as `application/problem+json` (RFC 9457). Every call needs an API key with a role.

| Method and path | Role | Purpose |
|---|---|---|
| `GET /v1/status` | viewer | Active bank, cover, ceiling, health of each part |
| `GET /v1/history` | viewer | All changes of the record, newest first |
| `GET /v1/payments/{id}` | viewer | What each bank answered to which try, and the final state |
| `POST /v1/takeover` | operator | Switch to the backup |
| `POST /v1/return` | operator | Start the return |
| `PUT /v1/ceiling` | risk | Change the ceiling |
| `GET /v1/cases` | viewer | What needs a person |
| `POST /v1/cases/{id}/close` | operator | Close a case, with a note |

The three calls that change something need a `reason` and the `term` the caller has seen:

```http
POST /v1/takeover
Content-Type: application/json

{ "term": 7, "reason": "main database will be restarted" }
```

`202 Accepted` if the switch has started. `409 Conflict` if the term is no longer 7. Two engineers who press at the same time cannot start two switches.
