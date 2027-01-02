# 12 · Implementation plan

> In which order Stepney is built, and when each step is done.

## 1. Rules

1. One milestone at a time. Each ends in something that runs.
2. Tests are written together with the code. A requirement is done when a test proves it.
3. Documents change in the same commit as the code.
4. Commits follow [Conventional Commits](https://www.conventionalcommits.org). One commit does one thing, and the build is green after each.
5. The risky part comes first. The switch and the ceiling are tried in the simulation before a bank exists.

## 2. Milestones

| # | Milestone | Status |
|---|---|---|
| — | Documents | ✅ |
| M0 | Build and CI | ✅ |
| M1 | The rules | ✅ |
| M2 | Simulation and comparison | ✅ |
| | **Stop and decide** | ✅ Go on |
| M3 | Record, permission, referee, router | ✅ |
| M4 | Main bank | ✅ |
| M5 | Updates and the ceiling | |
| M6 | Backup bank | |
| M7 | Takeover | |
| M8 | Merge and return | |
| M9 | Whole system under random failures | |
| M10 | Operations, security, live page | |
| M11 | Measurements and version 1.0 | |

### M0. Build and CI

Gradle with several modules, formatting, static checks, null checks, CI, secret scan.

**Done when** a badly formatted file, a compiler warning, a possible null error, and a call from one bank's code to the other each fail the build (NFR-9, NFR-10).

### M1. The rules

Plain Java: the record and its allowed changes, permission, failure detector, holding an answer, backup decision, merge rule.

**Done when** every table and state diagram of the design is a test, and NFR-12 is reached.

### M2. Simulation and comparison

The scheduler, all parts in memory running the real rules, the checker, planted mistakes, and [E1](08-experiments.md#e1-the-four-designs-with-the-real-rules).

**Done when** 100,000 seeds pass, every planted mistake is caught, and E1 is published.

### Stop and decide

Is Stepney clearly better than a backup with old balances and a limit (design C), also when the link is broken part of the time? If yes, go on. If not, write down why, and stop or change the design.

**Answer (2027-01-01): yes, go on.** From [E1](08-experiments.md#e1-the-four-designs-with-the-real-rules):

- Covered, Stepney saves 100% of the good payments. C saves 94.6% in ten minutes and 83.5% in an hour.
- 20 people who abuse the gap cost ₹40,010 in C and ₹7 in Stepney.
- With a link that is broken 20% of the time, Stepney still saves 98.9%.

Against it: if the link breaks seconds before the crash, all the extra work gains nothing over C, and about 4% of normal payments wait on every normal day. E3 must show that this wait is short. If it is not, the question is open again.

### M3. Record, permission, referee, router

Real etcd with three nodes, two dummy banks, a first simulator.

**Done when** a dummy bank that freezes for 20 seconds and wakes up is never heard after the switch, and NFR-7 holds.

**Result (2027-01-02),** with real etcd in Docker on one laptop:

- The backup is heard about 6 seconds after the takeover is asked for. The dummy banks wake up after 20 seconds and send their old answers, and no shop hears one. Without the wait, a shop does hear the old bank.
- The longest time without an answer was 62 ms with a frozen or killed etcd leader, and 104 ms without any referee.
- With two etcd nodes gone, the last answer came after 2.8 seconds at most. Payments continued within 1.3 seconds after one node was back.

### M4. Main bank

Accounts, payments, cancellations, freeze, ledger.

**Done when** FR-1 to FR-6 pass on a real PostgreSQL, including the races.

**Result (2027-01-02):** they do for the main bank, with two copies on one database. The backup's half of FR-2, FR-4 and FR-6 follows in M6. Until M5 nothing is pushed to a backup, so a yes above the ceiling never leaves while the record says `COVERED`. Nothing sets that yet.

### M5. Updates and the ceiling

Outbox, background sending, direct push, held answers, cover.

**Done when** killing the main bank at any point never leaves a heard and unseen amount above the ceiling, and a dead backup slows payments only once.

### M6. Backup bank

Known balances, decisions, used ceiling, gate.

**Done when** FR-30 to FR-35 pass on a real PostgreSQL.

### M7. Takeover

Detector, automatic and manual switch. [E2](08-experiments.md#e2-time-without-answers).

**Done when** killing the main bank while payments run leads to answers from the backup within 10 seconds, and a pause of 2 seconds does not.

### M8. Merge and return

Applying decisions, totals, return, cases, explanation of a payment. [E4](08-experiments.md#e4-the-merge).

**Done when** this story runs end to end: crash, takeover, outage, merge, return, and books equal to the answer key.

### M9. Whole system under random failures

**Done when** 200 runs end without a violation, and both planted mistakes are caught (NFR-1).

### M10. Operations, security, live page

Measurements, dashboard, alerts, practice day, security review, and one page that shows a takeover as it happens.

**Done when** every alert has fired on purpose, and the security review has no open point except S4.

### M11. Measurements and version 1.0

[E3](08-experiments.md#e3-the-price-on-a-normal-day), final results, README, tag `v1.0.0`.

## 3. If time runs short

Cut in this order: live page, changing the ceiling, dashboard. Never cut the simulation, the comparison with the simpler designs, or the planted mistakes.

## 4. After version 1

Only with numbers that ask for it: a shorter wait when both routers confirm, a limit for the sum over all accounts, moving customers back in small groups, money coming in during an outage.
