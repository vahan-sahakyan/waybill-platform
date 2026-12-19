# ADR 13: RabbitMQ for notices

**Status:** accepted

## Is Kafka not enough?

- It would be, for the volume we have. A consumer that stores each notice in Postgres and a job that retries the unsent ones would do, and would be one thing less to run
- Kafka tells everybody what happened, in order. Sending a mail is a piece of work for one worker, and there the order is in the way: one mailbox that refuses holds up all behind it in the partition
- RabbitMQ has what work needs: each message is done or not done on its own, a failed one waits while others go on, urgent ones go first, and more workers are added without more partitions
- So events stay in Kafka, and RabbitMQ is used inside one service, for its own work. Another service never sees it

## Decision

- `notices` hears about assessed and released declarations, stores a row for each, and puts its key into a queue. The event is marked as read after that
- The message has the key only. A worker reads the row, so an old message cannot send old facts
- Released goods make a PDF certificate in the bucket, then a mail with it. The trader can also fetch it
- No address yet: the row waits, and the trader's first address sends it

## When it fails

- A failed message goes to `notices.waiting`, which nobody reads. After a minute the broker puts it back
- After a day of that, or at once when it cannot be read, it goes to `notices.dead`, and the same alert as for Kafka's dead letters is sent
- Messages move between the queues `at-least-once`. The default hands them over without waiting for an answer, and can lose them
- The broker confirms every message we publish. Without that a full or stopping broker loses them silently
- The broker is down: events stay in Kafka until it is back

## What it costs

- A mail can arrive twice, when a worker dies between sending and writing it down. Mail has no way around that, so twice was chosen over never
- A waiting queue has one waiting time. Growing pauses would need a queue for each
- Arguments of a queue cannot change. Another waiting time means a new queue name
- Quorum queues know two levels of priority, and let a normal message through now and then
- One broker node here. Quorum queues survive a lost node only when there are three
- The certificate is not signed. Whoever needs to trust one asks with its declaration id
