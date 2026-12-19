#!/usr/bin/env bash
# goods are released while the mail server is gone. The certificate still arrives
source "$(dirname "$0")/lib.sh"
MAIL=${MAIL:-http://localhost:8098}
SECRET=local-bank-secret

mails() { # declaration id: the subjects, newest first
	curl -s "$MAIL/api/v1/search" --get --data-urlencode "query=$1" | jq -r '[.messages[].Subject] | join(", ")'
}
until_mailed() { # declaration id, wanted
	for _ in $(seq 120); do
		[[ "$(mails "$1")" == "$2" ]] && return
		sleep 0.5
	done
	echo "  FAIL  mails: wanted '$2', got '$(mails "$1")'" >&2
	exit 1
}
in_queue() { docker compose exec -T rabbitmq rabbitmqctl -q list_queues name messages | awk -v q="$1" '$1 == q {print $2}'; }
pay() { # declaration id
	local now body
	now=$(date +%s)
	body=$(printf '{"bankRef":"%s","declarationId":"%s","amount":75,"paidAt":"%sT00:00:00Z"}' "$(uuidgen)" "$1" "$(date -u +%F)")
	curl -sf -H 'Content-Type: application/json' -H "X-Bank-Timestamp: $now" \
		-H "X-Bank-Signature: $(printf '%s.%s' "$now" "$body" | openssl dgst -sha256 -hmac $SECRET -r | cut -d' ' -f1)" \
		-d "$body" "$GATEWAY/v1/bank/payments"
}

say "A trader says where mail goes"
call trader PUT /v1/notices/address '{"email":"trader@example.com"}'
expect "saved" 204 "$CODE"

say "Duty is known"
id=$(lodge 1000)
until_mailed "$id" "Duty to pay: 75.0000"
ok "mail: $(mails "$id")"

say "The mail server is gone, and the duty is paid"
docker compose stop mail >/dev/null 2>&1
pay "$id"
until_is "$id" .status RELEASED
ok "released, nothing waits for the mail"
for _ in $(seq 60); do
	(($(in_queue notices.waiting) > 0)) && break
	sleep 0.5
done
(($(in_queue notices.waiting) > 0)) || { echo "  FAIL  nothing is waiting" >&2; exit 1; }
ok "the notice waits for the next attempt"
call trader GET "/v1/notices/$id/certificate"
expect "the certificate is there already" "200 %PDF" "$CODE $(head -c 4 "$BODY")"

say "It is back"
docker compose up -d --wait mail >/dev/null 2>&1
for _ in $(seq 120); do
	[[ "$(mails "$id")" == *"Your goods are released"* ]] && break
	sleep 0.5
done
expect "mails about the release" 1 "$(curl -s "$MAIL/api/v1/search" --get --data-urlencode "query=$id" | jq '[.messages[] | select(.Subject == "Your goods are released" and .Attachments == 1)] | length')"
