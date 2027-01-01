# ADR-012: Whole paise, plain SQL, platform threads

**Status:** Accepted · **Date:** 2027-01-01

## Context

Three choices that affect every service, and that have gone wrong elsewhere.

## Decision

| Choice | Instead of | Why |
|---|---|---|
| Money as a whole number of paise, in its own type | Decimal numbers | No rounding, and money cannot be mixed up with other numbers |
| Plain SQL | An object mapper | Locks and their order are the heart of this design, and must be visible |
| Platform threads | Virtual threads | The number of payments at once is small. With virtual threads, a library that blocks at the wrong place can stop a whole service, and a frozen service is exactly what this project must be able to judge |

## Consequences

- A little more code for reading rows.
- Each pool has a fixed size, and a full pool says "no answer" at once.

**We would reconsider** virtual threads if a load test were limited by the number of threads.
