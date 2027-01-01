# ADR-003: Permission that runs out, and a wait

**Status:** Accepted · **Date:** 2027-01-01

## Context

The main bank may be dead, slow or frozen. From outside this looks the same. A frozen bank can wake up and answer.

## Options

| Option | For | Against |
|---|---|---|
| A lock or lease alone | Simple | A frozen owner still acts after it has lost the lock |
| Switch off the old machine | The strongest answer | Needs control over hardware, and that can fail too |
| A number with each write that the database checks | Stops late writes | Needs the main bank's database, which may be what has failed |
| **Permission that runs out, then wait until no answer can be heard** | Needs nothing from the failed side | Costs 5.5 seconds |

## Decision

Permissions last 3 seconds. The referee waits for permission, answer deadline and margin before it opens the other bank.

## Consequences

- The argument for safety needs only the routers' timers and the network's deadline, not the main bank ([design §4](../03-design.md#4-the-switches)).
- Takeover takes about nine seconds, and more than half of that is the wait.
- It depends on the network ignoring late answers (A3).

**We would reconsider if** the network had no deadline. The wait would then have no end.
