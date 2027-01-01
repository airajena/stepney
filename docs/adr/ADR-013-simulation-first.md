# ADR-013: Try the rules in a simulation before building services

**Status:** Accepted · **Date:** 2027-01-01

## Context

The dangerous mistakes need a rare order of events. Real services show them once in a thousand runs, and never twice in the same way.

## Options

| Option | For | Against |
|---|---|---|
| Build the services, then test them | Visible progress early | Late discovery of mistakes in the idea |
| A formal proof | The strongest answer | Another language to learn, and the code could still differ from it |
| **Rules in plain Java, run on a fake clock** | 100,000 histories in minutes, each can be repeated. The same classes run in the services | Databases and networks are only imitated |

## Decision

The rules take time as a parameter and know no framework. The seeded simulation runs them first, real services later.

## Consequences

- A small Python model has already found two mistakes in the design, and the Java simulation found two more.
- The simulation does not replace the tests with real parts.

**We would reconsider if** the rules could not be separated from the database without becoming artificial.
