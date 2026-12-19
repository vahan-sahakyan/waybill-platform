#!/usr/bin/env bash
# installs this checkout into a throwaway k3d cluster and tries a good and a bad rollout
set -euo pipefail
cd "$(dirname "$0")/.."

CLUSTER=waybill-test
SERVICES="declarations tariff risk payments transit notices gateway"
export GATEWAY=http://waybill.localhost:8090 LOGIN=http://login.localhost:8090
# an own file, so the current context of kubectl stays what it was
KUBECONFIG=$(mktemp)
export KUBECONFIG

finish() {
	local code=$?
	if [[ $code != 0 ]]; then
		kubectl -n waybill get pods,httproute || true
		kubectl -n waybill get events --sort-by=.lastTimestamp | tail -30 || true
		for s in $SERVICES; do kubectl -n waybill logs "deploy/$s" --tail=30 || true; done
	fi
	[[ -n "${KEEP:-}" ]] || k3d cluster delete $CLUSTER >/dev/null 2>&1
	rm -f "$KUBECONFIG"
	exit $code
}
trap finish EXIT

k3d cluster create $CLUSTER --config deploy/k3d.yaml --kubeconfig-update-default=false --wait
k3d kubeconfig get $CLUSTER >"$KUBECONFIG"
docker compose build $SERVICES
# shellcheck disable=SC2086
k3d image import -c $CLUSTER $(printf 'waybill-%s:latest ' $SERVICES)

kubectl wait --for=create crd/httproutes.gateway.networking.k8s.io --timeout=180s
kubectl wait --for=condition=Established crd/httproutes.gateway.networking.k8s.io --timeout=60s
kubectl -n waybill apply -f deploy/test-secrets.yaml
# what is on this machine already is not downloaded again
have=$(for i in $({ helm template infra deploy/infra; helm template observability deploy/observability; } | awk '$1 == "image:" {print $2}' | sort -u); do
	docker image inspect "$i" >/dev/null 2>&1 && echo "$i" || true
done)
if [[ -n "$have" ]]; then
	# only the layers for this processor: the others are not here, and the import fails without them
	tar=$(mktemp)
	# shellcheck disable=SC2086
	docker save --platform "linux/$(docker version --format '{{.Server.Arch}}')" -o "$tar" $have
	k3d image import -c $CLUSTER "$tar"
	rm "$tar"
fi
helm -n waybill install infra deploy/infra --wait --timeout 10m
helm -n waybill install observability deploy/observability --wait --timeout 5m
for s in $SERVICES; do
	helm -n waybill install "$s" deploy/service -f "deploy/values/$s.yaml" \
		--set image.repository="waybill-$s" --set image.tag=latest --set memoryRequest=300Mi
done
for s in $SERVICES; do kubectl -n waybill rollout status "deploy/$s" --timeout=180s; done
for _ in $(seq 60); do
	# nobody is logged in, but the gateway answers
	[[ $(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY/v1/declarations") == 401 ]] && break
	sleep 1
done

bash demo/3-payments.sh
bash demo/6-documents.sh
bash demo/rollout.sh

# prometheus gets in where the stranger did not, and nobody asks for metrics from outside
for _ in $(seq 30); do
	up=$(kubectl -n waybill exec deploy/prometheus -- wget -qO- 'http://localhost:9090/api/v1/query?query=sum(up)' | jq -r '.data.result[0].value[1]')
	[[ $up == 7 ]] && break
	sleep 1
done
[[ $up == 7 ]] || { echo "  FAIL  prometheus sees $up of 7 services" >&2; exit 1; }
[[ $(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY/actuator/prometheus") == 404 ]]
echo "  ok    metrics: all seven services, not from outside"
