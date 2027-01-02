# 06 · Failure modes

> What can break, what Stepney does, and in which milestone it is tested.

## 1. The main bank

| # | Failure | What happens | Tested in |
|---|---|---|---|
| M1 | Crashes | Takeover within 10 s. The network tries again in between | M7 |
| M2 | Freezes and wakes up | Its late answers are ignored. What it saved meanwhile is settled by the merge | M2, M7 |
| M3 | Slow, but alive | Counts as silent if most replies take longer than a second | M7 |
| M4 | Pauses for up to 2 s | No switch | M7 |
| M5 | Healthy, but the routers cannot reach it | The same as a crash, also when there are few payments: the routers make the test calls. Costs seconds, not correctness | M7 |
| M6 | Cannot reach etcd | Its permission runs out, it stops, the referee switches | M3, M7 |
| M7 | Approves, then crashes before answering | The next try goes to the backup. The newest try counts | M2, M8 |
| M8 | One of two copies stops | The other one continues | M9 |
| M9 | Crashes again during the merge | The backup continues. The merge goes on later from the same number | M8 |
| M10 | Crashes right after the return | The backup takes over uncovered, with what is left of the ceiling | M2, M9 |
| M11 | Works again, but was not allowed to answer until a moment ago | That silence does not count, so it is not closed again (FR-16) | M2, M7 |
| M12 | The database does not answer, or a frozen copy has locked an account | No answer, and never a "no". The lock is freed after 2 s, and other accounts notice nothing | M4 |

## 2. The backup

| # | Failure | What happens | Tested in |
|---|---|---|---|
| B1 | Cannot be reached on a normal day | Cover goes to `UNCOVERED`. Payments above the ceiling wait about 1.5 s, once | M5 |
| B2 | Cannot be reached, and two seconds later the main bank crashes | Uncovered takeover with the small limit | M2, M9 |
| B3 | Not healthy when the main bank fails | No switch, loud alert. Nobody can answer payments | M7 |
| B4 | Crashes during an outage | Payments stop until it is back. Its decisions are saved | M9 |
| B5 | A frozen copy wakes up after the gate closed | The gate is checked inside the transaction, so nothing is saved | M8 |
| B6 | Is slow while the main bank is healthy | Held payments get slower. After a second of failed pushes, `UNCOVERED` | M5 |

## 3. Referee, etcd, router, merge

| # | Failure | What happens | Tested in |
|---|---|---|---|
| R1 | One or both referees stop | Payments continue, nothing switches | M3 |
| R2 | Referee stops during the wait | The next one starts the whole wait again | M2, M3 |
| R3 | Both referees act at once | Only one change is accepted, the other one reads again | M3 |
| R4 | Referee freezes, then writes | Its change is refused, because the record has changed since | M3 |
| R5 | One etcd node stops | Work continues | M3 |
| R6 | Two etcd nodes stop | Both banks stop within 3 s. Alert | M3 |
| R7 | No router reports to the referee | No conclusion, no switch. Alert | M7 |
| R8 | A router stops | The network uses the other one | M9 |
| R9 | The merge service stops | Starts again, continues | M8 |
| R10 | The totals do not match at the return | The backup is opened again. A person looks at it | M8 |

## 4. Messages

| # | Failure | What happens | Tested in |
|---|---|---|---|
| N1 | An old try arrives at the other bank much later | It gets an answer that nobody hears. The newer try counts | M2 |
| N2 | A cancellation arrives before its payment | Remembered. The payment is refused later | M2, M4, M6 |
| N3 | An update arrives twice or late | The version decides | M5 |
| N4 | A client library repeats a call on its own | Retries are off. A test counts the calls on the wire | M3 |
| N5 | The confirmation of a push is lost | The main bank pushes again | M5 |
| N6 | An update brings a yes of the main bank after the backup has spent the money | The next try gets a no, and the merge gives the money back (FR-35) | M2, M6 |

## 5. Outside the promise

| # | What breaks | Assumption | What happens |
|---|---|---|---|
| X1 | A database loses saved data | A1 | Payments can be missing. The totals show it if the other bank still has them |
| X2 | A clock runs much too slowly | A2 | Two banks could be heard for a moment. G2 still holds |
| X3 | The network accepts late answers | A3 | G1 and G5 can break |
| X4 | etcd loses its data | A4 | No valid record, so no permission. Both banks stop until a person restores it ([runbook](10-operations.md#etcd-has-lost-its-data)) |
| X5 | A bug in a part that both banks use (Java, Spring Boot, PostgreSQL) | | Both can fail together |
