#!/usr/bin/env bash
# what happens between services when something is down, broken or repeated
source "$(dirname "$0")/lib.sh"
trap 'docker compose start kafka >/dev/null 2>&1 || true; risk_starts || true; rm -f "$BODY"' EXIT

# from source it hangs instead: this script could not start it again in its window
risk_stops() { if [[ -n $(from_source risk) ]]; then hang risk; else docker compose stop risk >/dev/null 2>&1; fi; }
risk_starts() { if [[ -n $(from_source risk) ]]; then resume risk; else docker compose start risk >/dev/null 2>&1; fi; }

dead_letters() { # topic
	kafka kafka-get-offsets --topic "$1-dlt" | awk -F: '{n += $3} END {print n + 0}'
}

produce() { # topic, key, value
	printf '%s\t%s\n' "$2" "$3" | kafka kafka-console-producer --topic "$1" \
		--reader-property parse.key=true
}

say "The risk service picks a lane"
id=$(lodge 1000)
until_is "$id" .status ASSESSED
expect "cheap coffee goes through by itself" "GREEN system" "$(field '"\(.lane) \(.history[-1].actor)"')"
id=$(lodge 5000 8703.23)
until_is "$id" .lane RED
expect "a car waits for an officer" "LODGED VEHICLE" "$(field '"\(.status) \(.riskReasons[0])"')"

say "Kafka stops, a trader lodges anyway"
docker compose stop kafka >/dev/null 2>&1
id=$(lodge 1000)
call trader GET "/v1/declarations/$id"
expect "lodged, no lane yet" "LODGED null" "$(field '"\(.status) \(.lane)"')"
docker compose start --wait kafka >/dev/null 2>&1
until_is "$id" .status ASSESSED
ok "Kafka is back: $(field .status)"

say "The risk service stops"
risk_stops
id=$(lodge 1000)
risk_starts
until_is "$id" .status ASSESSED
ok "it catches up: $(field .status)"

say "The same event arrives twice"
moves=$(field '.history | length')
produce risk.assessed "$id" "{\"declarationId\":\"$id\",\"lane\":\"RED\",\"reasons\":[]}"
sleep 3
call trader GET "/v1/declarations/$id"
expect "lane" GREEN "$(field .lane)"
expect "moves in the audit trail" "$moves" "$(field '.history | length')"

say "A broken message"
before=$(dead_letters declaration.lodged)
produce declaration.lodged broken '{"not":"a declaration"}'
id=$(lodge 1000)
until_is "$id" .status ASSESSED
ok "the next declaration is not held up: $(field .status)"
expect "set aside" $((before + 1)) "$(dead_letters declaration.lodged)"
