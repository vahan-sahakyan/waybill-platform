# 1. The officer queue is a query with SKIP LOCKED

## Problem
Officers ask for the next declaration at the same moment. Each declaration must go to one officer, oldest first.

## Decision
`POST /v1/reviews/next` runs one short transaction:

```sql
SELECT * FROM declaration
WHERE status = 'LODGED'
ORDER BY lodged_at
LIMIT 1
FOR UPDATE SKIP LOCKED
```

The row stays locked until the status and audit row are saved. Others skip it and take the next one.

## Why not
| Option | Problem |
|---|---|
| Plain `SELECT`, then update | Two officers read the same row |
| Optimistic lock only | Correct, but of 20 officers 19 fail and retry |
| `FOR UPDATE` without `SKIP LOCKED` | Officers wait for each other |
| A message queue | A second place that knows what is waiting, to keep in step with the first |

## Cost
- Order is oldest first only among unlocked rows. If a transaction rolls back, its declaration is taken slightly late
- An officer who takes a declaration and leaves keeps it. There is no timeout yet
- The partial index on `lodged_at` covers waiting rows only, so it stays small as the table grows
