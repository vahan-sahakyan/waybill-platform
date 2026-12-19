# A million declarations

`make load` fills in 1,000,000 finished declarations with 2,000,000 lines, 200,000 of them from one trader, and runs the list query with 10 clients. It leaves the data there, `make clean` removes it.

Measured on an M1 Pro, everything in Docker, the table fits in memory:

| Query | Latency | Queries per second |
|---|---|---|
| 20 rejected of 200,000, no index on status | 124 ms | 81 |
| 20 rejected of 200,000, index | 0.10 ms | 97,275 |
| Last page with `OFFSET 199000` | 127 ms | 79 |
| Last page with `id < last seen` | 0.18 ms | 54,185 |

## What was slow
**Filtering by status.** `(trader_id, id)` finds a trader's declarations but not the rejected ones. Postgres read the whole table, about 19,000 pages, for 20 rows. The index `(trader_id, status, id DESC)` holds them next to each other and already sorted. It is built with `CREATE INDEX CONCURRENTLY`, so writes go on meanwhile.

**One query for every case.** The list was written as `(:status IS NULL OR status = :status) AND (:after IS NULL OR id < :after)`. Once Postgres keeps one plan for all parameters, it cannot use `id` to find the place to start: it read past 199,042 rows for a deep page, 109 ms instead of 0.2. Now there are two queries, and the first page starts from the highest possible id.

## When the pool is empty
10 connections, and something makes every query hang. `demo/4-slow-database.sh` does it with a table lock.

| Setting | Before | Now |
|---|---|---|
| Waiting for a connection | 30 s, then a 500 | 2 s, then 503 with `Retry-After` |
| A query that hangs | keeps its connection | cancelled after 5 s |
| Readiness | does not ask the database | same: otherwise every instance leaves the load balancer together |

A bigger pool would not help here: the new connections would hang as well.

## Known
- Through the API a call took about 80 ms, nearly all of it bcrypt checking the password of basic auth. With tokens the same call takes 4 ms, 11 ms through the gateway

## Restore

`make restore-drill`, the whole database server, 68 MB in the full copy:

| | |
|---|---|
| from stopping the services until all of them answer again | 53 s |
| lost | nothing from before the chosen second |

Most of it is the services starting. A bigger database adds the time to copy its files.

## Truck positions

`make load-trucks MINUTES=30`: 120,000 trucks, 2,000 positions a second, 1 in 100 sent twice, 1 in 100 five minutes old. One instance with 512 MB, on the same M1 Pro, next to all other services:

| | |
|---|---|
| sent, without the repeated ones | 3,600,000 |
| stored | 3,600,000 |
| most messages waiting, looked at every 10 s | 1,069, half a second of work |
| trucks on the wrong road, and alerts | 1,200 and 1,200 |
| on disk | 345 MB |

Stopped for a minute while 10,000 a second arrive, it then catches up with at least 46,000 a second. It was done before the 10 seconds of measuring were over.
