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

## 2. The experiments

Each has a prediction, written before measuring. Results are added below it, and a wrong prediction stays.

### E1. The four designs, with the real rules

The comparison again, with the Java rule classes in the seeded simulation. One thing changes at a time: ceiling, age of updates, share of customers short of money, length of the outage, **and the share of time in which the link is broken**.

**Prediction:** Stepney saves at least 99% while covered and is never worse than C. With the link broken all the time, both are equal.

**Decides:** whether the project goes on ([plan](12-implementation-plan.md#stop-and-decide)).

**Result (M2, 2027-01-01).** `./gradlew :stepney-sim:compare` replays 200 invented outages for each row in about 90 seconds. All designs use the real rule classes and get the same customers, payments and broken links.

| Design | What the backup knows | Its limit |
|---|---|---|
| **A** | Nothing | ₹500 |
| **B** | An old balance | None |
| **C** | An old balance | The ceiling |
| **Stepney** | A balance that misses at most the ceiling, if covered | None if covered, otherwise the ceiling |

Each cell shows **good payments saved / overspent in total / worst account of all 200 outages**. "Held" is the share of normal payments that wait for the backup in Stepney. Unless the row says otherwise: ceiling ₹2,000, updates 1 second old, 5% of customers short of money, 10 minutes of outage, link works.

The 20 people who abuse the gap are smarter than in the early estimate. They empty an account of ₹50,000 just before the crash, and then try ₹50,000, the ceiling, and ₹500.

| Time with a broken link | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| 0% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 94.6% / ₹40,010 / ₹2,000 | 100.0% / ₹7 / ₹274 | 4.1% |
| 1% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,066 / ₹50,000 | 94.6% / ₹40,048 / ₹2,000 | 99.9% / ₹1,044 / ₹2,000 | 4.0% |
| 5% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,055 / ₹50,000 | 94.6% / ₹40,031 / ₹2,000 | 99.8% / ₹1,227 / ₹2,000 | 3.9% |
| 20% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,263 / ₹50,000 | 94.6% / ₹40,216 / ₹2,000 | 98.9% / ₹7,416 / ₹2,000 | 3.2% |
| 50% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,749 / ₹50,000 | 94.6% / ₹40,535 / ₹2,000 | 97.5% / ₹16,132 / ₹2,000 | 2.1% |
| 100% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,018,529 / ₹50,000 | 94.6% / ₹53,535 / ₹2,000 | 94.6% / ₹53,535 / ₹2,000 | 0.0% |

| Link breaks before the crash | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| 1 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,031 / ₹50,000 | 94.6% / ₹40,026 / ₹2,000 | 100.0% / ₹22 / ₹691 | 4.1% |
| 10 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,225 / ₹50,000 | 94.6% / ₹40,189 / ₹2,000 | 94.6% / ₹40,186 / ₹2,000 | 3.9% |
| 300 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,008,549 / ₹50,000 | 94.6% / ₹46,357 / ₹2,000 | 94.6% / ₹46,357 / ₹2,000 | 2.0% |

| Length of the outage | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| 1 min | 68.2% / ₹12,034 / ₹500 | 100.0% / ₹1,000,001 / ₹50,000 | 95.8% / ₹40,001 / ₹2,000 | 100.0% / ₹1 / ₹119 | 4.1% |
| 10 min | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 94.6% / ₹40,010 / ₹2,000 | 100.0% / ₹7 / ₹274 | 4.1% |
| 60 min | 45.9% / ₹100,744 / ₹500 | 100.0% / ₹1,000,294 / ₹50,000 | 83.5% / ₹40,153 / ₹2,000 | 100.0% / ₹221 / ₹1,867 | 4.1% |

| Ceiling | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| ₹500 | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 64.0% / ₹10,003 / ₹500 | 100.0% / ₹5 / ₹274 | 31.3% |
| ₹1,000 | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 83.2% / ₹20,007 / ₹1,000 | 100.0% / ₹7 / ₹274 | 13.2% |
| ₹2,000 | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 94.6% / ₹40,010 / ₹2,000 | 100.0% / ₹7 / ₹274 | 4.1% |
| ₹5,000 | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 99.4% / ₹100,016 / ₹5,000 | 100.0% / ₹10 / ₹629 | 0.6% |
| ₹10,000 | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 99.9% / ₹200,016 / ₹10,000 | 100.0% / ₹16 / ₹1,130 | 0.2% |

| Age of the updates | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| 0.1 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,001 / ₹50,000 | 94.6% / ₹40,001 / ₹2,000 | 100.0% / ₹1 / ₹120 | 4.1% |
| 1.0 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 94.6% / ₹40,010 / ₹2,000 | 100.0% / ₹7 / ₹274 | 4.1% |
| 10.0 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,207 / ₹50,000 | 94.6% / ₹40,172 / ₹2,000 | 100.0% / ₹163 / ₹746 | 4.1% |
| 60.0 s | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,001,509 / ₹50,000 | 94.6% / ₹41,175 / ₹2,000 | 100.0% / ₹1,186 / ₹1,570 | 4.3% |

| Customers short of money | A | B | C | Stepney | Held |
|---|---:|---:|---:|---:|---:|
| 1% | 63.5% / ₹14,477 / ₹500 | 100.0% / ₹1,000,011 / ₹50,000 | 94.5% / ₹40,005 / ₹2,000 | 100.0% / ₹2 / ₹225 | 4.2% |
| 5% | 64.0% / ₹29,701 / ₹500 | 100.0% / ₹1,000,016 / ₹50,000 | 94.6% / ₹40,010 / ₹2,000 | 100.0% / ₹7 / ₹274 | 4.1% |
| 20% | 66.2% / ₹87,314 / ₹500 | 100.0% / ₹1,000,042 / ₹50,000 | 95.1% / ₹40,036 / ₹2,000 | 100.0% / ₹33 / ₹850 | 3.7% |
| 50% | 72.0% / ₹202,070 / ₹500 | 100.0% / ₹1,000,093 / ₹50,000 | 96.3% / ₹40,093 / ₹2,000 | 100.0% / ₹90 / ₹850 | 2.8% |

**What this says**

- The prediction was right: 100.0% saved while covered, never worse than C, and equal to C with a link that never works.
- **The limit in C is also an invitation.** Everybody who knows it can take ₹2,000, so 20 people cost ₹40,000 in each outage. Against a covered backup they get nothing.
- **C forces a choice.** A higher ceiling refuses less and loses more: 99.4% at ₹5,000, for ₹100,016. In Stepney a higher ceiling only means that fewer payments are held.
- **The bad case is real.** The comparison assumes 1.5 seconds from a broken link to a record that says `UNCOVERED`. If the crash comes later than that, Stepney is exactly as good as C. A failure that takes the whole data centre step by step looks like that.
- With a link that is broken 5% of the time, few of the 200 outages are uncovered, so the numbers of the rows 1% and 5% depend on a handful of them.

**What it does not say.** The customers are invented. The seconds of the takeover are left out, because every design loses them. Held payments are counted here and not timed, which is E3.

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
