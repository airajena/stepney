# 07 · Test plan

> How we prove that Stepney keeps its guarantees, and how we make sure that the tests themselves are good.

## 1. Levels

| Level | Question | Tool | Runs |
|---|---|---|---|
| Rules | Is every combination right? | JUnit | Every build, seconds |
| Properties | Does it hold for cases nobody thought of? | jqwik | Every build |
| Simulation | Does it hold in long, strange histories? | Own single-thread scheduler | 10,000 seeds per build, 100,000 on demand |
| Database | Do SQL, constraints and locks work? | Testcontainers | Every build |
| etcd | Do permission and switch work with the real thing? | Testcontainers, three nodes | Every build |
| Whole system | Does it survive real kills, freezes and broken links? | Real processes, own network links | 10 runs in CI, 200 on demand |

## 2. Independence

A checker that shares code with the thing it checks can be wrong in the same way. Therefore:

- The simulator keeps its own record of **every answer a shop heard**. That record is the answer key.
- The checker reads only the answer key and the main bank's ledger. It uses no rule of either bank. An architecture test enforces this.
- Expected values in rule tests are written by hand from the tables in the [design](03-design.md).

| Guarantee | How it is checked |
|---|---|
| G1 | Each heard answer comes from the bank that was open at that moment, or open last |
| G2 | At no moment have shops heard yes for more than the opening balance of an account plus the largest ceiling of the run |
| G3, G5 | A payment is in the books as paid exactly if the last word was yes. A missing yes is G3 if the backup said it, otherwise G5 |
| G4 | No payment took its amount more than once, and balance = opening balance − all ledger entries, for each account |
| G6 | Database rights and triggers. A hash of old ledger rows does not change |

## 3. Rules and simulation (M1, M2)

1. Every row of the merge table, with both orders of arrival.
2. Every phase and cover with every possible request to change it. Anything not in the two state diagrams is refused.
3. The ceiling: for any list of payments and confirmations, the sum of approvals that left and are not confirmed is never above it.
4. The simulation runs the real rule classes of all services on a fake clock. Freezes can fall **between any two steps**, above all between a check and the action after it.
5. Messages can take 15 seconds. The model found one mistake only because of that.
6. Every second seed is a hard one: the link between the banks breaks just before the crash, flickers, or stays broken, and somebody empties an account before and after it.
7. After the last fault, the system must come to rest: the main bank is open, and no payment is undecided.
8. A failure prints its seed, and the seed repeats the run with a full log. If it was a real mistake, the sequence is written down by hand as a test, because seeds change their meaning when the simulation changes.

### What the simulation found

Result of M2: 100,000 seeds, no broken guarantee, in about three minutes on a laptop with 12 threads (2027-01-01). On the way there it found two mistakes in the design:

| Found by | Mistake | Now |
|---|---|---|
| Almost every run | After a return, the referee saw the silence of the outage and closed the main bank again at once | FR-16 |
| 2 of 100,000 runs | An update that came late made the backup repeat a yes, although it had given the money to somebody else | FR-35, [ADR-014](adr/ADR-014-check-a-known-yes.md) |

**The first clean runs were misleading.** With the first set of random faults, four of the planted mistakes against G2 were never caught in 1,000 runs. Only then were the hard seeds added.

### Sequences written by hand

Random runs hit some cases too rarely. These are written out step by step, in `SequenceTest`. The story is fixed, and the details differ over 200 seeds: which copy gets a message, how long a step takes. The real rules must survive all of them, and the planted mistake must fail in most.

- Try 1 is approved, but its answer is lost. Try 2 is stuck. Try 3 gets the same yes, and the shop hears it. A crash follows, and try 2 arrives at the backup, which says no. The bank must have saved try 3.
- The link breaks, and the main bank crashes before the record says so.
- One copy of the main bank still believes `UNCOVERED` when the record says `COVERED` again.
- An update arrives after the backup has spent the money.
- The return starts while the merge cannot reach the main bank.
- Both referees stop in the middle of `TO_MAIN`, and the next one must not open the backup by mistake.

