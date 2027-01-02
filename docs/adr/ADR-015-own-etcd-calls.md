# ADR-015: Two etcd calls of our own instead of a client library

**Status:** Accepted · **Date:** 2027-01-02

## Context

Everything rests on one rule: permission lasts 3 seconds, **counted from before the read was sent**. So we must know when each read really started, and to which node it went. We need only two calls of etcd: read one key, and change it if it has not changed.

## Options

| Option | For | Against |
|---|---|---|
| A finished Java client for etcd | Much used, knows leases, watches, locks | Chooses nodes and repeats calls by itself. A repeated write can report a conflict with itself. Brings a second set of network libraries |
| **Two calls from the published gRPC interface of etcd** | One call is one message. Same gRPC library as the services | We write the change of nodes ourselves, and keep a small copy of the message format |
| etcd over HTTP and JSON | No message format to copy | Another protocol beside gRPC, and values in Base64 |

## Decision

The second one. [`kv.proto`](../../stepney-contract/src/main/proto/etcd/kv.proto) holds only the messages that we use, with the field numbers of etcd.

- **Reading:** every 0.5 s one read starts, each time at the next node, and it does not wait for the one before. A node that hangs costs one read out of three, not the permission.
- **Writing:** one attempt at one node. If no reply comes, the result is unknown. The referee then reads the record again instead of guessing.
- **No watch.** It would show a change up to half a second earlier. But the waits must be right without it, so it would only add a second way to learn the same thing.

## Consequences

- About 150 lines of our own, tested against a real etcd with three nodes, including frozen and killed ones.
- Leases, locks and watches of etcd are not available. The design does not need them ([ADR-003](ADR-003-permission-and-wait.md)).
- User names and certificates for etcd (M10) have to be set up by us.

**We would reconsider if** we needed more than these two calls.
