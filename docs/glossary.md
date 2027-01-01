# Glossary

| Word | Meaning here |
|---|---|
| **Answer key** | The simulator's own record of what each shop heard. |
| **Backup bank** | The small separate bank that answers payments during an outage. |
| **Cancellation** | A message of the network that undoes a payment. It always counts. |
| **Case** | Something that a person has to look at. |
| **Ceiling** | The most that one account can be overspent. |
| **Cover** | Whether the backup may rely on its balances: `COVERED`, `REJOINING` or `UNCOVERED`. |
| **Decision** | One numbered answer of the backup. Never changed. |
| **Gate** | A row in the backup's database. When it is closed, no decision can be saved. |
| **Good payment** | A payment that a bank with perfect information would have approved. |
| **Heard** | An answer is heard if it reaches the network within 2 seconds of its try, and no newer try was sent. |
| **Held** | A yes that waits until the backup has stored the account's newest update. |
| **Main bank** | The normal bank. Its ledger is the official one. |
| **Mark** | The value of `spent` right after a payment. |
| **Merge** | Bringing the backup's decisions into the main bank's books. |
| **Network** | The payment network between shops and banks. |
| **Overspent** | Below zero after everything is merged. |
| **Permission** | The right to forward or answer. Runs out 3 seconds after the read that gave it was started. |
| **Push** | Sending an update directly to the backup, and waiting until it is stored. |
| **Record** | The one entry in etcd that says which bank is active. |
| **Referee** | The service that changes the record. |
| **Return** | The switch from the backup to the main bank. |
| **Router** | The service that sends each try to the active bank. |
| **Seen, spent** | Counters for each account. `spent` is what the main bank approved, `seen` is how much of it the backup has confirmed. |
| **Takeover** | The switch from the main bank to the backup. |
| **Term** | A number that grows each time a bank is opened. |
| **Try** | One request for a payment. Tries of the same payment are numbered from 1. |
| **Unseen spending** | `spent − seen`. |
| **Update** | The newest full state of one account, sent to the backup. |