## 4. Planted mistakes

A test suite that never fails proves nothing. Each mistake replaces one rule in a test, and must be caught. The last two columns show in how many of 1,000 random runs that happens. "By hand" means that a [sequence written by hand](#sequences-written-by-hand) catches it in at least half of its runs.

| Mistake | Breaks | [Early model](08-experiments.md#1-early-estimate) | Simulation | By hand |
|---|---|---:|---:|---|
| Open the backup without the wait | G1 | 308 | 218 | |
| Open the main bank without the wait | G1 | 540 | 56 | |
| Answer a big payment before the backup has stored it | G2 | 212 | 9 | ✅ |
| No limit in an uncovered backup | G2 | 73 | 156 | |
| `COVERED` again without the wait | G2 | 33 | 2 | ✅ |
| Stop holding answers without changing the record | G2 | 3 | 1 | ✅ |
| Reset the used ceiling when the merge ends | G2 | 1 | 17 | |
| Repeat a late yes of the main bank without checking it | G2 | not known | **0** | ✅ |
| Open the main bank without comparing totals | G3 | not tried | **0** | ✅ |
| Apply a decision twice | G4 | 1,000 | 980 | |
| Forget a cancellation of an unknown payment | G5 | 140 | 106 | |
| Always believe the backup | G5 | 8 | 3 | |
| Keep a yes although the shop was told no | G5 | 3 | 17 | |
| Repeat an answer without saving the new try | G5 | **0** | **0** | ✅ |

`./gradlew :stepney-sim:mistakes` prints the fourth column. Mistakes without a sequence must be caught within the 10,000 seeds of each build. Rows with 0 to 3 show that even thousands of random runs are not enough on their own.

Mistakes are planted through test-only classes, never through a switch in production code.

## 5. Database and etcd (M3 to M8)

The tests of M3 run router, referee and dummy banks, two copies each, against three real etcd nodes in Docker. A dummy bank freezes in the worst place: after it has checked its permission, and before it answers. **The same test without the wait must fail,** and it does: a shop hears the old bank after the new one.

The tests of the main bank (M4) use two copies with one real PostgreSQL. Here, too, mistakes were planted once by hand: without the lock on the account, and without the second attempt after a duplicate ID. The tests caught both.

| Race or failure | Must hold |
|---|---|
| 50 payments at once on an account with money for 10 | Exactly 10 get a yes |
| 200 small payments at once near the ceiling | Unseen and heard together never above it |
| Equal tries at once at two copies | One payment, and the highest try is saved |
| One new ID for two accounts at once | It belongs to one of them, the other one is refused |
| A payment and its cancellation at once | Cancelled, and all money is back |
| 300 payments with repeated tries and cancellations at once | Balance, ledger, and what was heard agree |
| The database is silent | No answer, and never a "no" |
| Gate closes while 20 payments are being decided | Each is either in the summary or refused |
| Two referees, one switch | One term |
| The etcd leader freezes or is killed | No permission runs out |
| A bank fails, or does not answer | The router has sent the try once |
| The ledger is changed by hand, by the service or by the owner | Refused by the database |

## 6. Whole system (M9)

Real services as processes, two copies each, real PostgreSQL and etcd. All links go through a small proxy of our own that can cut, slow down and hold traffic. One run takes about a minute:

1. Traffic starts.
2. Random faults: kill, freeze (`SIGSTOP`), cut a link, slow a link, stop an etcd node. At least one takeover and one return in each run.
3. Everything heals. Cancellations finish, the merge completes.
4. The checker compares the books with the answer key.

Real runs cannot be repeated exactly. Each keeps its seed, its fault list and all logs.

Two planted mistakes run here as well: no wait, and no holding. If the runs do not catch them, the runs are too gentle.

## 7. What the tests do not prove

- Real data centres fail in ways that one laptop cannot show.
- The simulator keeps assumption A3. A real payment network may not.
- Passing runs are evidence. The argument is in the [design](03-design.md#4-the-switches).
