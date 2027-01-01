# 00 · Start here

> A map of the documents: what each one answers, and the order to read them in.

Stepney is planned before it is built. A small model found two mistakes in the first draft before any code existed ([experiments §1](08-experiments.md#1-early-estimate)). The simulation of the real rules found two more before any service existed ([test plan §3](07-test-plan.md#3-rules-and-simulation-m1-m2)).

| # | Document | What it answers |
|---|---|---|
| 01 | [Product requirements](01-product-requirements.md) | What problem is this, for whom, and what counts as success? |
| 02 | [Requirements](02-requirements.md) | What exactly must the system do, and how well? Every line has an ID and a milestone. |
| 03 | [Design](03-design.md) | How does it work? **The most important document.** |
| 04 | [Interfaces](04-interfaces.md) | What do the services say to each other, and what can an engineer call? |
| 05 | [Data model](05-data-model.md) | What is stored where, and which rules does the database itself enforce? |
| 06 | [Failure modes](06-failure-modes.md) | What can break, and what happens then? |
| 07 | [Test plan](07-test-plan.md) | How do we prove it works? |
| 08 | [Experiments](08-experiments.md) | Is it better than a simpler design? How is that measured fairly? |
| 09 | [Simulator](09-simulator.md) | How do the simulated customers and the payment network behave? |
| 10 | [Operations](10-operations.md) | What do we watch, and what does the engineer on call do? |
| 11 | [Security](11-security.md) | Who could misuse it, and what stops them? |
| 12 | [Implementation plan](12-implementation-plan.md) | In what order is it built, and when is each step done? |
| | [Decision records](adr/README.md) | Why this option and not the other one? |
| | [Glossary](glossary.md) | What does this word mean here? |

**In a hurry?** Read 01, then sections 1 to 6 of 03.

## Rules for these documents

- **One home per fact.** Times and limits live in 02, tables in 05, messages in 04. Other documents link there.
- **Documents and code change in the same commit.** If they disagree, one of them is a bug.
- **A changed decision gets a new decision record.** The old one stays, marked as superseded.
- **A number is either a target or a measurement,** and the text says which.
