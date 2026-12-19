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
| Rates change later | Assessed duty keeps its rate and tariff version | `declaration_line` |
| Something fails halfway through a move | Neither the status nor the audit row is saved | `Declaration.become` |

## Run it

Needs Docker. Tests and the IDE also need JDK 21.

```bash
make up      # postgres, kafka, declarations on :8091, tariff on :8092, risk on :8093, payments on :8094
make demo    # the problems above, against the running services
make load    # a million declarations, then the list query with and without its index
make test    # formatting and tests
make fmt     # format the code
make clean   # stop and delete the data

make run S=tariff                      # one service from source, with postgres and kafka
make replay TOPIC=declaration.lodged   # send dead letters again
```

The databases are created on the first start only: after pulling a new service, run `make clean` once.

## In a cluster

Needs `k3d`, `kubectl` and `helm`, about 3 GB of memory.

```bash
make cluster-test   # this checkout in a throwaway cluster, with a good and a bad rollout
make cluster-up     # what waybill-gitops says, kept in sync by Argo CD
make cluster-demo   # the payment failures, against that cluster
make cluster-down
```

```
merge to main -> tests, demos, a rollout in k3d -> images pushed -> [deploy] commit in waybill-gitops -> Argo CD
```

Going back is `git revert` of the `[deploy]` commit. The services answer on `http://declarations.localhost:8090` and `http://payments.localhost:8090`.

## API

Basic auth. Compose has the users `trader` and `officer`, each with its name as password.

| Call | Who | Result |
|---|---|---|
| `POST /v1/declarations` | trader | 201, or 200 with the existing one for a repeated `clientRef` |
| `PUT /v1/declarations/{id}` | trader | needs `If-Match: <version>`, 412 if it changed since |
| `POST /v1/declarations/{id}/lodge`, `/cancel` | trader | 409 for a move that is not allowed |
| `GET /v1/declarations/{id}` | its trader, any officer | lines and history; 404 for anyone else |
| `GET /v1/declarations?status=&after=` | trader | newest 50, `after` is the last id of the previous page |
| `POST /v1/reviews/next` | officer | takes the oldest lodged one, 204 if none |
| `POST /v1/reviews/{id}/assess` | the officer who took it | 503 if `tariff` is down, nothing changed |
| `POST /v1/reviews/{id}/reject` | the officer who took it | needs a `reason` |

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
declarations -- declaration.assessed -> payments
declarations <------ duty.paid ------- payments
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
| `services/declarations` | declarations, their states and audit trail |
| `services/tariff` | duty rates and their versions |
| `services/risk` | rules that pick a lane |
| `services/payments` | what is owed, what the bank sent, the nightly comparison |
| `contracts` | the events between services, nothing else |
| `libs/messaging` | outbox, relay, retries and dead letters |
| `demo` | scripts behind `make demo` |
| `load` | scripts behind `make load` |
| `docs/adr` | decisions and what they cost |
| `deploy` | Helm charts, settings per service, the k3d cluster |
| `infrastructure` | files mounted into local containers |

Each service has its own database and user, and does not start without its `SPRING_DATASOURCE_*` settings. The `local` profile has them for development; use it when starting from the IDE. Flyway migrations live in `src/main/resources/db/migration`.
