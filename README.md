# waybill-platform

A small customs clearance platform in Java: a trader declares goods, the system checks the risk and works out the duty, the bank confirms payment, the goods are released.

A learning project about keeping data correct when things fail or happen at the same time. The country, its rules and its rates are invented.

Deployment state lives in [waybill-gitops](https://github.com/vahan-sahakyan/waybill-gitops).

**Status:** step 1 of 8, the `declarations` and `tariff` services. Risk checks, payments and deployment come next.

## What it shows

| Problem | What happens | Where |
|---|---|---|
| The same declaration is sent twice | One row, the second call returns the first | unique `(trader_id, client_ref)` |
| Two people edit the same version | One wins, the other gets 412 | `If-Match` and `@Version` |
| 20 officers ask for work at once | Nobody gets the same declaration, nobody waits | [ADR 1](docs/adr/0001-officer-queue-skip-locked.md) |
| The tariff service hangs | 503 after 2 seconds, every other call still answers | [ADR 2](docs/adr/0002-no-transaction-around-remote-calls.md) |
| Rates change later | Assessed duty keeps its rate and tariff version | `declaration_line` |
| Something fails halfway through a move | Neither the status nor the audit row is saved | `Declaration.become` |

## Run it

Needs Docker. Tests and the IDE also need JDK 21.

```bash
make up      # postgres, declarations on :8091, tariff on :8092
make demo    # the problems above, against the running services
make test    # formatting and tests
make fmt     # format the code
make clean   # stop and delete the data

make run S=tariff   # one service from source, with its database
```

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
DRAFT -> LODGED -> UNDER_REVIEW -> ASSESSED
  |                     |
  +-> CANCELLED         +-> REJECTED
```

## Layout

| Path | Contents |
|---|---|
| `services/declarations` | declarations, their states and audit trail |
| `services/tariff` | duty rates and their versions |
| `demo` | scripts behind `make demo` |
| `docs/adr` | decisions and what they cost |
| `infrastructure` | files mounted into local containers |

Each service has its own database and user, and does not start without its `SPRING_DATASOURCE_*` settings. The `local` profile has them for development; use it when starting from the IDE. Flyway migrations live in `src/main/resources/db/migration`.
