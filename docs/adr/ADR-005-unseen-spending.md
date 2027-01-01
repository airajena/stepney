# ADR-005: Limit what the backup has not seen, in rupees

**Status:** Accepted · **Date:** 2027-01-01

## Context

The backup is always a little behind. How much can go wrong must have a limit.

## Options

| Option | For | Against |
|---|---|---|
| Trust the old balance | Saves every good payment | No limit. An account can be emptied twice |
| A spending limit in the backup | Simple, always safe | Refuses customers who have the money: 5% in ten minutes, 16% in an hour ([estimate](../08-experiments.md#is-the-ceiling-on-unseen-spending-worth-it)) |
| Save every payment in both banks first | Nothing unseen | Every payment waits, and either side failing stops everything |
| **Hold an answer only when the unseen amount would pass the ceiling** | Saves every good payment and has a limit. Most payments do not wait | More to get right: counters, a push, and what to do when the backup is gone ([ADR-006](ADR-006-cover.md)) |

## Decision

The main bank sends a yes only if the unseen spending of the account, with this payment, is within ₹2,000. Otherwise it pushes the update first.

## Consequences

- In the estimate, 100% of good payments are saved and about 5% of normal payments wait a few milliseconds.
- The **answer** is held, not the payment. A crash in between leaves a payment that nobody heard of, and the merge settles it.
- The ceiling turns a question of time into a question of money, which a risk manager can answer.

**We would reconsider if** the held payments were noticeably slower on the real system (E3).
