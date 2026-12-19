#!/usr/bin/env bash
# many trucks for some minutes. Does transit keep up, and is every position there
set -euo pipefail
export TRUCKS=${TRUCKS:-120000} MINUTES=${MINUTES:-1}
sql() { docker compose exec -T postgres psql -U postgres -At transit -c "$1"; }
lag() {
	docker compose exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
		--describe --group transit 2>/dev/null | awk '$2 == "truck.position" {n += $6} END {print n + 0}'
}

docker compose --profile load build -q trucks
sql "TRUNCATE position, truck, trip CASCADE" >/dev/null
# every tenth truck is watched, and every tenth of those strays
sql "INSERT INTO trip (truck_id, route_id) SELECT 'T' || n, 'north' FROM generate_series(2, $TRUCKS - 1, 10) n" >/dev/null

echo "$TRUCKS trucks, once a minute, for $MINUTES min"
log=$(mktemp)
docker compose --profile load run --rm -T trucks >"$log" 2>&1 &
trucks=$!
max=0
while kill -0 $trucks 2>/dev/null; do
	now=$(lag)
	((now > max)) && max=$now
	printf '%s  behind by %s\n' "$(date +%T)" "$now"
	sleep 10
done
wait $trucks || { tail -20 "$log"; exit 1; }
start=$SECONDS
until [[ $(lag) == 0 ]]; do sleep 1; done

grep -o 'done: .*' "$log"
different=$(grep -o 'different=[0-9]*' "$log" | cut -d= -f2)
echo "most behind:    $max messages"
echo "caught up:      $((SECONDS - start)) s after the last one"
stored=$(sql "SELECT count(*) FROM position")
echo "stored:         $stored of $different"
echo "alerts:         $(sql "SELECT count(*) FROM alert WHERE kind = 'OFF_ROUTE'")"
echo "size on disk:   $(sql "SELECT pg_size_pretty(sum(pg_total_relation_size(inhrelid))) FROM pg_inherits WHERE inhparent = 'position'::regclass")"
[[ $stored == "$different" ]]
