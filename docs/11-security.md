# 11 · Security

> Who could misuse Stepney, and what stops them. It is a learning project with invented data. The list is still written as if it mattered.

## 1. What is worth protecting

| | Worst case |
|---|---|
| The record in etcd | Somebody opens both banks, or stops them |
| Takeover, return, ceiling | Somebody raises the ceiling, causes an outage and spends money twice |
| Updates to the backup | False balances |
| Decisions in the merge | Invented payments in the books |
| The ledger | Hidden changes |

## 2. Threats and answers

| # | Threat | Answer |
|---|---|---|
| S1 | A stranger writes the record | etcd accepts only clients with a certificate. Only the referee's identity may write |
| S2 | A service pretends to be another one | TLS in both directions between all services. Each call checks who is calling: only the main bank may send updates, only the merge service may apply decisions |
| S3 | A customer causes the crash on purpose, to use the gap | The ceiling is the answer. While covered, at most ₹2,000 for each account |
| S4 | The same with many accounts | Each account adds its own ceiling. **Not solved.** The sum over all accounts is shown, and a limit for the whole bank would be the next step |
| S5 | An engineer changes the ceiling and switches | Two roles. `risk` cannot switch, `operator` cannot change the ceiling. Both changes are in the history |
| S6 | A payment ID is guessed, to cancel a payment of somebody else | A cancellation needs the same account. Only the network may call the router |
| S7 | One sender floods the router | Limits on size, open calls and time for each call |
| S8 | Secrets in the repository | `.env` is ignored, CI scans every commit, keys are created at the first start |
| S9 | Account data in logs | Logs contain payment IDs and account IDs, never balances or keys |
| S10 | A library with a known hole | Automatic updates, a scan in CI, fixed versions with checksums |

## 3. Access

| Who | May |
|---|---|
| Main bank's database user | Read and write its tables, **not** change or delete ledger rows |
| Backup's database user | The same for `decisions` |
| `viewer` | Read status, history, payments, cases |
| `operator` | Also switch, return, close cases |
| `risk` | Also change the ceiling, but not switch |

API keys are stored as hashes. The engineer's interface listens only on the local machine in the default setup.

## 4. Before version 1.0

A review goes through this table row by row and tries to break each answer. The result is written here.
