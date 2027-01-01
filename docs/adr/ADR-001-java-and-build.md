# ADR-001: Java 25 and a strict multi-module Gradle build

**Status:** Accepted · **Date:** 2027-01-01

## Context

The rules must run in a simulation, in tests and in five services. The two banks must stay separate.

## Options

| Option | For | Against |
|---|---|---|
| One module | Simple | Nothing stops the backup from using code of the main bank |
| Several repositories | Hard separation | One change needs several pull requests |
| **One repository, several modules** | The build enforces the separation | A little more build code |

## Decision

Java 25, Spring Boot, Gradle with one module for each service. Formatting, warnings, null errors and forbidden dependencies fail the build.

## Consequences

- "The banks share no payment code" is checked with every build, not promised.
- Both banks still share Java, Spring Boot and PostgreSQL.

**We would reconsider if** a fault in a shared library stopped both banks in a test. A backup in another language would then be worth its cost.
