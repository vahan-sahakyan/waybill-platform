#!/usr/bin/env bash
# one declaration from draft to assessed, then what happens when things go wrong
source "$(dirname "$0")/lib.sh"
trap 'docker compose unpause tariff >/dev/null 2>&1 || true; rm -f "$BODY"' EXIT

# take what an earlier run left in the queue
CODE=200
while [[ $CODE == 200 ]]; do call officer POST /v1/reviews/next; done

say "A declaration goes from draft to assessed"
id=$(for_officer)
call officer POST /v1/reviews/next
expect "officer takes the oldest one" "$id" "$(field .id)"
call officer POST "/v1/reviews/$id/assess"
expect "status" ASSESSED "$(field .status)"
expect "duty, 7.5% of 20000" 1500 "$(field '.totalDuty | floor')"
expect "audit trail" "DRAFT LODGED UNDER_REVIEW ASSESSED" "$(field '[.history[].to] | join(" ")')"

say "The same declaration sent twice"
ref="demo-$(uuidgen)"
call trader POST /v1/declarations "$(goods "$ref" 0901.21 1000)"
first=$(field .id)
expect "first" 201 "$CODE"
call trader POST /v1/declarations "$(goods "$ref" 0901.21 1000)"
expect "second" 200 "$CODE"
expect "same declaration" "$first" "$(field .id)"

say "20 requests for the next declaration at once, 10 waiting"
for _ in $(seq 10); do for_officer >/dev/null; done
codes=$(at_once 20 officer POST /v1/reviews/next)
expect "got one" 10 "$(grep -c 200 <<<"$codes")"
expect "got nothing" 10 "$(grep -c 204 <<<"$codes")"

say "The tariff service hangs"
id=$(for_officer)
call officer POST /v1/reviews/next
docker compose pause tariff >/dev/null 2>&1
call officer POST "/v1/reviews/$id/assess"
expect "assess, after ${TOOK}s" 503 "$CODE"
at_once 10 officer POST "/v1/reviews/$id/assess" >/dev/null &
sleep 0.5
call trader GET "/v1/declarations/$id"
expect "reading while 10 are waiting, after ${TOOK}s" 200 "$CODE"
expect "status has not changed" UNDER_REVIEW "$(field .status)"
wait
call officer POST "/v1/reviews/$id/assess"
expect "circuit breaker open, refused after ${TOOK}s" 503 "$CODE"

say "The tariff service is back"
docker compose unpause tariff >/dev/null 2>&1
for _ in $(seq 20); do
	call officer POST "/v1/reviews/$id/assess"
	[[ $CODE == 200 ]] && break
	sleep 1
done
expect "assess" 200 "$CODE"
expect "status" ASSESSED "$(field .status)"
