# ADR 8: the search index is a copy, filled from a queue

**Status:** accepted

## Context

Officers look for declarations by words, goods codes, traders and dates. Postgres stays the truth, Elasticsearch gets a copy. Writing to both in one request loses one of the two when the process dies in between.

## Decision

- A trigger adds the id of every changed declaration to `search_queue`, in the same transaction. Not application code: no path can forget it, a fix by hand in SQL is found too
- Once a second `Indexer` reads the ids, reads the declarations **as they are now**, and writes them with the version of the row. Elasticsearch refuses an older version, so batches may repeat and overlap
- The queue entry goes after the write. No transaction is open during the write
- No index, no problem: it is created, and everything goes into the queue. This is also how it is rebuilt
- Drafts are not indexed
- Pages continue after the last score and id, not with an offset

## Why not

| Option | Problem |
|---|---|
| Write to both in the request | No common transaction, and lodging would depend on Elasticsearch |
| An event per change | Works, and needs an event for changes nobody else cares about |
| Full-text search in Postgres | Enough for a small system. Typos, ranking and counts per status take more work there |

## What it costs

- Results are a second or two old
- Every change after lodging writes two more rows
- While an index is rebuilt, results are incomplete
- A new mapping means a new index name. During the rollout the old version still empties the queue into the old index, so fill the queue once more afterwards
- Spring's `socket-timeout` does not end a request on an open connection. `ElasticsearchConfiguration` sets a response timeout, without it a frozen Elasticsearch blocks the indexer forever
