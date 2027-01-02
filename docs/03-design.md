# 03 · Design

> How Stepney works, and why. The guarantees G1 to G6 and assumptions A1 to A4 are in [01](01-product-requirements.md#6-guarantees). Times and limits are in [02](02-requirements.md#1-fixed-values).

## 1. The big picture

```mermaid
flowchart LR
    NET[Payment network<br/>simulator] --> RT[Router]
    RT -->|normal day| MB[Main bank]
    RT -->|outage| BB[Backup bank]
    MB -->|account updates| BB
    MG[Merge] -->|reads decisions| BB
    MG -->|applies them| MB
    REF[Referee] <--> E[(etcd<br/>3 nodes)]
    E -.->|who may answer| RT
    E -.-> MB
    E -.-> BB
    MB --- MDB[(PostgreSQL)]
    BB --- BDB[(PostgreSQL)]
```

| Service | Job | Why it is separate |
|---|---|---|
| **Router** | Sends each payment to the active bank | Must work when a bank does not |
| **Referee** | Notices failures and runs the switches | Must not live inside a bank it judges |
| **Main bank** | Accounts, payments and the official ledger | It is the part that fails |
| **Backup bank** | Answers payments during an outage | Must not share the main bank's failures |
| **Merge** | Brings the backup's decisions into the main bank | Works only after an outage, and must not slow payments |

Router, referee and both banks run as two copies each. Payments and ledger stay together inside the main bank. Splitting them would add a distributed transaction and say nothing about failover.

## 2. What a payment looks like from outside

The network gives each payment an ID and sends **try 1**. Without an answer after 2 seconds it sends try 2, and so on. It listens only to the answer of its newest try. When it gives up, it sends a cancellation and repeats it until a bank accepts.

So each payment ends with one last word: yes, no, or cancelled. **The books must match that word (G5).**

The rest of this document answers four questions:

| Question | Section |
|---|---|
| How do we make sure that only one bank is heard? | 3 and 4 |
| How wrong can the backup be? | 5 |
| When does the backup say yes? | 6 |
| How do two sets of books become one? | 7 |

## 3. Who may answer

### Why asking "am I active?" is not enough

| Time | Main bank | Backup bank |
|---|---|---|
| 0.0 s | Asks: "I am active" | Idle |
| 0.1 s | Freezes, before it approves | Idle |
| 9.0 s | Still frozen | Takes over and answers |
| 12.0 s | Wakes up and approves | Answering |

The check was right when it was made and wrong when it was used. A lock service does not change that. The etcd documentation itself [says](https://etcd.io/docs/v3.6/learning/why/) that a lease alone does not guarantee a single active owner.

What helps: an approval matters only **when a shop hears it**. Stepney makes sure that a late one cannot be heard.

### The record

One record in etcd says everything that both banks must agree on:

```json
{ "phase": "MAIN", "term": 7, "cover": "COVERED", "ceilingPaise": 200000, "reason": "return by asha" }
```

```mermaid
stateDiagram-v2
    [*] --> MAIN
    MAIN --> TO_BACKUP: main bank silent, or by hand
    TO_BACKUP --> BACKUP: after the full wait, term + 1
    BACKUP --> TO_MAIN: by hand
    TO_MAIN --> MAIN: totals agree, term + 1
    TO_MAIN --> BACKUP: totals differ, term + 1
```

- **Only the referee writes it,** and only if nobody else has changed it since it was read. Two referee copies can act at the same time without harm, and need no election.
- **The phase names the direction.** A referee that restarts in the middle of a switch knows which switch it is.
- **Reads are linearizable,** so they never return an old value.

### Permission that runs out

Each copy of the router and of the banks reads the record every 0.5 s. A read gives permission for **3 seconds, counted from before the read was sent**. Each read goes to the next etcd node and does not wait for the one before, so a node that hangs does not cost the permission ([ADR-015](adr/ADR-015-own-etcd-calls.md)). If reads fail, the permission runs out and the copy stops by itself. Time is measured with `System.nanoTime()`, so changing the clock does nothing.

## 4. The switches

### From the main bank to the backup

```mermaid
sequenceDiagram
    participant R as Referee
    participant E as etcd
    participant M as Routers and main bank
    participant B as Backup bank
    R->>R: four bad slots in a row
    R->>E: phase = TO_BACKUP
    Note over M: permissions run out within 3 s
    Note over R: wait 3 + 2 + 0.5 s
    R->>E: phase = BACKUP, term + 1
    B->>E: read
    E-->>B: you are active
```

**Why this is safe.** Let *W* be the moment when etcd stored `TO_BACKUP`.

1. A router that still sends to the main bank read the record before *W*. Its permission ends before *W* + 3 s.
2. So every try that reached the main bank was sent by the network before *W* + 3 s.
3. The network ignores answers after 2 seconds. So nothing the main bank says after *W* + 5 s is heard.
4. The backup starts at *W* + 5.5 s or later.

The main bank's clock and behaviour do not appear in this argument. It may freeze for an hour and wake up at any moment.

**How long it takes:**

| Step | At most |
|---|---|
| The crash falls into a slot that is still partly good | 0.5 s |
| Four bad slots | 2.0 s |
| A try counts as unanswered after | 1.0 s |
| The wait | 5.5 s |
| The backup and the routers see the change | 0.5 s |
| **Together, plus a few milliseconds of writing** | **9.5 s** |

### When to switch

Each router counts, per half second, how many tries got a reply from the main bank within one second. A "no" is a reply. It also makes a test call that writes to the main bank's database. The referee adds up what the routers report.

| Situation | A slot is bad when |
|---|---|
| At least 20 tries in the last four slots | Fewer than half of its tries were answered |
| Fewer tries, or none in this slot | No router got a reply to its test call |

The test calls come from the routers and not from the referee, because what counts is whether payments can reach the main bank. If no router reports, nothing is concluded.

**A slot counts only if the router was allowed to use the main bank in it.** During an outage the main bank answers nothing, because it may not. Without this rule, the first thing the referee saw after a return was four bad slots, and it closed the main bank again at once. The simulation found this in almost every run.

Four bad slots in a row start the takeover, if the backup is healthy. Only this direction is automatic, so the system cannot swing back and forth.

### From the backup to the main bank

Here the closing side can be reached, so most of it needs no waiting.

1. The main bank is back, reads the record, and answers nothing.
2. The merge service copies decisions while the backup keeps working.
3. An engineer starts the return. The referee sets `TO_MAIN`.
4. The backup closes its **gate**: a row in its database that every decision checks inside its own transaction. After that, nothing can be saved for this term, not even by a copy that was frozen.
5. The merge service copies the last decisions and compares totals (section 7).
6. When the totals agree **and** 2.5 s have passed since the gate closed, the referee sets `MAIN`. In those 2.5 s the last answers of the backup arrive or expire.

If the totals differ, the referee opens the backup again with a new term, and a person looks at it. That is safe at any moment, because the main bank was never opened.

### When the referee or etcd fails

| Failure | Result |
|---|---|
| One or both referees stop | Payments continue. Nothing switches until one is back |
| The referee stops during the wait | The next one sees `TO_BACKUP` and starts the **whole** wait again. Slower, but safe |
| One etcd node stops | Work continues. Choosing a new leader takes up to about a second, and permissions last three |
| Two etcd nodes stop | Permissions run out and **both banks stop** |

The last row is on purpose. Without a trusted record, stopping is better than guessing. It also means that etcd is a new way for everything to stop, and this is the price of automatic switching.

## 5. How wrong the backup can be

### Updates

When an account changes, the main bank saves an **update** in the same transaction. A background task sends saved updates to the backup in order for each account. An update carries full values, not differences, and a version, so a repeated or old one does no harm.

If this path were the only one, the backup would be a moment behind, and "a moment" has no limit in rupees: an account with ₹50,000 could be emptied just before the crash and once more just after it.

### The ceiling on unseen spending

Each account has a counter `spent` that only grows with each approval, and `seen`, the last value of it that the backup has confirmed. Each payment remembers the value of `spent` after it, its **mark**.

> **A yes may leave the main bank only if `mark − seen ≤ ceiling`.**

- A small payment passes at once.
- For a big one, or the last of many small ones, the main bank saves the payment, sends the account's newest update directly to the backup, and answers when the backup has stored it.
- One push confirms everything before it, because the update carries the full balance.

The rule holds back the **answer**, not the payment. If the main bank crashes in between, the payment is saved but no shop has heard of it. The network tries again at the backup. If the backup got the update, it repeats the yes, as long as the money is still there ([section 6](#6-when-the-backup-says-yes)). If not, it decides itself, and the merge follows that.

**Example, with a ceiling of ₹2,000.** Riya has ₹50,000.

| She pays | `spent` | `seen` | What happens |
|---:|---:|---:|---|
| ₹800 | 800 | 0 | Yes at once |
| ₹900 | 1,700 | 0 | Yes at once |
| ₹400 | 2,100 | 0 | Pushed, `seen` = 2,100, then yes |
| ₹45,000 | 47,100 | 2,100 | Pushed, `seen` = 47,100, then yes |

Whenever the crash comes, the shops have heard at most ₹2,000 that the backup does not know.

### When the backup cannot be reached

Holding answers must not turn a broken backup into a broken main bank. So the main bank may stop holding them, but the backup has to know. Telling it directly is impossible, since it cannot be reached. The record in etcd tells it:

```mermaid
stateDiagram-v2
    COVERED --> UNCOVERED: pushes fail for 1 s
    UNCOVERED --> REJOINING: pushes work again
    REJOINING --> UNCOVERED: pushes fail again
    REJOINING --> COVERED: full wait over, no account above the ceiling
```

| Cover | The main bank | The backup, if it takes over now |
|---|---|---|
| `COVERED` | Holds answers | May use the whole known balance |
| `REJOINING` | Holds answers | Small limit |
| `UNCOVERED` | Answers at once | Small limit |

Going down is safe because the main bank stops holding only after it has **read** `UNCOVERED`. Going up needs the full wait of 5.5 seconds, for the same reason as a switch: a copy that read `UNCOVERED` may be frozen, and could still send an answer without a push. After the wait nobody would hear it. The check for accounts above the ceiling comes after the wait, not before.

After a return, the cover starts at `UNCOVERED`.

**The price.** When the link breaks, big payments wait until the record says `UNCOVERED`, about 1.5 seconds. The network's next try goes through. Small payments notice nothing.

## 6. When the backup says yes

In one transaction, with the account row locked:

1. If this bank has answered this payment ID, repeat that answer. If only the main bank has, repeat that one, but a yes only if the known balance still covers the backup's own approvals.
2. If the account is unknown or frozen, say no. This no gets a number too, because the main bank may have said yes to an earlier try that nobody heard.
3. `available` = last known balance − own approvals that are not inside that balance yet.
4. Yes, if the amount fits into `available`. If the takeover was not covered, this account's approvals must also stay within the ceiling.
5. Save the decision with the account's next number: 1, 2, 3 …

For step 3, each update carries `mergedUpTo`: the last decision number that is already inside its balance. Without it, merged payments would be subtracted twice. A payment belongs to the number that decided it first, so a repeated yes does not subtract it again.

**Why a known yes is checked again in step 1.** The main bank saves a yes for ₹50,000, holds it, and crashes. The backup does not know, and approves other payments for the same ₹50,000. Then the main bank comes back, and its late update brings that yes. The shop tries again. Repeating the yes would spend the money twice, with no limit at all. So the backup says no. This is safe: a shop that tries again has not heard the yes, and in the merge the newer try gives the money back. The first design did not check, and 2 of 100,000 simulated runs showed it ([ADR-014](adr/ADR-014-check-a-known-yes.md)).

### Why no account can go below −ceiling

**Covered.** The true balance is at least the known balance minus the unseen spending, which is at most the ceiling. The backup approves at most the known balance. So the result is at least −ceiling. An update that arrives later can only lower the known balance, and a yes that it brings is repeated only if it still fits.

**Not covered.** The main bank never approves more than its own balance. The backup approves at most the ceiling. So the result is again at least −ceiling.

**After several outages.** The amount counted against the ceiling goes back to zero only when the backup receives a balance that contains all its decisions. Until then, a second outage continues with what is left. An account that is already below zero is known to be below zero, and gets a no.

None of this depends on clocks. Even if a switch went wrong, each bank would still keep its own rule.

**What is not prevented:** money that is overspent within the ceiling. Such accounts are listed for a person.

## 7. The merge

The merge service reads decisions in number order for each account and asks the main bank to apply them. The main bank applies number 5 only after number 4, in one transaction with the ledger. Repeating a request changes nothing.

### Which answer counts

> **The answer to the newest try counts. A cancellation always counts.**

| Main bank has | Backup has | Result |
|---|---|---|
| Nothing | Yes or no | Take over the backup's answer |
| An answer to an older try | Another answer to a newer try | Take over the backup's answer, give or take the money |
| An answer to a newer try | Another answer to an older try | Keep the main bank's answer |
| The same answer | The same answer | Count once |
| Cancelled | Anything | Stays cancelled |
| Anything | Cancelled | Cancelled. An unknown ID is remembered, so a late copy is refused |
| The same ID with another amount or account | Anything | Change nothing, open a case |

Two equal try numbers in both banks cannot happen, because a router sends each try to one bank, once. If it does happen, a case is opened.

**Why not simply believe the backup?** Because a try can be slow. Try 1 gets stuck somewhere in the network. Try 2 reaches the main bank, and the shop hears yes. The main bank crashes, the backup takes over, and now try 1 arrives there. The backup says no, and nobody listens. Believing the backup would give the money back for a payment that the shop was told is fine. The first draft of this design had that mistake, and the model found it.

For the same reason, a bank that repeats an old answer **saves the new try number first** (FR-3). In the backup, this is a new numbered decision with the same answer.

### When is the merge complete?

When the backup closes its gate, it writes a summary: last number per account, and count and sum for each kind of decision. The return continues only if the main bank has the same. An account whose last decisions are missing cannot be overlooked that way.

### What is left for a person

- Payments that the backup approved on an account that the main bank had frozen. They stay, because the shop was told yes.
- Accounts below zero.
- Contradictory data.

After the merge, an account is frozen if either bank froze it.

## 8. Transactions and locks

| Step | In one transaction | Lock |
|---|---|---|
| Main bank decides | Payment, balance, `spent`, ledger, update | Account row |
| Update confirmed | `seen` = the larger of both values | Account row |
| Backup stores an update | Balance, freeze, known answer, perhaps the used ceiling | Account row |
| Backup decides | Gate check, decision, used ceiling | Shared advisory lock for the gate, then account row |
| Backup closes | Gate, summary | Exclusive advisory lock for the gate |
| Main bank applies a decision | Payment, balance, ledger, `merged_up_to`, update | Account row |

No transaction is open during a call to another service. A held payment is saved first, then pushed, then answered. The gate uses an advisory lock because a shared row lock on one row, taken by every payment, gets slow under load.

## 9. Inside the code

```text
stepney-contract    messages between services (Protocol Buffers)
stepney-permit      the record, permissions, etcd access
stepney-router      stepney-referee      stepney-merge
stepney-main        stepney-backup
stepney-sim         seeded simulation, comparison, and the simulator as a program
stepney-system      tests of the whole system
```

- Each service keeps its rules in a package `rules`, and the shared ones are in `stepney-permit`: plain Java, time as a parameter, no framework. An architecture test checks this. The seeded simulation runs exactly these classes.
- The two banks share only `stepney-contract` and `stepney-permit`. The build fails if one depends on the other, directly or through a third module (NFR-10). They do share Java, Spring Boot and PostgreSQL, so a bug in one of those could stop both.

| Part | Choice |
|---|---|
| Language | Java 25, Spring Boot, Gradle |
| Between services | gRPC, with its automatic retries switched off |
| For people | REST on the referee, one live page |
| Storage | PostgreSQL for each bank, plain SQL, Flyway |
| Agreement | etcd, three nodes |
| Watching | Prometheus and Grafana |

There is no message broker. [ADR-008](adr/ADR-008-updates-over-grpc.md) says why.

## 10. Limits we know

- **A virtual machine that is suspended** may stop its timer too. A router in it could trust an old permission for a moment. The main bank's own permission would then usually stop it, and G2 holds anyway.
- **While uncovered, Stepney is no better than a simple limit.** It refuses good payments above the ceiling. A long broken link just before a crash is the bad case.
- **If the backup's database is lost during an outage, its decisions are lost** (A1).
- **About nine seconds without answers** is the price of a switch that does not need the crashed side to cooperate.
- **One machine.** Three etcd nodes on one laptop show how the software behaves, not that three buildings fail independently.

## 11. Open questions

| # | Question | Answered in |
|---|---|---|
| 1 | Does a garbage collection pause come near 3 s under load? An etcd leader change does not ([below](#what-a-leader-change-costs)) | M11 |
| 2 | How many payments are really held when updates arrive in milliseconds? | M5, [E3](08-experiments.md#e3-the-price-on-a-normal-day) |
| 3 | If both routers confirm that they have stopped, the first 3 s of the wait are not needed. Is the gain worth another step to get right? | After M7, with numbers |

### What a leader change costs

While etcd has no leader, nobody can read the record, and permissions get shorter. Measured on one laptop on 2027-01-02, with the leader first frozen and then killed, three runs each:

| etcd waits before it chooses a new leader | Shortest permission left, of 3,000 ms |
|---|---:|
| 1,000 ms (its default) | 1,152 · 835 · 1,518 ms |
| **500 ms, heartbeat 50 ms** | 1,864 · 1,839 · 1,993 ms |

No payment noticed any of this. But 835 ms is a thin margin, so Stepney runs etcd with the shorter time. This fits nodes that are close to each other. Between distant cities, a slow line could look like a dead leader.
