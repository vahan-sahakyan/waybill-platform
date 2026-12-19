#!/usr/bin/env bash
# who gets in, and how much they may ask
source "$(dirname "$0")/lib.sh"
trap 'docker compose start keycloak >/dev/null 2>&1 || true; rm -f "$BODY"' EXIT

status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

say "One door"
expect "no token" 401 "$(status "$GATEWAY/v1/declarations")"
expect "a changed token" 401 "$(status -H "$(bearer trader)x" "$GATEWAY/v1/declarations")"
expect "trader asks for an officer's work" 403 "$(status -H "$(bearer trader)" -X POST "$GATEWAY/v1/reviews/next")"
expect "a service without a route" 404 "$(status -H "$(bearer trader)" "$GATEWAY/v1/duty-quotes")"

say "Somebody gets around the gateway"
expect "declarations checks the token itself" 401 "$(status http://localhost:8091/v1/declarations)"

say "One user sends 500 requests at once"
codes=$(curl -s -Z --parallel-max 100 -o /dev/null -w '%{http_code}\n' -H "$(bearer trader)" "$GATEWAY/v1/declarations?n=[1-500]")
refused=$(grep -c 429 <<<"$codes" || true)
[[ $refused -gt 0 ]] || { echo "  FAIL  nothing was refused" >&2; exit 1; }
ok "answered $(grep -c 200 <<<"$codes"), refused with 429: $refused"
call officer GET /v1/declarations/00000000-0000-0000-0000-000000000000
expect "the officer does not notice" 404 "$CODE"
sleep 2

say "Keycloak stops"
docker compose stop keycloak >/dev/null 2>&1
call trader GET /v1/declarations
expect "who is logged in stays in" 200 "$CODE"
docker compose start --wait keycloak >/dev/null 2>&1
ok "it is back: $(token trader >/dev/null && echo new logins work)"
