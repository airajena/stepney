# 09 · Simulator

> The simulator plays the customers and the payment network, causes failures, and keeps the answer key. It is not part of Stepney.

## 1. The payment network

It keeps the promises of assumption A3, and nothing more:

- It gives each payment an ID and numbers its tries from 1.
- It waits 2 seconds for an answer, measured on its own clock. A later answer is counted and ignored.
- It listens only to the answer of the newest try.
- After 2 to 6 tries it gives up, sends a cancellation, and repeats that every 2.5 seconds until a bank accepts it.
- It chooses one of the two routers at random.

Each try can be slow, get lost on the way there, or get lost on the way back. In the seeded simulation, about one message in 50 takes between 0.5 and 15 seconds.

## 2. The customers

| Setting | Default | Why it matters |
|---|---|---|
| Accounts | 20,000 | |
| Payments per second | 50 | |
| Amount | Median ₹300, one in ten above ₹1,200 | Decides how many payments are held |
| Short of money | 5% of accounts | If nobody is short of money, every backup looks safe |
| Busy accounts | 10 accounts get 5% of all payments | Finds lock problems |
| People who abuse the gap | 20 | They empty the account just before the crash, and then try the whole amount and each known limit |

These values are invented. Every result names the ones it used.

## 3. Failures

| Failure | Seeded simulation | Real system |
|---|---|---|
| A service copy stops | Yes | Kill the process |
| A copy freezes and wakes up | Yes, between any two steps | `SIGSTOP`, `SIGCONT` |
| A link is cut or slow | Yes | Proxy |
| An etcd node stops | Record cannot be read or written | Stop the container |
| A database restarts | No | Restart the container |
| A try is delayed for a long time | Yes | Proxy |

Freezing needs Linux. On Windows those runs take place in CI.

## 4. The answer key

For each payment: every try with its time, every answer with bank, term and time, whether it was heard, and the last word. It is written to the simulator's own file as things happen, so it survives a crash of everything else.

## 5. How it is used

```bash
./gradlew :stepney-sim:simulate --args="--seed 42"          # one run, event by event
./gradlew :stepney-sim:simulate --args="--seeds 100000"     # the guarantees
./gradlew :stepney-sim:compare                              # the four designs (E1)
./gradlew :stepney-sim:mistakes                             # how often each planted mistake is caught
./gradlew :stepney-sim:network --args="127.0.0.1:7001 50"   # 50 payments a second to running routers
./gradlew :stepney-system:systemTest                        # the real services
```

All but the last one exist. That comes with M9.

`network` is the payment network of section 1 for real services. Until M9 its customers are simple, and it keeps the answer key in memory.

In the seeded simulation there are six ordinary accounts and up to 900 payments in one run, because collisions find mistakes and size does not. The customers of section 2 are used by the comparison.
