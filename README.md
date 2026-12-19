# waybill-platform

A small customs clearance platform in Java: a trader declares goods, the system checks the risk and works out the duty, the bank confirms payment, the goods are released.

A learning project about keeping data correct when things fail or happen at the same time. The country, its rules and its rates are invented.

Deployment state lives in [waybill-gitops](https://github.com/vahan-sahakyan/waybill-gitops).

**In progress:** step 1 of 8, the `declarations` and `tariff` services.

## Run it

Needs Docker. Tests and the IDE also need JDK 21.

```bash
make up      # postgres, declarations on :8091, tariff on :8092
make test    # formatting and tests
make fmt     # format the code
make clean   # stop and delete the data

make run S=tariff   # one service from source, with its database
```

## Layout

| Path | Contents |
|---|---|
| `services/declarations` | declarations, their states and audit trail |
| `services/tariff` | duty rates and their versions |
| `infrastructure` | files mounted into local containers |

Each service has its own database and user, and does not start without its `SPRING_DATASOURCE_*` settings. The `local` profile has them for development; use it when starting from the IDE. Flyway migrations live in `src/main/resources/db/migration`.
