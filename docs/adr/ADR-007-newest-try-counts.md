# ADR-007: The answer to the newest try counts

**Status:** Accepted · **Date:** 2027-01-01

## Context

Both banks may have answered the same payment differently. The books must match what the shop heard.

## Options

| Option | For | Against |
|---|---|---|
| The backup is right, because it came later | Simple. It was the first draft | Wrong if an old try arrives at the backup late. 5 of 400 model runs ended with wrong books |
| The later time is right | Easy to understand | Two machines, two clocks |
| Ask the network what the shop heard | Certain | The network offers no such question |
| **The higher try number is right** | The network listens only to its newest try, so this is exactly what it heard | Every repeated answer must save the new number first |

## Decision

Each answer is stored with the number of the try. In the merge, the higher number counts. A cancellation beats every number.

## Consequences

- One more write when a bank repeats an answer.
- A router must never send one try to two banks. Automatic retries are off.

**We would reconsider if** the network did not number its tries. The router would then have to.
