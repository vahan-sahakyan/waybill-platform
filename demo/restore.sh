#!/usr/bin/env bash
# somebody deletes everything. How much is lost, and how long does it take to get it back
source "$(dirname "$0")/lib.sh"
sql() { docker compose exec -T postgres psql -U postgres -At "$1" -c "$2"; }
state() { sql declarations "SELECT count(*), coalesce(sum(total_value), 0) FROM declaration"; }

say "A full copy, and work goes on"
backup=$(bash infrastructure/postgres/backup.sh)
ok "backup $backup, $(docker compose exec -T postgres du -sh "/backup/base/$backup" | cut -f1)"
for _ in 1 2 3; do lodge 1000 >/dev/null; done
last=$(lodge 1234)
until_is "$last" .status ASSESSED
before=$(state)
ok "declarations and their value: $before"
sleep 1
moment=$(sql postgres "SELECT to_char(clock_timestamp() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')")
sleep 1

say "TRUNCATE in the wrong window"
sql declarations "TRUNCATE declaration CASCADE" >/dev/null
expect "left" "0|0" "$(state)"

say "Back to $moment"
# what is not archived yet would be up to a minute
sql postgres "SELECT pg_switch_wal()" >/dev/null
start=$SECONDS
docker compose stop gateway declarations payments risk tariff transit notices keycloak >/dev/null 2>&1
bash infrastructure/postgres/restore.sh "$moment"
# its versions can be ahead of the database now, and it would refuse older ones
curl -s -o /dev/null -X DELETE http://localhost:9210/declarations-v1
docker compose up -d --wait gateway declarations payments risk tariff transit notices keycloak >/dev/null 2>&1
ok "everything answers again after $((SECONDS - start)) s"
expect "declarations and their value" "$before" "$(state)"
call trader GET "/v1/declarations/$last"
expect "the last one before it happened" ASSESSED "$(field .status)"
last=$(lodge 1000)
until_is "$last" .status ASSESSED
ok "and new ones work"
docker compose exec -T postgres sh -c 'rm -rf "$(dirname "$PGDATA")"/broken-*'
