# 4. Three kinds of failure when reading an event

## Problem
One message that always fails blocks everything behind it in its partition. Skipping messages that fail loses declarations when only the database was down.

## Decision
| Failure | What happens |
|---|---|
| Cannot be read: broken JSON, missing fields | Dead-letter topic at once |
| Anything else in our code | Three retries within about 7 seconds, then the dead-letter topic |
| The database or Kafka is down | Retry every 2 seconds until it is back |

The dead-letter topic is the topic name with `-dlt`. `make replay TOPIC=declaration.lodged` sends its messages again after a fix.

## Why not
- **Dead-letter everything after a few retries:** a database outage of a minute would move every waiting event there
- **Retry topics:** nothing is blocked, but a later event for the same declaration can overtake an earlier one

## Cost
- During an outage the partition stands still. That is wanted: the next message would fail too
- A declaration whose event is in the dead-letter topic stays in `LODGED` until it is replayed. Nothing reports that yet
