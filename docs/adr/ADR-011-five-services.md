# ADR-011: Five services

**Status:** Accepted · **Date:** 2027-01-01

## Context

Each service costs memory, a deployment and a network call that can fail.

## Decision

A part is a service of its own only if it must keep working when another one stops, or must not slow it down. That gives five: router, referee, main bank, backup bank, merge.

Ledger and payments stay together in the main bank, because they belong in one transaction.

## Consequences

- No distributed transaction anywhere.
- A sixth service needs a new decision record.

**We would reconsider if** the merge turned out to be so light that the referee could do it. One service less would be better.
