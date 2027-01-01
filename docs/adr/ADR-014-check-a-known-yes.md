# ADR-014: The backup checks a yes of the main bank before it repeats it

**Status:** Accepted · **Date:** 2027-01-01

## Context

The main bank tells the backup which payments it has answered, so that a second try gets the same answer. An update can arrive late: the main bank saved a big yes, held it, crashed, and sends the update only when it is back. By then the backup may have approved other payments with the same money. Repeating the yes then spends it twice, without any limit. Seeds 68217 and 94511 of the simulation found this. The first design allowed it.

## Options

| Option | For | Against |
|---|---|---|
| Refuse updates while the backup is open | Simple | The backup then also misses freezes and merged balances |
| Ignore known answers while the backup is open | Simple, safe | The payment is already missing from the known balance and would be subtracted again. Good payments are refused |
| **Repeat the yes only if the known balance still covers the own approvals** | Exact: refuses only if the money is gone | The backup may contradict the main bank, so the merge must know |

## Decision

The third one. If the yes does not fit, the backup says no. Both the repeated yes and the no are numbered decisions with the number of the try.

Saying no is allowed because nobody has heard the yes: the network tries again only if it heard nothing. In the merge the newer try counts, and the money goes back.

## Consequences

- One more write when the backup repeats an answer of the main bank.
- The same payment can get a yes from the main bank that nobody hears, and then a no that counts.

**We would reconsider if** a payment network could try again after it has heard an answer.
