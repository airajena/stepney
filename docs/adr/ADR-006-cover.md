# ADR-006: The record says whether the backup is covered

**Status:** Accepted · **Date:** 2027-01-01

## Context

When the backup cannot be reached, holding answers would stop the main bank. If it just stops holding them, the backup would later rely on a ceiling that no longer holds.

## Options

| Option | For | Against |
|---|---|---|
| Refuse big payments while the backup is gone | Simple | A broken backup breaks the main bank |
| Go on and tell nobody | Simple | Breaks G2. The model shows it |
| The backup guesses from the age of the last update | No new state | On a quiet account, old and up to date look the same |
| **Write it into the record first** | Both banks read the same truth. Small limit as a fallback | Three states, and a wait on the way back |

## Decision

`COVERED`, `UNCOVERED` and `REJOINING` are part of the record. The main bank stops holding only after it has read `UNCOVERED`. `COVERED` comes back only after the full wait and a check.

## Consequences

- The cover cannot change during a switch, because phase and cover are one value.
- Big payments wait about 1.5 seconds when the link breaks.
- If the link **and** etcd fail together, big payments stop until one is back.

**We would reconsider if** the link turned out to be broken often. The cover would then rarely be worth anything.
