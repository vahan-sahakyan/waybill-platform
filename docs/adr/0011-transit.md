# ADR 11: truck positions in batches, partitions by day

**Status:** accepted

## Problem

- Trucks carry goods nobody has paid duty for. Each sends its position about once a minute, 120,000 of them make 2,000 a second
- The network is bad: positions come twice, late and in the wrong order
- An officer wants to know when a truck leaves its route, once

## Storing

- The listener takes up to 1,000 positions at a time. One statement writes them all, sent as arrays with `unnest`
- The key is `(truck_id, at)`, so the same position twice is one row. Kafka can deliver a batch again after a crash, and nothing changes
- The newest position of each truck is a row of its own, and only moves forward. A late position is stored and does not turn the truck back
- One table per day. After a week a day is dropped, which is instant. Deleting 170 million rows is not
- No outbox and no dead letters here. A position that cannot be read is counted and dropped, the next one comes in a minute

## Alerts

- A truck is off its route when two positions in a row are: one alone is usually a wrong reading
- A partial unique index allows one open alert per trip and kind, so the database decides, not a check before it
- Only positions newer than all known ones count. An old detour that arrives late is history
- A truck that says nothing for ten minutes is an alert too

## What it costs

- Messages of one truck must stay in order, so they share a partition. Three partitions means at most three busy consumers
- What arrives more than six days late is dropped
- Routes are straight pieces, checked on a flat map. Good for some kilometres of tolerance, not for a city
- Trips are started by an officer. Nothing connects them to a declaration yet
- `transit` has one table that grows fast. With several years to keep, a time-series extension or cheap files would be the next step
