# ADR 10: alerts on what people notice, backups that were restored

**Status:** accepted

## Alerts

- Each service shows its metrics on `/actuator/prometheus`. The cluster routes only `/v1` from outside
- Alerts are about what somebody notices: a service is gone, requests fail or are slow, declarations stop moving. CPU and memory are on no alert
- The age of the oldest unsent event says more than the number of them: ten thousand moving events are fine, one stuck for a minute is not
- Every alert says where to look first. The rules have tests, `make alerts-test`
- One mail per problem, not one per service that suffers from it
- The same files run in Compose and in the cluster

## Backups

- Postgres copies every finished piece of its write-ahead log away, at least once a minute. A full copy is made with `make backup`
- Both together go back to any second after the full copy. A nightly dump would lose up to a day of payments
- A backup nobody has restored is a hope: CI deletes everything and restores it, `make restore-drill`
- The whole server goes back, with all its databases at the same moment. Restoring one of them would leave the services disagreeing
- The search index is deleted afterwards. Its versions can be ahead of the database, and it would refuse the older ones

## What it costs

- Up to a minute is lost when the disk dies, the last piece of the log is not copied yet
- What happened after the moment is gone in Postgres and still in Kafka. Payments come back with the bank's nightly statement, declarations lodged in between do not
- The copies are in a volume on the same machine. Real ones belong somewhere else, and need their own alert when they stop
- Full copies are made by hand, and nothing removes old ones
- In the cluster there are alerts, and no backups yet
- Prometheus watches everything and nothing watches Prometheus
