# Stepney

**A small backup bank.** When the main bank stops, it takes over within seconds. When the main bank returns, the books are right.

A *stepney* is a car's spare wheel in India: smaller than the real one, but it keeps you moving.

> **Status: at the beginning.** The documents are complete, a small model has tested the idea, and the rules are written and tested in plain Java. The services are not built yet: the [plan](docs/12-implementation-plan.md) shows what is done. Times and speeds are targets, not measurements.

## The problem

Riya has ₹50,000 and spends all of it. The bank stops before its backup hears of that. Now she tries to spend it again.

A backup that trusts its old balance loses ₹50,000. A backup with a small safety limit is safe, but also refuses customers who have the money.

## The idea

1. **Limit what the backup has not seen, in rupees.** Small payments are answered at once. Before a big one gets its yes, the backup must have stored it. So the backup is never wrong by more than ₹2,000 for an account, and can use the whole balance.
2. **Only one bank is heard.** The right to answer runs out by itself, and the backup starts only when no late answer can reach a shop, even if the old bank was frozen and wakes up.
3. **The newest try counts.** If both banks answered the same payment, the books follow the answer that the shop listened to.
4. **Falling back is written down first.** If the backup cannot be reached, the main bank goes on, but only after the shared record says so. The backup then uses the small limit.

## Is it better than something simpler?

An early estimate with invented customers, for an outage of ten minutes. Some of them try to spend their money twice on purpose:

| Backup | Good payments saved | Worst account overspent by |
|---|---:|---:|
| Fixed ₹500, balance unknown | 64% | ₹458 |
| Trusts its old balance | 100% | ₹50,000 |
| Old balance and a limit of ₹2,000 | 95% | ₹1,880 |
| **Stepney** | 100% | ₹274 |

The price is that about 5% of normal payments wait until the backup has stored them. If the link between the banks was already broken before the crash, Stepney is no better than the third row. The [experiments](docs/08-experiments.md) say how this was computed.

## Does it hold?

In a model with crashes, freezes, broken links and messages that are 15 seconds late, 6,000 runs kept every guarantee. Removing one safety rule at a time broke them in 11 of 12 cases. The [test plan](docs/07-test-plan.md#4-planted-mistakes) shows the twelfth and what we do about it.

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

## Try the model

You need only Python 3:

```bash
cd docs/model
python switchover_model.py full 0 200       # the design
python switchover_model.py nohold+ 0 200    # the same without one safety rule
python compare_designs.py                   # the comparison
```

## Build it

You need Git and any JDK from 17 on. Gradle downloads JDK 25 if it is missing.

```bash
./gradlew build            # all checks and tests
./gradlew spotlessApply    # formats the code
```

## Documents

Start with [docs/00-start-here.md](docs/00-start-here.md). The most useful ones: [design](docs/03-design.md), [failure modes](docs/06-failure-modes.md), [decision records](docs/adr/README.md).

## Not for real money

This is a learning project. Banks, payments and customers are simulated. It is not certified for anything.

## Contributing and licence

See [CONTRIBUTING.md](CONTRIBUTING.md). Licensed under the [Apache License 2.0](LICENSE).
