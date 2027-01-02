# Stepney

**A small backup bank.** When the main bank stops, it takes over within seconds. When the main bank returns, the books are right.

A *stepney* is a car's spare wheel in India: smaller than the real one, but it keeps you moving.

> **Status: being built.** The rules are written in plain Java and hold in 100,000 simulated runs. Router and referee run with a real etcd, and the switch works between two dummy banks. The main bank keeps accounts and a ledger in PostgreSQL. The backup bank is not built yet: the [plan](docs/12-implementation-plan.md) shows what is done. Times and speeds are targets, unless a date stands next to them.

## The problem

Riya has ₹50,000 and spends all of it. The bank stops before its backup hears of that. Now she tries to spend it again.

A backup that trusts its old balance loses ₹50,000. A backup with a small safety limit is safe, but also refuses customers who have the money.

## The idea

1. **Limit what the backup has not seen, in rupees.** Small payments are answered at once. Before a big one gets its yes, the backup must have stored it. So the backup is never wrong by more than ₹2,000 for an account, and can use the whole balance.
2. **Only one bank is heard.** The right to answer runs out by itself, and the backup starts only when no late answer can reach a shop, even if the old bank was frozen and wakes up.
3. **The newest try counts.** If both banks answered the same payment, the books follow the answer that the shop listened to.
4. **Falling back is written down first.** If the backup cannot be reached, the main bank goes on, but only after the shared record says so. The backup then uses the small limit.

## Is it better than something simpler?

200 simulated outages of ten minutes, with invented customers. 20 of them know about the gap and try to spend their money twice:

| Backup | Good payments saved | Overspent per outage | Worst account |
|---|---:|---:|---:|
| Fixed ₹500, balance unknown | 64.0% | ₹29,701 | ₹500 |
| Trusts its old balance | 100.0% | ₹1,000,016 | ₹50,000 |
| Old balance and a limit of ₹2,000 | 94.6% | ₹40,010 | ₹2,000 |
| **Stepney** | 100.0% | ₹7 | ₹274 |
| **Stepney,** link broken before the crash | 94.6% | ₹40,186 | ₹2,000 |

The price is that about 4% of normal payments wait until the backup has stored them. The last row is the honest one: without a working link, Stepney is only as good as the simple limit. The [experiments](docs/08-experiments.md#e1-the-four-designs-with-the-real-rules) show more cases.

## Does it hold?

The real rule classes run on a simulated clock, with crashes, freezes, broken links and messages that are 15 seconds late. 100,000 runs kept every guarantee. Then one rule at a time is broken on purpose, and the tests must notice: they catch [all 14 mistakes](docs/07-test-plan.md#4-planted-mistakes).

On the way, the simulation found two mistakes in the design itself. One of them appeared in [2 of 100,000 runs](docs/adr/ADR-014-check-a-known-yes.md) and could have promised ₹50,000 twice.

The switch is also tested with real services and three real etcd nodes. A bank freezes for 20 seconds just before it answers. When it wakes up, the backup is active, and [no shop hears the old answers](docs/12-implementation-plan.md#m3-record-permission-referee-router). Without the wait, one does.

## How it is built

```mermaid
flowchart LR
    NET[Payment network<br/>simulator] --> RT[Router]
    RT -->|normal day| MB[Main bank]
    RT -->|outage| BB[Backup bank]
    MB -->|updates| BB
    BB -->|decisions| MG[Merge]
    MG --> MB
    REF[Referee] <--> E[(etcd)]
    E -.->|who may answer| RT
```

Java 25 · Spring Boot · gRPC · PostgreSQL · etcd · Docker · Prometheus

## Try it

You need Git and any JDK from 17 on. Gradle downloads JDK 25 if it is missing. The tests with a real etcd need Docker, and are skipped without it on Windows and macOS.

```bash
./gradlew build                                           # all checks and tests
./gradlew :stepney-sim:simulate --args="--seed 42"        # one run, event by event
./gradlew :stepney-sim:simulate --args="--seeds 10000"    # many runs, in seconds
./gradlew :stepney-sim:compare                            # the table above, and more
```

## Documents

Start with [docs/00-start-here.md](docs/00-start-here.md). The most useful ones: [design](docs/03-design.md), [failure modes](docs/06-failure-modes.md), [decision records](docs/adr/README.md).

## Not for real money

This is a learning project. Banks, payments and customers are simulated. It is not certified for anything.

## Contributing and licence

See [CONTRIBUTING.md](CONTRIBUTING.md). Licensed under the [Apache License 2.0](LICENSE).
