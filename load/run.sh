#!/usr/bin/env bash
# the list query with and without its indexes, and with two ways to write it. needs `make up`
set -euo pipefail
cd "$(dirname "$0")/.."

psql() { docker compose exec -T postgres psql -qAt -U postgres declarations "$@"; }

bench() { # title, query: 10 clients for 5 seconds
	printf '%-52s' "$1"
	docker compose exec -T postgres sh -c 'cat >/tmp/q.sql; pgbench -n -M prepared -c 10 -j 2 -T 5 -f /tmp/q.sql -U postgres declarations 2>/dev/null' <<<"$2" |
		awk '/latency average/ {ms = $4} /^tps/ {printf "%10.2f ms %10.0f/s\n", ms, $3}'
}

if [[ $(psql -c "SELECT count(*) FROM declaration WHERE client_ref LIKE 'seed-%'") == 0 ]]; then
	echo "filling in a million declarations"
	psql <load/seed.sql
fi

COLUMNS="SELECT id, client_ref, status, total_value FROM declaration WHERE trader_id = 'trader'"
REJECTED="$COLUMNS AND status = 'REJECTED' ORDER BY id DESC LIMIT 50;"
DEEP=$(psql -c "SELECT id FROM declaration WHERE trader_id = 'trader' ORDER BY id OFFSET 1000 LIMIT 1")

echo
printf '%-52s%13s%12s\n' "10 clients" "latency" "queries"
psql -c "DROP INDEX IF EXISTS declaration_by_trader_and_status"
bench "20 rejected of 200,000, no index on status" "$REJECTED"
psql -c "CREATE INDEX CONCURRENTLY declaration_by_trader_and_status ON declaration (trader_id, status, id DESC)"
bench "20 rejected of 200,000, index" "$REJECTED"
bench "last page, OFFSET 199000" "$COLUMNS ORDER BY id DESC LIMIT 50 OFFSET 199000;"
bench "last page, id < last seen" "$COLUMNS AND id < '$DEEP' ORDER BY id DESC LIMIT 50;"
