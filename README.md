# waybill-platform

A small customs clearance platform in Java: a trader declares goods, the system checks the risk and works out the duty, the bank confirms payment, the goods are released.

A learning project about keeping data correct when things fail or happen at the same time. The country, its rules and its rates are invented.

Deployment state lives in [waybill-gitops](https://github.com/vahan-sahakyan/waybill-gitops).

**Status:** a declaration goes all the way from draft to released goods in Docker Compose and in a local Kubernetes cluster. A merge to `main` deploys itself.

## What it shows

| Problem | What happens | Where |
|---|---|---|
| The same declaration is sent twice | One row, the second call returns the first | unique `(trader_id, client_ref)` |
| Two people edit the same version | One wins, the other gets 412 | `If-Match` and `@Version` |
| 20 officers ask for work at once | Nobody gets the same declaration, nobody waits | [ADR 1](docs/adr/0001-officer-queue-skip-locked.md) |
| The tariff service hangs | 503 after 2 seconds, every other call still answers | [ADR 2](docs/adr/0002-no-transaction-around-remote-calls.md) |
| Kafka is down when a trader lodges | Lodging works, the event goes out later | [ADR 3](docs/adr/0003-outbox.md) |
| The same event arrives twice | The second one changes nothing | `Declaration.setLane`, `Decisions.decide` |
| A message cannot be read | Set aside, the next one is not held up | [ADR 4](docs/adr/0004-retries-and-dead-letters.md) |
| The bank repeats, splits, loses or reorders payments | Every declaration is paid once | [ADR 5](docs/adr/0005-matching-payments.md) |
| A trader has 200,000 declarations | Filtering them: 124 ms without the right index, 0.1 ms with it | [Performance](docs/performance.md) |
| Every query hangs | 503 after 2 seconds instead of 30, recovers by itself | [Performance](docs/performance.md) |
| A new version goes out under load | No failed request | [ADR 6](docs/adr/0006-deployment.md) |
| The new version cannot start | It gets no requests, the old one keeps answering | [ADR 6](docs/adr/0006-deployment.md) |
| One user sends 500 requests at once | 429 after the first hundred or so, the others do not notice | [ADR 7](docs/adr/0007-login-and-gateway.md) |
| Somebody gets around the gateway | The network refuses, and `declarations` checks the token itself | [ADR 7](docs/adr/0007-login-and-gateway.md) |
| Elasticsearch hangs | Search answers 503 after 3 seconds, lodging goes on, the index catches up | [ADR 8](docs/adr/0008-search.md) |
| Somebody deletes the search index | It is built again from the database | [ADR 8](docs/adr/0008-search.md) |
| A trader uploads another file than announced | The bucket refuses, the file never passes through the service | [ADR 9](docs/adr/0009-documents.md) |
| Kafka is gone for a minute | Somebody gets a mail that says where to look, and another when it is over | [ADR 10](docs/adr/0010-alerts-and-restore.md) |
| `TRUNCATE` in the wrong window | Back to the second before | [ADR 10](docs/adr/0010-alerts-and-restore.md) |
| Trucks report 2,000 positions a second, some twice, some late | Each is stored once, a late one does not turn the truck back | [ADR 11](docs/adr/0011-transit.md) |
| A truck leaves its route | One alert, however many positions say the same, closed when it is back | [ADR 11](docs/adr/0011-transit.md) |
| The import of new rates is killed half way | Started again, it reads only the rest, and publishes when all of it is there | [ADR 12](docs/adr/0012-rate-import.md) |
| The old system has wrong rows | Set aside with the reason. More than 1 percent, and nothing is published | [ADR 12](docs/adr/0012-rate-import.md) |
| The mail server is down when goods are released | The goods go, the mail with the certificate comes later | [ADR 13](docs/adr/0013-notices.md) |
| A thousand reminders are waiting, and a truck needs its certificate | The certificate overtakes them | [ADR 13](docs/adr/0013-notices.md) |
| Rates change later | Assessed duty keeps its rate and tariff version | `declaration_line` |
| Something fails halfway through a move | Neither the status nor the audit row is saved | `Declaration.become` |

## Run it

Needs Docker. Tests and the IDE also need JDK 21.

```bash
make         # all commands
make up      # everything: the gateway on :8095, keycloak on :8096, mails on :8098
make demo    # the problems above, against the running services. Only some: make demo D="3 5"
make obs     # grafana on :3010, prometheus on :9190
make ui      # the web page on :5173, needs Node 22 or newer
make trucks  # a dozen trucks on its map for two minutes, one gets lost
make pay ID=<declaration>  # play the bank
make kafka-ui  # topics, messages and consumers on :8088
make obs-demo       # kafka stops, and a mail arrives
make restore-drill  # delete everything, restore it, count
make import-demo    # rates from an Oracle database, killed half way. Needs 2 GB more
make load    # a million declarations, then the list query with and without its index
make load-trucks MINUTES=30   # 120,000 trucks, each reporting once a minute
make test    # formatting and tests
make fmt     # format the code
make clean   # stop and delete the data

make dev                               # all services from source, only what they need in Docker
make dev-view                          # their logs in one window, a wide row per service
make dev-kill                          # stop only the services
make dev-stop                          # stop what they need too, keep the data
make run S=tariff                      # one service from source, with everything it needs
make replay TOPIC=declaration.lodged   # send dead letters again
```

`make dev` needs `tmux` and opens a window per service: Ctrl-C, arrow up and Enter restarts one. To debug a service, stop it there and start it in the IDE with the profile `local`. `make demo` works with it too.

The databases and the login are created on the first start only: after pulling a new service or a change to `realm.json`, run `make clean` once. It deletes the data.

## Web page

`make dev` starts it on http://localhost:5173, or `make ui` next to `make up`. Log in as `trader` or `officer`, two browser profiles show both at once.

- A trader creates, edits and lodges declarations, attaches documents and gets the certificate.
- An officer searches, takes the next one, assesses or rejects it, and watches the trucks.
- Every declaration shows the way it took, who moved it and how long each step lasted.

It is not part of the cluster yet.

## In a cluster

Needs `k3d`, `kubectl` and `helm`, about 7 GB of memory.

```bash
make cluster-test   # this checkout in a throwaway cluster, with a good and a bad rollout
make cluster-up     # what waybill-gitops says, kept in sync by Argo CD
make cluster-demo   # the payment failures, against that cluster
make cluster-down
```

```
merge to main -> tests, demos, a rollout in k3d -> images pushed -> [deploy] commit in waybill-gitops -> Argo CD
```

Going back is `git revert` of the `[deploy]` commit. Addresses on `:8090`: the gateway `waybill.localhost`, Keycloak `login.localhost`, documents `files.localhost`, Grafana `grafana.localhost`, alert mails `mail.localhost`.

## API

Through the gateway, with a token from Keycloak. The users are `trader` and `officer`, each with its name as password.

```bash
TOKEN=$(curl -s localhost:8096/realms/waybill/protocol/openid-connect/token \
  -d grant_type=password -d client_id=waybill-cli -d username=trader -d password=trader | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" localhost:8095/v1/declarations
```

| Call | Who | Result |
|---|---|---|
| `POST /v1/declarations` | trader | 201, or 200 with the existing one for a repeated `clientRef` |
| `PUT /v1/declarations/{id}` | trader | needs `If-Match: <version>`, 412 if it changed since |
| `POST /v1/declarations/{id}/lodge`, `/cancel` | trader | 409 for a move that is not allowed |
| `GET /v1/declarations/{id}` | its trader, any officer | lines and history; 404 for anyone else |
| `GET /v1/declarations?status=&after=` | trader | newest 50, `after` is the last id of the previous page |
| `POST /v1/declarations/{id}/documents` | trader | announces a file, returns a signed upload address |
| `POST /v1/declarations/{id}/documents/{id}/complete` | trader | 409 if the file has not arrived |
| `GET /v1/declarations/{id}/documents`, `/{id}` | its trader, any officer | the list; one with a signed download address |
| `GET /v1/search?q=&status=&lane=&origin=&trader=&from=&to=&after=` | officer | 20 matches and counts, `after` is the `next` of the previous page |
| `POST /v1/reviews/next` | officer | takes the oldest lodged one, 204 if none |
| `POST /v1/reviews/{id}/assess` | the officer who took it | 503 if `tariff` is down, nothing changed |
| `POST /v1/reviews/{id}/reject` | the officer who took it | needs a `reason` |
| `POST /v1/transit/trips` | officer | a truck takes a route; 409 if it is on another trip |
| `GET /v1/transit/trips/{id}`, `POST .../end` | officer | the trip and its alerts |
| `GET /v1/transit/map` | officer | all routes, and the newest 200 trucks on a trip |
| `GET /v1/transit/alerts` | officer | open alerts, oldest first |
| `PUT /v1/notices/address` | trader | where mails go; unsent ones go out now |
| `GET /v1/notices/{declaration}/certificate` | its trader, any officer | the PDF, 404 until the goods are released |

```
DRAFT -> LODGED -> UNDER_REVIEW -> ASSESSED -> PAID -> RELEASED
  |        |            |             ^
  |        |            +-> REJECTED  |
  |        +--- green lane -----------+
  +-> CANCELLED
```

The bank calls `payments` with an HMAC-SHA256 signature over `timestamp.body`:

| Call | Result |
|---|---|
| `POST /v1/bank/payments` | 204, also for a repeated one; 401 for a wrong or old signature; 409 if the reference is known with other details |
| `POST /v1/bank/statements/{day}` | adds missed payments, returns the differences |

## Events

```
declarations -- declaration.lodged --> risk
declarations <---- risk.assessed ----- risk
declarations -- declaration.assessed -> payments, notices
declarations <------ duty.paid ------- payments
trucks ------- truck.position -------> transit
declarations ---- goods.released ----> notices
```

`risk` answers with a lane. Green is assessed without an officer, yellow and red wait in the officers' queue.

| Lane | When |
|---|---|
| Red | a vehicle |
| Yellow | worth more than 10,000, or less than 1 per unit |
| Green | everything else |

## Layout

| Path | Contents |
|---|---|
| `services/gateway` | the public door: tokens, limits, routes |
| `services/declarations` | declarations, their states and audit trail |
| `services/tariff` | duty rates and their versions, and the job that imports them |
| `services/risk` | rules that pick a lane |
| `services/payments` | what is owed, what the bank sent, the nightly comparison |
| `services/transit` | where the trucks are, trips and alerts |
| `services/trucks` | pretends to be many trucks |
| `services/notices` | certificates and mails, with RabbitMQ inside |
| `ui` | the web page: React, TypeScript and D3 |
| `contracts` | the events between services, nothing else |
| `libs/test-tokens` | signed tokens for tests |
| `libs/messaging` | outbox, relay, retries and dead letters |
| `demo` | scripts behind `make demo` |
| `load` | scripts behind `make load` |
| `docs/adr` | decisions and what they cost |
| `deploy` | Helm charts, settings per service, the k3d cluster |
| `infrastructure` | files mounted into local containers |

Each service that stores something has its own database and user, and does not start without its `SPRING_DATASOURCE_*` settings. The `local` profile has them for development; use it when starting from the IDE. Flyway migrations live in `src/main/resources/db/migration`.
