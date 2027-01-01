# 08 · Experiments

> Is Stepney better than something simpler? What does it cost? Results will be published even where a simpler design wins.

## 1. Early estimate

Before any Java, two small Python programs tried the idea. They are not product code.

### Do the rules hold?

[switchover_model.py](model/switchover_model.py) plays 260 payments and two outages in each run, with crashes, freezes, false alarms, broken links, messages up to 15 seconds late, tries, and cancellations.

| Design | Runs | Runs with a broken guarantee |
|---|---:|---:|
| Full design, normal setting | 3,000 | 0 |
| Full design, harsh setting | 3,000 | 0 |
| One safety rule removed | 1,000 each | see the [table](07-test-plan.md#4-planted-mistakes) |

Repeat it with `python switchover_model.py full 0 200` and `python switchover_model.py nohold+ 0 200`. 200 runs take about ten seconds.

It changed the design twice:

1. **"The backup's answer is always the newer one" was wrong.** With messages up to 15 seconds late, 5 of 400 runs ended with wrong books. Now the newest try counts.
2. **The used ceiling must not be reset when the merge ends,** but when the backup has received the new balance.

Not covered: two amounts for one payment ID, frozen accounts, stopping the referee, real databases and networks.

### Is the ceiling on unseen spending worth it?

[compare_designs.py](model/compare_designs.py) replays one outage against four designs: 20,000 customers, one payment per customer every 15 minutes, a median payment of ₹300. 20 customers know about the gap. They empty an account of ₹50,000 just before the crash and try the same again during the outage.

| | Saves of all good payments | Overspent in total | Worst account |
|---|---:|---:|---:|
| **A** Fixed ₹500 per account, balance unknown | 64.0% | ₹23,927 | ₹458 |
| **B** Trust the old balance | 100.0% | ₹501,161 | ₹50,000 |
| **C** Old balance and a limit of ₹2,000 | 94.8% | ₹3,379 | ₹1,880 |
| **Stepney,** ceiling ₹2,000 | 100.0% | ₹846 | ₹274 |

Outage of 10 minutes, updates 60 seconds late, 5% of customers short of money. Average of three runs, worst account of all three.

| Length of the outage | C saves | Stepney saves |
|---|---:|---:|
| 1 minute | 96.0% | 100.0% |
| 10 minutes | 94.8% | 100.0% |
| 60 minutes | 83.5% | 100.0% |

The price: about 5% of normal payments are held until the backup has stored them. With a ceiling of ₹1,000 it is 14%, with ₹5,000 it is 1%.

**How to read this**

- Customers and payments are invented. Only the comparison means something.
- Seconds without any bank are not included. Every design loses those.
- **Without the 20 people who abuse the gap, B is nearly as good.** It overspends ₹1,161 in total. Stepney's gain over B is a promise about the worst case, not about the average.
- **The link between the banks works in this estimate.** If it was broken before the crash, Stepney behaves like C.

## 2. Planned experiments

Each has a prediction, written before measuring. Results are added below it, and a wrong prediction stays.

### E1. The four designs, with the real rules

The comparison again, with the Java rule classes in the seeded simulation. One thing changes at a time: ceiling, age of updates, share of customers short of money, length of the outage, **and the share of time in which the link is broken**.

**Prediction:** Stepney saves at least 99% while covered and is never worse than C. With the link broken all the time, both are equal.

**Decides:** whether the project goes on ([plan](12-implementation-plan.md#stop-and-decide)).

### E2. Time without answers

100 takeovers on the real system for each of: crash, freeze, cut link. Measured from the failure to the first answer of the backup that a shop hears.

**Prediction:** median about 9 s, all below 10 s. Detecting and waiting are nearly the whole of it.

### E3. The price on a normal day

Payments at 50, 100, 200, 400 and 800 per second. Share of held payments, and p50 and p99 for held and other payments. Then the same with holding switched off.

**Prediction:** holding adds less than 10 ms to the held payments and nothing to the others.

### E4. The merge

10, 30 and 60 minutes of outage at 50 payments per second. Time to catch up while the backup still works, and length of the pause during the return.

**Prediction:** 30,000 decisions in under 30 s. The pause is about 3 s, and 2.5 s of that is the fixed wait.

### E5. Safety under random failures

200 runs of the [whole system](07-test-plan.md#6-whole-system-m9).

**Prediction:** some of the first runs will fail, and the reasons will be more interesting than the final zero. Each one is described here.

## 3. Rules for measuring

- The load comes from a separate process with a fixed rate. It does not slow down when the system does.
- Each number has its command, commit, machine and date.
- Warm-up is not counted, and its length is stated.
- Results on a laptop are never called production numbers.
