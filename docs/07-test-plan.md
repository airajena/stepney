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
| G1 | No heard answer carries an older term than one heard before it |
| G2 | The lowest balance of each account, after each merge, is not below −ceiling |
| G3, G5 | A payment is in the books as paid exactly if the last word was yes |
| G4 | Balance = opening balance − all paid payments, for each account |
| G6 | Database rights and triggers. A hash of old ledger rows does not change |

## 3. Rules and simulation (M1, M2)

1. Every row of the merge table, with both orders of arrival.
2. Every phase and cover with every possible request to change it. Anything not in the two state diagrams is refused.
3. The ceiling: for any list of payments and confirmations, the sum of approvals that left and are not confirmed is never above it.
4. The simulation runs the real rule classes of all services on a fake clock. Freezes can fall **between any two steps**, above all between a check and the action after it.
5. Messages can take 15 seconds. The model found one mistake only because of that.
6. A failure prints its seed, and the seed repeats the run with a full log. A seed that found a real bug stays in the build.

### Sequences written by hand

Random runs hit some cases too rarely. These are written out step by step:

- Try 1 is stuck, try 2 gets a repeated yes from the main bank, a crash follows, try 1 arrives at the backup. The bank must have saved try 2.
- A copy reads `UNCOVERED`, freezes, the record goes to `COVERED`, the copy wakes up and answers.
- The referee stops in the middle of `TO_MAIN`, and the next one must not open the backup by mistake.

## 4. Planted mistakes

A test suite that never fails proves nothing. Each mistake can be switched on in a test, and must be caught. The last column shows what the [early model](08-experiments.md#1-early-estimate) found in 1,000 runs each.

| Mistake | Breaks | Caught by the model |
|---|---|---:|
| Open the backup without the wait | G1 | 308 |
| Open the main bank without the wait | G1 | 540 |
| Answer a big payment before the backup has stored it | G2 | 212 |
| No limit in an uncovered backup | G2 | 73 |
| `COVERED` again without the wait | G2 | 33 |
| Stop holding answers without changing the record | G2 | 3 |
| Reset the used ceiling when the merge ends | G2 | 1 |
| Apply a decision twice | G4 | 1,000 |
| Forget a cancellation of an unknown payment | G5 | 140 |
| Always believe the backup | G5 | 8 |
| Keep a yes although the shop was told no | G5 | 3 |
| Repeat an answer without saving the new try | G5 | **0** |

The last row is why the sequences in section 3 exist. The mistake is real on paper, but 1,000 random runs did not hit it. Rows with 1, 3 or 8 show that dozens of runs are far too few.

Mistakes are planted through test-only classes, never through a switch in production code.

## 5. Database and etcd (M3 to M8)

| Race or failure | Must hold |
|---|---|
| 50 payments at once on an account with money for 10 | Exactly 10 get a yes |
| 200 small payments at once near the ceiling | Unseen and heard together never above it |
| Two equal tries at once at two copies | One payment |
| Gate closes while 20 payments are being decided | Each is either in the summary or refused |
| Two referees, one switch | One term |
| The etcd leader stops | No permission runs out |
| The ledger is changed by hand | Refused by the database |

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
