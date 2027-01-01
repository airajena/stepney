# ADR-009: Only the takeover is automatic

**Status:** Accepted · **Date:** 2027-01-01

## Context

Both directions could start by themselves.

## Options

| Option | For | Against |
|---|---|---|
| Both automatic | Nobody has to get up | A bank that crashes every five minutes causes a switch every five minutes |
| Both by hand | No false alarm | Minutes of refused payments |
| **Takeover automatic, return by a person** | Fast where it matters | The backup works longer than needed |

## Decision

The referee starts a takeover. A person starts the return.

## Consequences

- At most one automatic switch for each decision of a person.
- The backup must be good enough to work for hours, not seconds.

**We would reconsider if** returns became frequent and boring.
