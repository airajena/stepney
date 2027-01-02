# 05 · Data model

> What is stored where, and which rules the database enforces by itself. Two separate PostgreSQL servers, one for each bank. No service reads the database of another.

Money is `BIGINT` paise. Times are `TIMESTAMPTZ` and for people only. No rule uses them.

## 1. Main bank

### `accounts`

| Column | Notes |
|---|---|
| `id` | Primary key |
| `balance_paise` | May be below zero, but only after a merge |
| `frozen` | |
| `version` | +1 with every change |
| `spent_paise` | Grows with every approval of this bank. Never goes down, not even after a cancellation |
| `seen_paise` | The last `spent_paise` that the backup has confirmed. Never above `spent_paise` |
| `merged_up_to` | The last backup decision that is applied |

A trigger refuses to lower any of the counters, and to change balance, freeze or `spent_paise` without a new version.

### `payments`

| Column | Notes |
|---|---|
| `id` | The network's payment ID. Primary key, so one payment can exist only once (G4) |
| `account_id`, `amount_paise` | Also known for a cancellation of an unknown payment, because the network sends them |
| `state` | `YES`, `NO`, `CANCELLED` |
| `reason` | For `NO` |
| `newest_try` | The newest try that was answered |
| `mark_paise` | `spent_paise` after this payment. Zero for everything that is not a yes of this bank |
| `decided_by`, `decided_in_term` | `MAIN` or `BACKUP`, for the state as it is now |

A trigger refuses to change `CANCELLED` into anything else, to lower `newest_try`, and to change account or amount. A payment from an account that does not exist is saved as well. Otherwise the next try could get another answer, if the account is opened in between.

### `ledger_entries`

| Column | Notes |
|---|---|
| `id` | |
| `transfer_id` | Two rows share one. Their amounts add up to zero |
| `book`, `account_id` | `CUSTOMER` with its account, `SHOPS` for what the shops get, or `OPENING` for first balances |
| `amount_paise` | Above zero if it goes into the book. The entries of a customer add up to the balance |
| `payment_id`, `why` | `PAYMENT`, `CANCELLED`, `MERGED`, `MERGE_REVERSED`, `OPENING` |

Rows can only be added. `UPDATE` and `DELETE` are refused by a trigger and are not granted to the service (G6). A check at the end of each transaction refuses a transfer that does not add up to zero. An index allows `PAYMENT` and `CANCELLED` only once for each payment, so this bank cannot take money twice, whatever the code does (G4).

### Others

They come with M5 and M8.

| Table | Holds |
|---|---|
| `outbox` | Updates to send: account, version, content. Deleted after the backup has confirmed them |
| `backup_answers` | Each applied backup decision: account, number, payment, try, answer. Primary key `(account_id, number)`. Needed to explain a payment (FR-51) and for the totals |
| `cases` | What needs a person: kind, account, payment, note, closed by. At most one open case for the same kind and payment |

There is no foreign key from the busy tables to `accounts`. PostgreSQL would lock the account row once for each payment, and one busy account would slow down. The service locks the account row first, and then the payment, so it knows that the account exists. Two calls with the same new payment ID for different accounts have no common row to lock. Then the primary key lets one of them in, and the other one starts again and sees it. A nightly check looks for rows without an account.

## 2. Backup bank

### `account_view`: what the main bank told us

| Column | Notes |
|---|---|
| `account_id` | Primary key |
| `balance_paise`, `frozen`, `version`, `merged_up_to` | From the newest update |

### `account_usage`: what we did

Also has a row for an account that the main bank never mentioned, once the backup has said no to it.

| Column | Notes |
|---|---|
| `account_id` | Primary key |
| `last_number` | The number of the newest decision |
| `open_paise` | Own approvals that are not in the known balance yet |
| `used_paise` | Counted against the ceiling. Back to zero as in FR-33 |
| `reset_at` | Decisions up to this number no longer count in `used_paise` |
| `frozen_here` | Frozen during an outage |

### Others

| Table | Holds |
|---|---|
| `decisions` | Account, number, kind, payment, try, amount, term. Primary key `(account_id, number)`. Rows can only be added |
| `payments` | The current answer of this bank for each payment, its newest try, and the number that decided it first. That number is 0 if this bank only repeated the main bank, because the money is already missing from the known balance |
| `known_answers` | Answers of the main bank with account and amount, from updates |
| `gate` | One row: the term that is open, or none, and the last closed term |
| `summaries` | One row for each closed term |

`open_paise` can be computed from `payments`. It is stored because every payment needs it. A test compares both after every simulated run.

**Opening the gate.** The backup opens it for term 8 only if 8 is larger than the last closed term. A copy that was frozen with an old permission cannot open it again.

## 3. Merge

The merge service has no database. Its progress is `merged_up_to` in the main bank and the numbers in the backup, so it can be stopped and started at any time.

## 4. What is kept, and for how long

| Data | Kept |
|---|---|
| Ledger, payments, decisions, summaries | For good |
| `known_answers` | 24 hours. The network has given up long before |
| `outbox` | Until confirmed |
