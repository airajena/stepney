# Decision records

One short file for each decision that would be hard to change or surprising to a reader. Each says what we chose, what else was possible, what it costs, and what would change our mind.

| # | Decision | Status |
|---|---|---|
| [001](ADR-001-java-and-build.md) | Java 25 and a strict multi-module Gradle build | Accepted |
| [002](ADR-002-separate-backup.md) | A small separate bank, not a copy | Accepted |
| [003](ADR-003-permission-and-wait.md) | Permission that runs out, and a wait | Accepted |
| [004](ADR-004-record-in-etcd.md) | One record in etcd, written only if unchanged | Accepted |
| [005](ADR-005-unseen-spending.md) | Limit what the backup has not seen, in rupees | Accepted |
| [006](ADR-006-cover.md) | The record says whether the backup is covered | Accepted |
| [007](ADR-007-newest-try-counts.md) | The answer to the newest try counts | Accepted |
| [008](ADR-008-updates-over-grpc.md) | Updates go directly to the backup, without a message broker | Accepted |
| [009](ADR-009-return-by-hand.md) | Only the takeover is automatic | Accepted |
| [010](ADR-010-merge-reads-numbers.md) | The merge reads numbered decisions | Accepted |
| [011](ADR-011-five-services.md) | Five services | Accepted |
| [012](ADR-012-plain-foundations.md) | Whole paise, plain SQL, platform threads | Accepted |
| [013](ADR-013-simulation-first.md) | Try the rules in a simulation before building services | Accepted |
| [014](ADR-014-check-a-known-yes.md) | The backup checks a yes of the main bank before it repeats it | Accepted |
| [015](ADR-015-own-etcd-calls.md) | Two etcd calls of our own instead of a client library | Accepted |

**Changing a decision:** write a new record that supersedes the old one, and change only the status line of the old one.
