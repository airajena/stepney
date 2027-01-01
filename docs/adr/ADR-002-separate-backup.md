# ADR-002: A small separate bank, not a copy

**Status:** Accepted · **Date:** 2027-01-01

## Context

Something must answer payments when the main bank cannot.

## Options

| Option | For | Against |
|---|---|---|
| A second copy with a replicated database | Little new code, same features | The same bug or the same bad data stops both |
| Both banks active, customers split | No switch for half of the customers | Each half still needs a backup |
| **A small bank with its own code and database** | Fails for different reasons. Small enough to understand | Old information, and two sets of books to bring together |

## Decision

The backup has its own code and database and can do only what an outage needs: pay, cancel, balance, freeze.

## Consequences

- The two hard parts of this project, the ceiling and the merge, exist because of this decision.
- A replicated database is still useful for losing a disk (A1). It solves another problem.

**We would reconsider if** the main bank became so small that its copy would be just as simple.
