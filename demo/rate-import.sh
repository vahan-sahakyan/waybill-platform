#!/usr/bin/env bash
# a new tariff comes over from the old system. The import is killed half way, and started again
source "$(dirname "$0")/lib.sh"
ROWS=${ROWS:-200000}
old() { docker compose exec -T oracle sqlplus -s customs/customs@//localhost/FREEPDB1 <<<"SET HEADING OFF FEEDBACK OFF PAGESIZE 0
WHENEVER SQLERROR EXIT FAILURE
$1" | tr -d '[:space:]'; }
new() { docker compose exec -T postgres psql -U postgres -At tariff -c "$1"; }
import() { docker compose --profile oracle run --rm -T "$@" rate-import; }

say "The old system has a new tariff: $ROWS rates, two of them wrong"
docker compose --profile oracle build -q rate-import
docker compose --profile oracle up -d --wait oracle
day=$(old "SELECT TO_CHAR(TRUNC(SYSDATE) + COUNT(DISTINCT valid_from) + 2, 'YYYY-MM-DD') FROM tariff_rates;")
old "INSERT INTO tariff_rates SELECT n + LEVEL, LPAD(LEVEL, 6, '0'), '**', '7,5', DATE '$day'
FROM (SELECT COALESCE(MAX(id), 0) n FROM tariff_rates) CONNECT BY LEVEL <= $ROWS;
UPDATE tariff_rates SET rate = 'free' WHERE valid_from = DATE '$day' AND hs_code = '000011';
UPDATE tariff_rates SET hs_code = '000013' WHERE valid_from = DATE '$day' AND hs_code = '000012';
COMMIT;" >/dev/null
version="(SELECT id FROM tariff_version WHERE valid_from = '$day')"
expect "rates there" "$ROWS" "$(old "SELECT COUNT(*) FROM tariff_rates WHERE valid_from = DATE '$day';")"

say "The import is killed while it copies"
import --name waybill-rate-import >/dev/null 2>&1 &
for _ in $(seq 600); do
	(($(new "SELECT count(*) FROM tariff_rate WHERE version_id = $version") > ROWS / 10)) && break
	sleep 0.1
done
docker kill waybill-rate-import >/dev/null
wait || true
half=$(new "SELECT count(*) FROM tariff_rate WHERE version_id = $version")
((half > 0 && half < ROWS)) || { echo "  FAIL  copied $half of $ROWS when it was killed" >&2; exit 1; }
ok "copied so far: $half of $ROWS"
expect "published" f "$(new "SELECT published_at IS NOT NULL FROM tariff_version WHERE valid_from = '$day'")"

say "Started again"
import 2>&1 | grep -E 'never finished|rates there' | sed 's/.* : /  /'
read=$(new "SELECT read_count FROM batch_step_execution WHERE step_name = 'copy' ORDER BY step_execution_id DESC LIMIT 1")
((read < ROWS)) || { echo "  FAIL  it read everything again" >&2; exit 1; }
ok "read the other $read, not all of them"
expect "published" t "$(new "SELECT published_at IS NOT NULL FROM tariff_version WHERE valid_from = '$day'")"
expect "rates here" $((ROWS - 2)) "$(new "SELECT count(*) FROM tariff_rate WHERE version_id = $version")"
new "SELECT '  ' || trim(goods_code) || ' ' || rate || ': ' || reason FROM rejected_rate WHERE valid_from = '$day' ORDER BY old_id"

say "A quote for that day"
curl -sf localhost:8092/v1/duty-quotes -H 'Content-Type: application/json' \
	-d "{\"date\":\"$day\",\"lines\":[{\"lineNo\":1,\"goodsCode\":\"0901.21\",\"origin\":\"ET\",\"customsValue\":1000}]}" >"$BODY"
expect "duty on 1000 at 7.5 percent" 75 "$(field '.lines[0].dutyAmount | round')"
