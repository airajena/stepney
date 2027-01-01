# 01 · Product requirements

> The problem, who it helps, what is in and out, and how we will know it worked.

## 1. Stepney in one minute

In India, a *stepney* is a car's spare wheel. It is smaller than the real one, but it keeps you moving.

**Stepney is a small backup bank. When the main bank stops, it takes over within seconds and keeps answering payments. When the main bank returns, every payment is handed back and the books are right.**

It is about failover and recovery: who may answer, how wrong the backup can be, and how two sets of books become one again. All banks, customers and money are simulated.

## 2. The problem

Riya is in a shop and pays ₹500. Her bank's systems have just stopped. She has the money, but the payment fails.

This happens to real banks. In October 2023 a cooling fault in one data centre stopped two large banks in Singapore, and about 2.5 million payments and cash withdrawals were not completed. Both banks tested their backup sites every year ([report of the regulator](https://www.mas.gov.sg/news/parliamentary-replies/2023/oral-reply-to-parliamentary-question-onbanking-services-disruption-of-dbs-and-citibank)).

A second copy of the same system does not solve it:

- **The same bug stops both.** One bad payment can crash two copies of the same software.
- **Waiting for both makes it worse.** If every payment must be saved in both places first, then either side failing stops everything.

So the backup must be separate software, and its information is always a little old. That is the hard part.

### The hard part

Riya has ₹1,000 and spends ₹800. The main bank stops before the backup hears of it, so the backup still sees ₹1,000. Now she tries to spend ₹500.

- Say no to everybody, and the backup is useless.
- Say yes, and she has spent ₹1,300 from an account that held ₹1,000.

The usual answer is a small spending limit in the backup. It is safe, but it also refuses customers who have the money. In our [early estimate](08-experiments.md#1-early-estimate), a limit of ₹2,000 refuses 5% of good payments in a ten-minute outage and 16% in an hour.

## 3. The idea

**Limit what the backup has not seen, in rupees, instead of limiting what the customer may spend.**

On a normal day, the main bank answers small payments at once. If the spending that the backup has not seen would pass ₹2,000 for one account, the main bank sends the update first and says yes when the backup has stored it. That takes a few milliseconds.

So at the moment of a crash, the backup's balance for any account is wrong by at most ₹2,000. It can use the whole balance, and the damage still has a ceiling.

If the backup cannot be reached, the main bank must not stop. It first records that the backup is *not covered*, and only then goes on without it. An uncovered backup falls back to the small limit.

Stepney adds two more things to that:

1. **Safe automatic switching.** Once the backup answers, no late answer of the main bank can reach a shop, even if the main bank was frozen and wakes up.
2. **A correct merge.** Every payment counts once and ends the way the shop was told, even when records are late, repeated or contradict each other.

## 4. Who it is for

| User | Needs |
|---|---|
| **Customer** | The payment works during an outage, and the balance is right afterwards |
| **Payment network** | A clear yes or no in time. A simulator plays this part |
| **Engineer on call** | To see which bank is active and why, and to switch by hand |
| **Risk manager** | To choose the ceiling, and to know that it holds |

## 5. What happens

1. **Normal day.** The main bank answers every payment and keeps the backup informed.
2. **Crash.** The referee sees that payments get no answers. It closes the main bank, waits until no old answer can reach a shop, and opens the backup.
3. **Outage.** The backup answers from its own database and numbers every decision.
4. **Merge.** The main bank is back but answers nothing. It takes in the backup's decisions while the backup keeps working.
5. **Return.** An engineer starts it. The backup closes, the last decisions are merged and checked, and the main bank continues.

## 6. Guarantees

| # | Guarantee | In plain words |
|---|---|---|
| **G1** | One bank is heard at a time | After a switch, no answer of the other bank reaches a shop |
| **G2** | Overspending has a ceiling | No account ends below zero by more than the ceiling, also after several outages |
| **G3** | Nothing is lost | Every payment the backup approved is in the main bank's books |
| **G4** | Nothing counts twice | One payment changes the balance once |
| **G5** | The books say what the shop heard | Yes stays yes. No or cancelled takes no money |
| **G6** | History is only added to | A correction is a new entry, never a changed one |

### They hold only if

| # | Assumption |
|---|---|
| **A1** | Saved data survives. Programs, machines and links may fail, but a database keeps what it confirmed. Losing a disk needs a second copy of that database, which is out of scope |
| **A2** | Clocks run at nearly the same speed. They do not have to show the same time |
| **A3** | The payment network ignores an answer after 2 seconds, numbers its tries, and repeats a cancellation until a bank accepts it |
| **A4** | At most one of the three etcd nodes is down. With two down, both banks stop. That costs payments, not correctness |

If an assumption breaks, Stepney promises nothing. [06](06-failure-modes.md) says what happens then.

## 7. In version 1

- A main bank with accounts, payments and a double-entry ledger
- A separate backup bank that shares no payment code with it
- A referee and a router
- The ceiling on unseen spending, and the fallback when the backup is not covered
- Automatic takeover, manual takeover, merge, and return started by a person
- Payments, cancellations, balances, freezing an account
- A simulator that plays customers and payment network, causes failures, and keeps the answer key
- Published measurements, including the ones where a simpler design wins

## 8. Not in version 1

- **Fraud checks.** One balance check is enough to show failover.
- **A voting protocol of our own.** etcd does that part.
- **Loans, cards, interest, logins, an app.**
- **Money coming in during an outage,** such as salaries. The main bank adds it after the return.
- **Moving customers back in small groups.**
- **Two data centres.** Everything runs on one machine, so the tests prove behaviour and not physical independence.
- **Any claim of compliance.** Nothing here is certified.

## 9. Success

| Question | Target |
|---|---|
| Are G1 to G6 kept under random failures? | 0 violations in 200 runs of the real system |
| How fast is the takeover? | First backup answer within 10 s of the crash |
| How many good payments are saved, once the backup is active? | At least 99% while covered |
| What is the worst account? | Never above the ceiling |
| What does a normal day pay for it? | At most 10% of payments wait for the backup, and p99 stays below 100 ms |

Targets are guesses until they are measured. If one changes, [08](08-experiments.md) says why.

## 10. Risks

| Risk | Answer |
|---|---|
| The referee becomes the weak point | It is not needed for payments. Only etcd is, on three nodes. Both cases are tested |
| Switching too easily | Short pauses must not cause a switch ([NFR-6](02-requirements.md#3-how-well)) |
| Too big to finish | Fixed at five services. The simulation comes first, with a [stop-and-decide point](12-implementation-plan.md#stop-and-decide) |
| Invented traffic proves little about real banks | Only comparisons between designs are claimed |
| A backup that is never used is broken when needed | Every night, CI performs a takeover and a return |

## 11. Prior work

A backup that answers payments while a bank is down is an old idea. Card networks have done it for decades, and at least one bank has described a separate small backup bank in public. Stepney does not claim the idea.

Open-source projects such as [cardrail](https://github.com/mightbeanshuu/cardrail) and [railyard](https://github.com/Nalam-Karthik/railyard) answer for a bank inside a card switch. Checking the books against what the shops were told is an idea shared with the second. No code was taken.

Stepney's own focus is the combination of three things: a ceiling on unseen spending, a switch that stays safe when the old bank wakes up late, and a merge that follows the newest try.
