# ADR-010: The merge reads numbered decisions

**Status:** Accepted · **Date:** 2027-01-01

## Context

The backup's decisions must reach the main bank completely, in order, and once.

## Options

| Option | For | Against |
|---|---|---|
| The backup sends events | Fast | A missing event is hard to notice |
| Compare both databases at the end | No extra data | Says that something differs, not why |
| **Numbers without gaps for each account, read by the merge service** | A gap is visible. Can be repeated and continued at any time | One counter for each account |

## Decision

Each account's decisions are numbered 1, 2, 3. The main bank applies number *n* only after *n* − 1. When the gate closes, the backup writes a summary, and the return needs equal totals.

## Consequences

- The merge service stores nothing.
- Accounts can be merged in parallel.

**We would reconsider if** one account made so many decisions that its counter became slow.
