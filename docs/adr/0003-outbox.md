# 3. Events go through an outbox table

## Problem
Lodging has to save the declaration and tell `risk` about it. These are two systems: saving first and then sending loses the event if the process dies in between, sending first announces a declaration that may not be saved.

## Decision
`Outbox.add` writes the event to a table in the same transaction as the change. Without a transaction it throws. Every 200 ms `OutboxRelay` sends up to 100 rows, waits for Kafka to confirm, and deletes them.

- One instance sends at a time (`pg_try_advisory_xact_lock`), so the order per declaration is kept
- A crash after sending and before deleting sends the batch again. Consumers must accept duplicates
- Duplicates are recognised by what is already stored, not by a table of seen event ids: `declarations` keeps the first lane, `risk` has one decision per declaration

`risk` has no outbox. Its input is a Kafka message that is only marked as read once the answer is sent, so a crash delivers it again.

## Why not
| Option | Problem |
|---|---|
| Send in the transaction | A rollback cannot take the message back |
| Kafka transactions | Do not cover the database |
| Debezium reading the database log | Works, and one more system to run |

## Cost
- Up to 200 ms delay, and a query 5 times a second when nothing happens
- At most 500 events a second per service
- The relay holds one connection while Kafka answers, at most about 10 seconds. It is the one exception to ADR 2
