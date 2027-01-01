# ADR-008: Updates go directly to the backup, without a message broker

**Status:** Accepted · **Date:** 2027-01-01

## Context

The main bank sends account updates all the time. Some answers wait for one of them.

## Options

| Option | For | Against |
|---|---|---|
| Kafka | Common, keeps messages while the backup is away | The main bank must learn **when the backup has stored** something, so it needs a second path back. One more thing that can break, and much memory |
| Database replication | No code | The backup would need the main bank's tables. Ties both together |
| **Outbox table and a direct call** | The reply is the confirmation. Same call for background and push | Only one receiver, which is all we have |

## Decision

Updates are saved in an outbox table in the same transaction as the change. A background task sends them in batches by gRPC. The reply means "stored".

## Consequences

- The outbox already is a log. If the backup is away, it grows, and only the newest update of an account has to be sent.
- There is one way for updates, not two.

**We would reconsider if** a second system needed the updates.
