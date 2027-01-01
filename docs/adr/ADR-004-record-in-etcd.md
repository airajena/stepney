# ADR-004: One record in etcd, written only if unchanged

**Status:** Accepted · **Date:** 2027-01-01

## Context

Both banks, the routers and the referee need one answer to "who is active", also when a machine fails.

## Options

| Option | For | Against |
|---|---|---|
| A row in PostgreSQL | No new part | It belongs to one bank, or is a third database that can fail alone |
| Our own voting protocol | Instructive | Hard to get right, and not the point of this project |
| **etcd with three nodes** | Made for exactly this. Survives one node | A new part, and a new way for everything to stop |

## Decision

One key holds phase, term, cover and ceiling. The referee changes it in a transaction that checks the revision it has read.

## Consequences

- No election between referees. Whoever comes second is refused.
- Values that belong together change together.
- If two nodes fail, both banks stop.

**We would reconsider if** the three nodes could not run in three places that fail independently.
