# 02 · Requirements

> Exactly what the system must do (FR) and how well (NFR). Each line has an ID and a milestone. Code comments and tests refer to these IDs.

**Must** = version 1 is not finished without it. **Should** = planned for version 1, may be cut.

The guarantees G1 to G6 and the assumptions A1 to A4 are in the [product requirements](01-product-requirements.md#6-guarantees).

## 1. Fixed values

One home for every time and limit. The [design](03-design.md) explains why they fit together.

| Name | Value | Meaning |
|---|---|---|
| `ANSWER_DEADLINE` | 2 s | The network ignores an answer that comes later than this after it sent the try |
| `PERMISSION` | 3 s | How long one successful read of the record counts, from before the read was sent |
| `READ_EVERY` | 0.5 s | How often each service copy reads the record |
| `MARGIN` | 0.5 s | For clocks that run at slightly different speeds |
| `FULL_WAIT` | 5.5 s | `PERMISSION` + `ANSWER_DEADLINE` + `MARGIN` |
| `RETURN_WAIT` | 2.5 s | `ANSWER_DEADLINE` + `MARGIN` |
| `LEADER_AFTER` | 0.5 s | A setting of etcd: without a sign of its leader for this long, it chooses a new one |
| `SLOT` | 0.5 s | Length of one slot of the failure detector |
| `SILENT_AFTER` | 1 s | A try without any reply for this long counts as unanswered |
| `BAD_SLOTS` | 4 | Bad slots in a row before a takeover starts |
| `PUSH_PATIENCE` | 1 s | Failed pushes for this long, and the main bank asks to go on uncovered |
| `CEILING` | ₹2,000 | The most one account can be overspent. Kept in the record, can be changed |

## 2. What it must do

### Payments

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-1 | The network can ask for a payment with payment ID, try number, account and amount in paise. The answer is yes, or no with a reason. | Must | M4 |
| FR-2 | The same payment ID gets the same answer, whichever bank is asked, as long as that bank knows the earlier answer. FR-35 is the only exception. A different amount or account for the same ID is refused. | Must | M4, M6 |
| FR-3 | The bank saves the highest try number it has answered, also when it only repeats an answer, before the answer leaves. | Must | M1, M4 |
| FR-4 | The network can cancel a payment. A cancellation of an unknown payment is accepted and remembered. | Must | M4, M6 |
| FR-5 | The router sends each try to one bank, once. It never repeats a call. | Must | M3 |
| FR-6 | An account can be frozen and its balance read. During an outage it can be frozen, but not unfrozen. | Must | M4, M6 |

### Who may answer

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-10 | One record in etcd says which bank is active. It changes only if nobody else has changed it since it was read. | Must | M3 |
| FR-11 | A router forwards, and a bank decides, only with a permission that has not run out. | Must | M1, M3 |
| FR-12 | The backup is opened only `FULL_WAIT` after the main bank was closed. A referee that did not see the start of the wait starts it again. | Must | M1, M3 |
| FR-13 | A takeover starts by itself when the detector sees `BAD_SLOTS`, and only if the backup is healthy. | Must | M7 |
| FR-14 | An engineer can start a takeover by hand. It follows the same steps and the same wait. | Must | M7 |
| FR-15 | The return is started only by a person. | Must | M8 |
| FR-16 | A slot counts only if the router was allowed to use the main bank in it. A bank that may not answer is not silent. | Must | M2, M7 |

### Keeping the backup informed

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-20 | Every change of an account is saved as an update in the same transaction, and reaches the backup in order for each account. | Must | M5 |
| FR-21 | While covered, a yes leaves the main bank only if the unseen spending of the account, including this payment, is within the ceiling. Otherwise the update is pushed first. | Must | M1, M5 |
| FR-22 | While covered, a freeze is confirmed only after the backup has stored it. | Must | M5 |
| FR-23 | The main bank stops holding answers only after the record says `UNCOVERED`. | Must | M1, M5 |
| FR-24 | The record says `COVERED` again only after `FULL_WAIT` in `REJOINING`, and after a check made later than that finds no account above the ceiling. | Must | M1, M5 |
| FR-25 | The ceiling can be changed. The change passes through `REJOINING`. | Should | M5 |

### The backup

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-30 | The backup decides only from its own database. It needs neither the main bank nor the merge service. | Must | M6 |
| FR-31 | It says yes only within the last known balance, minus its own approvals that are not in that balance yet. | Must | M1, M6 |
| FR-32 | If the takeover was not covered, its approvals for one account must also stay within the ceiling. | Must | M1, M6 |
| FR-33 | The amount counted against the ceiling starts again at zero only when the backup receives a balance that contains all its decisions. | Must | M1, M6 |
| FR-34 | Every decision gets the next number of its account. Decisions are never changed. | Must | M6 |
| FR-35 | It repeats a yes of the main bank only if the known balance, minus its own approvals that are not in it yet, is not below zero. Otherwise it says no. Either way this is a numbered decision. | Must | M1, M6 |

### Merge and return

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-40 | The main bank applies the decisions of an account in order, each once, in one transaction with the ledger. | Must | M8 |
| FR-41 | If the banks disagree, the answer to the higher try number counts. A cancellation always counts. | Must | M1, M8 |
| FR-42 | The merge can run while the backup is active, and continues where it stopped after a crash. | Must | M8 |
| FR-43 | After the backup has closed, no decision can be saved for that term. | Must | M8 |
| FR-44 | The main bank is opened only when the totals of both banks agree and `RETURN_WAIT` has passed. Otherwise the backup is opened again. | Must | M8 |
| FR-45 | Cases that need a person are listed: contradictory data, payments on frozen accounts, and accounts below zero. | Must | M8 |

### Seeing what happens

| ID | Requirement | Priority | Milestone |
|---|---|---|---|
| FR-50 | An engineer can see the active bank, the cover, the reason for the last change, and the history of changes. | Must | M7 |
| FR-51 | For any payment, an engineer can see what each bank answered to which try, and why the final state is what it is. | Must | M8 |
| FR-52 | One live page shows payments per second, active bank, cover and worst overspend. | Should | M10 |

## 3. How well

All values are targets until [08](08-experiments.md) has a measurement.

| ID | Requirement | Milestone |
|---|---|---|
| NFR-1 | G1 to G6 hold in 100,000 simulated runs and in 200 runs of the real system under random failures. | M2, M9 |
| NFR-2 | The first answer of the backup comes within 10 s of the crash in at least 95 of 100 takeovers. | M7 |
| NFR-3 | At 200 payments per second, p99 is at most 50 ms for payments that are not held, and 100 ms for those that are. | M11 |
| NFR-4 | 30,000 backup decisions (ten minutes at 50 per second) are merged within 60 s. | M8 |
| NFR-5 | Payments pause for at most 5 s during a return. | M8 |
| NFR-6 | A pause of the main bank of up to 2 s never starts a takeover. | M7 |
| NFR-7 | Losing one etcd node, or both referees, never stops payments for more than 1 s. | M3 |
| NFR-8 | Each planted mistake of the [test plan](07-test-plan.md#4-planted-mistakes) is caught. | M2 on |
| NFR-9 | Formatting, compiler warnings and possible null errors fail the build. | M0 |
| NFR-10 | The main bank and the backup bank do not depend on each other's code. The build checks it. | M0 |
| NFR-11 | Every alert has fired once on purpose. | M10 |
| NFR-12 | The rules are plain Java without a clock, a network or a framework. At least 85% of automatic changes to them are noticed by tests. | M1 |
