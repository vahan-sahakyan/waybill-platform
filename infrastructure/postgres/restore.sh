#!/usr/bin/env bash
# puts the whole server back to a moment: restore.sh 2026-01-31T12:00:00Z
# the broken data stays in the volume as broken-<time>, until somebody deletes it
set -euo pipefail
target=$1
docker compose stop postgres >/dev/null 2>&1
docker compose run --rm -T --no-deps --entrypoint sh postgres -s "$target" <<'SH'
set -eu
target=$1
# the last full copy made before that moment; its name is its time
limit=$(echo "$target" | sed 's/\..*//; s/[-:Z]//g')Z
for b in $(ls /backup/base | grep -v part); do
	expr "$b" \< "$limit" >/dev/null && base=$b
done
[ -n "${base:-}" ] || { echo "no backup from before $target" >&2; exit 1; }
echo "from $base, log up to $target"
mv "$PGDATA" "$(dirname "$PGDATA")/broken-$(date -u +%Y%m%dT%H%M%SZ)"
cp -a "/backup/base/$base" "$PGDATA"
# postgres takes an offset here, and no Z
cat >>"$PGDATA/postgresql.auto.conf" <<CONF
restore_command = 'cp /backup/wal/%f %p'
recovery_target_time = '${target%Z}+00'
recovery_target_action = 'promote'
CONF
touch "$PGDATA/recovery.signal"
chown -R postgres "$PGDATA"
SH
docker compose up -d --wait postgres >/dev/null 2>&1
until [[ $(docker compose exec -T postgres psql -U postgres -Atc 'SELECT pg_is_in_recovery()') == f ]]; do sleep 0.5; done
# otherwise the next start would look for the target again
docker compose exec -T postgres psql -q -U postgres -c "ALTER SYSTEM RESET recovery_target_time" \
	-c "ALTER SYSTEM RESET recovery_target_action" -c "ALTER SYSTEM RESET restore_command"
