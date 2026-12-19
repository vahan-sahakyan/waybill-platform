#!/usr/bin/env bash
# replaces the running version in a cluster, while requests keep coming
source "$(dirname "$0")/lib.sh"
CODES=$(mktemp)
trap 'kill "${traffic:-}" 2>/dev/null || true; rm -f "$BODY" "$CODES"' EXIT

k() { kubectl -n waybill "$@"; }

start_traffic() {
	: >"$CODES"
	while :; do
		curl -s -m 5 -o /dev/null -w '%{http_code}\n' -H "$(bearer trader)" "$GATEWAY/v1/declarations" >>"$CODES" || true
		sleep 0.05 # stays under the rate limit
	done &
	traffic=$!
}
stop_traffic() {
	kill "$traffic"
	wait "$traffic" 2>/dev/null || true
	sort "$CODES" | uniq -c | awk '$2 != 200 {print "  status " $2 ": " $1}'
	expect "failed, of $(wc -l <"$CODES" | tr -d ' ') requests" 0 "$(grep -vc '^200$' "$CODES" || true)"
}

for s in declarations gateway; do
	say "A new version of $s replaces the old one"
	before=$(k get pod -l app=$s -o name)
	start_traffic
	k rollout restart deploy/$s >/dev/null
	k rollout status deploy/$s --timeout=180s >/dev/null
	sleep 10 # the old pod finishes
	stop_traffic
	[[ "$(k get pod -l app=$s -o name)" != "$before" ]]
	ok "another pod answers now"
done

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

say "A pod tries to get around the gateway"
k delete pod stranger --ignore-not-found >/dev/null
k apply -f - >/dev/null <<'YAML'
apiVersion: v1
kind: Pod
metadata: {name: stranger}
spec:
  restartPolicy: Never
  securityContext: {runAsNonRoot: true, runAsUser: 70, seccompProfile: {type: RuntimeDefault}}
  containers:
    - name: stranger
      image: postgres:18.6-alpine
      securityContext: {allowPrivilegeEscalation: false, capabilities: {drop: [ALL]}}
      command:
        - sh
        - -c
        - |
          for to in "keycloak 8080" "declarations 8091" "tariff 8092" "payments 8094" "elasticsearch 9200" "rabbitmq 5672"; do
            nc -z -w 3 $to && echo "${to% *} open" || echo "${to% *} closed"
          done
YAML
k wait pod/stranger --for=jsonpath='{.status.phase}'=Succeeded --timeout=60s >/dev/null
# keycloak is open to all, so the pod does have a network
expect "reaches" "keycloak open, declarations closed, tariff closed, payments closed, elasticsearch closed, rabbitmq closed" \
	"$(k logs stranger | paste -sd, - | sed 's/,/, /g')"
k delete pod stranger >/dev/null
