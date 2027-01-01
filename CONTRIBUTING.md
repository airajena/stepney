# Contributing

Thank you for looking. Bug reports and questions are welcome as issues.

## Before you change something

- Read the [design](docs/03-design.md). For anything larger than a fix, open an issue first.
- If you change behaviour, change the document in the same commit.
- If you change a decision, add a [decision record](docs/adr/README.md).

## Commits

[Conventional Commits](https://www.conventionalcommits.org), in the imperative mood:

```
feat(main): hold a yes until the backup has stored it
```

Types: `feat`, `fix`, `test`, `perf`, `refactor`, `docs`, `build`, `ci`.
Scopes: `contract`, `permit`, `router`, `referee`, `main`, `backup`, `merge`, `sim`, `system`, `adr`, `deploy`.

One commit does one thing, and the build is green after each. The body says why, if the title does not.

## Code

- Names come from the [glossary](docs/glossary.md).
- A comment says why, not what.
- Refer to requirement IDs, such as `G2` or `FR-21`, where a rule is not obvious.
- Rules never read a clock. Time is a parameter.
- The main bank and the backup bank never use each other's code.

## Tests

- A bug fix starts with a test that fails.
- A test name says what must be true: `lateAnswerOfTheOldBankIsNeverHeard`.
- No fixed sleeps. Wait for a condition.
