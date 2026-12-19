#!/usr/bin/env bash
# replaces the running version in a cluster, while requests keep coming
source "$(dirname "$0")/lib.sh"
CODES=$(mktemp)
trap 'kill "${traffic:-}" 2>/dev/null || true; rm -f "$BODY" "$CODES"' EXIT

k() { kubectl -n waybill "$@"; }

start_traffic() {
	: >"$CODES"
	while :; do
		curl -s -m 5 -o /dev/null -w '%{http_code}\n' -u trader:trader "$DECLARATIONS/v1/declarations" >>"$CODES" || true
	done &
	traffic=$!
}
stop_traffic() {
	kill "$traffic"
	wait "$traffic" 2>/dev/null || true
	expect "failed, of $(wc -l <"$CODES" | tr -d ' ') requests" 0 "$(grep -vc '^200$' "$CODES" || true)"
}

say "A new version replaces the old one"
before=$(k get pod -l app=declarations -o name)
start_traffic
k rollout restart deploy/declarations >/dev/null
k rollout status deploy/declarations --timeout=180s >/dev/null
sleep 10 # the old pod finishes
stop_traffic
[[ "$(k get pod -l app=declarations -o name)" != "$before" ]] && ok "another pod answers now"

say "A version that cannot start"
start_traffic
k set env deploy/declarations SPRING_DATASOURCE_URL=jdbc:postgresql://nowhere:5432/declarations >/dev/null
if k rollout status deploy/declarations --timeout=45s >/dev/null 2>&1; then
	echo "  FAIL  the broken version was rolled out" >&2
	exit 1
fi
ok "never ready, so it gets no requests"
stop_traffic
k rollout undo deploy/declarations >/dev/null
k rollout status deploy/declarations --timeout=180s >/dev/null
ok "rolled back"
