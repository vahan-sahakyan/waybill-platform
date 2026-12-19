# ADR 12: rates from the old system, one job per tariff

**Status:** accepted

## Problem

- The tariff is kept in an Oracle database of an older system, and changes a few times a year. We may read it, nothing more
- Every column there is text. Some rows are wrong, and nobody will correct them before tonight

## Decision

- Spring Batch copies a tariff that is not in force yet, 500 rates per transaction, into a version nobody can see. The last step publishes it in one statement
- One job per date. Batch stores how far it got in the same transaction as the rates, so a second run goes on from there
- It is the same image as the service, started with `waybill.rate-import.enabled=true`. It runs, and the process ends: a heavy night does not slow down quotes
- Rates of a tariff in force are never touched. People have paid by them

## Bad rows

- A row that cannot be read is set aside with the reason, in `rejected_rate`. The rest goes on
- The same goods and origin twice: the first one counts, the second is set aside. Found with `ON CONFLICT`, because after an error Postgres takes nothing more in that transaction, not even the note about it
- More than one in a hundred, and nothing is published: then it is not a typo
- All of them are listed at once. After a correction the same job reads everything again
- Accepted and rejected together must be as many as there are in Oracle

## Killed half way

- A killed process cannot write down that it failed. Batch finds a run that says it is still going, and refuses to start another
- A lock in Postgres decides who is right: it disappears with the connection. Whoever gets it knows that any other run is dead

## What it costs

- Rows changed over there while we read can be missed. The count at the end finds missing and added rows, not changed ones
- Batch has six tables of its own in the tariff database
- The Oracle driver and Batch are in the service's image, and only the job uses them
- Nothing runs it every night yet, the cluster has no Oracle. It would be a CronJob with this image
- Oracle runs only with `make import-demo` and in one test: it needs 2 GB of memory
