# 2. No transaction stays open during a remote call

## Problem
Assessing needs duty from the `tariff` service. A transaction holds a database connection until it ends. With one transaction around everything, 10 officers waiting for a slow `tariff` hold all 10 connections, and calls that don't need `tariff` fail too.

## Decision
`Assessment.assess` has three steps and no `@Transactional`:

| Step | Transaction |
|---|---|
| Read the goods, check who holds the declaration | short, read only |
| Ask `tariff` | none |
| Check again, save duty, status and audit row | short |

The call gives up after 2 seconds. After 5 or more calls with half of them failed, a circuit breaker stops calling for 10 seconds.

## Cost
- The declaration can change between the first and third step, so the third repeats the checks. `@Version` catches what happens at the same instant
- `tariff` may work out duty that is never saved. Asking has no side effects, so nothing has to be undone
- `tariff` being down means no assessments. Officers get a 503 with `Retry-After` and try again

`TariffFailureTest` checks it with a pool of 5 connections and 20 waiting officers.
