# 10 · Operations

> What we watch, when we are woken up, and what we do then.

## 1. Running it

`./gradlew start` builds everything and starts it with Docker Compose: three etcd nodes, two PostgreSQL servers, the five services, and the simulator.

| | Copies | Memory (estimate) |
|---|---|---|
| For development | One of each service | about 1.5 GB |
| The real arrangement | Two of router, referee and both banks | about 2.5 GB |

The record must exist before anything answers. It is created once, by hand, by starting the referee with `--create-record`. A referee never creates a missing record by itself: if etcd has lost its data, nobody may simply begin again with the main bank ([see below](#etcd-has-lost-its-data)).

Each bank has its own PostgreSQL with two users. The **owner** creates the tables when a copy starts. The **service** user must exist before that. It works with the tables, but cannot change or delete ledger entries.

The whole-system tests start the services as normal processes, and only etcd and PostgreSQL in Docker.

## 2. What we watch

| Measurement | Why |
|---|---|
| `stepney_phase`, `stepney_term`, `stepney_cover` | Who answers, and how good the backup is right now |
| `stepney_payments_total{bank,answer}` | Yes, no, no answer |
| `stepney_payment_seconds{held}` | Time for held and for other payments |
| `stepney_held_total` | The price of the ceiling |
| `stepney_update_age_seconds` | How far the backup is behind |
| `stepney_largest_unseen_paise` | Must stay below the ceiling while covered |
| `stepney_permission_left_seconds` | How close a copy is to losing its permission |
| `stepney_merge_behind` | Decisions still to merge |
| `stepney_open_cases` | Work for people |

## 3. Alerts

| Alert | Fires when | How bad |
|---|---|---|
| `NobodyAnswers` | No payment answered for 15 s although there are tries | Wake somebody |
| `BackupActive` | Phase is `BACKUP` | Wake somebody |
| `EtcdNodeMissing` | One of three nodes is gone | Today. The next one stops everything |
| `NotCovered` | Not `COVERED` for 5 minutes | Today. A crash now would refuse good payments |
| `BackupNotReady` | The backup is not healthy for 1 minute | Today. A crash now has no answer |
| `PermissionShort` | A copy had less than 1 s of permission left | Look at pauses |
| `TotalsDiffer` | A return stopped because the totals differ | Wake somebody |
| `LedgerNotBalanced` | The nightly check finds a difference | Wake somebody |

Each alert fires once on purpose before version 1.0 (NFR-11).

## 4. What to do

### The backup is active

1. `GET /v1/status` shows why. Customers are being served. There is no hurry.
2. Find out what happened to the main bank. Do not start a return before you know.
3. Start the main bank. It answers nothing yet. The merge begins by itself.
4. Wait until `stepney_merge_behind` is close to zero.
5. `POST /v1/return`. Payments pause for a few seconds.
6. Check that the phase is `MAIN` and that the cover reaches `COVERED` within a minute.
7. Look at the open cases.

### Nobody answers

1. Can etcd be read? If two nodes are down, bring one back. Payments continue by themselves.
2. Phase `TO_BACKUP` for more than 10 seconds: is a referee running?
3. Phase `MAIN`, and the backup is not ready: no switch is possible. Repair whichever is faster.

### The totals differ

The backup has been opened again, so customers are served. Compare the two summaries: they name the accounts. Do not change the ledger by hand. A correction is a new entry.

### etcd has lost its data

Both banks have stopped. That is correct.

1. Stop both banks. Wait 5.5 seconds.
2. Look at the gate in the backup's database. If a term is open there, the backup was active.
3. Write a new record with that bank, a term above every term in both databases, and `UNCOVERED`.
4. Start that bank first.

## 5. Practice

Every night, CI starts the system, causes a takeover, lets the backup work, merges and returns. A backup that is never used is broken on the day it is needed.

Before version 1.0 there is one practice day: somebody causes failures in secret, and the person on call uses only this page. What was missing is added here.
