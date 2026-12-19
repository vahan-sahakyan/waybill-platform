#!/usr/bin/env bash
# kafka stops. Does anybody hear about it
source "$(dirname "$0")/lib.sh"
MAILS=http://localhost:8098/api/v1
trap 'docker compose start kafka >/dev/null 2>&1 || true; rm -f "$BODY"' EXIT

mail() { # wanted subject: waits up to three minutes
	for _ in $(seq 180); do
		curl -s "$MAILS/messages" | jq -e --arg s "$1" '.messages | any(.Subject == $s)' >/dev/null && return
		sleep 1
	done
	echo "  FAIL  no mail: $1" >&2
	curl -s http://localhost:9190/api/v1/alerts | jq -c '.data.alerts[] | [.labels.alertname, .state, .value]' >&2
	exit 1
}

say "Prometheus sees every service"
for _ in $(seq 30); do
	up=$(curl -s http://localhost:9190/api/v1/query --data-urlencode 'query=count(up{job="waybill"} == 1)' | jq -r '.data.result[0].value[1]')
	[[ $up == 5 ]] && break
	sleep 1
done
expect "up" 5 "$up"

say "Kafka stops, a trader lodges"
curl -s -X DELETE "$MAILS/messages" >/dev/null
start=$SECONDS
docker compose stop kafka >/dev/null 2>&1
id=$(lodge 1000)
mail "firing: EventsNotSent"
ok "mail after $((SECONDS - start)) s"

say "Kafka is back"
docker compose start --wait kafka >/dev/null 2>&1
until_is "$id" .status ASSESSED
ok "the declaration moved on: $(field .status)"
mail "resolved: EventsNotSent"
ok "and a mail says so"
