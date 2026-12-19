#!/usr/bin/env bash
# trucks report where they are. Some twice, some late, one takes another road
source "$(dirname "$0")/lib.sh"
truck="demo-$(uuidgen)"

started=$(date +%s)
at() { jq -nr --argjson t "$((started + $1))" '$t | todate'; } # seconds from the start
report() { # seconds from now, latitude, longitude
	printf '%s\t{"truckId":"%s","at":"%s","latitude":%s,"longitude":%s}\n' "$truck" "$truck" "$(at "$1")" "$2" "$3"
}
send() { kafka kafka-console-producer --topic truck.position --reader-property parse.key=true; }
until_alerts() { # wanted
	for _ in $(seq 60); do
		call officer GET "/v1/transit/trips/$trip"
		[[ "$(field '[.alerts[] | select(.closedAt == null) | .kind] | join(" ")')" == "$1" ]] && return
		sleep 0.5
	done
	echo "  FAIL  alerts: wanted '$1', got $(cat "$BODY")" >&2
	exit 1
}

say "A truck starts its trip"
call officer POST /v1/transit/trips "{\"truckId\":\"$truck\",\"route\":\"north\"}"
expect "started" 201 "$CODE"
trip=$(field .id)
call officer POST /v1/transit/trips "{\"truckId\":\"$truck\",\"route\":\"east\"}"
expect "the same truck on another trip" 409 "$CODE"

say "It takes another road"
{ report -600 0.4 0.15; report -540 0.4 0.5; report -480 0.45 0.5; } | send
until_alerts OFF_ROUTE
ok "one alert after two positions"

say "The network was bad: everything again, and a detour from before"
{ report -900 0.4 0.5; report -600 0.4 0.15; echo "$truck	not a position"; report -480 0.45 0.5; report -420 0.4 0.15; } | send
until_alerts ""
ok "back on the route, the alert is closed"
call officer GET "/v1/transit/trips/$trip"
expect "alerts in all" 1 "$(field '.alerts | length')"
call officer POST "/v1/transit/trips/$trip/end"
expect "the trip is over" 200 "$CODE"
