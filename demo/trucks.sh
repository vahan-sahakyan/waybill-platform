#!/usr/bin/env bash
# a dozen trucks drive for two minutes, one gets lost on the way and comes back
source "$(dirname "$0")/lib.sh"
STEPS=${STEPS:-60}
run=$(date +%H%M%S)
trips=()
finish() {
	TOKEN_officer=$(token officer)
	for trip in ${trips[@]+"${trips[@]}"}; do call officer POST "/v1/transit/trips/$trip/end"; done
	rm -f "$BODY"
}
trap finish EXIT

for n in $(seq 0 11); do
	route=$([[ $((n % 2)) == 0 ]] && echo north || echo east)
	call officer POST /v1/transit/trips "{\"truckId\":\"truck-$run-$n\",\"route\":\"$route\"}"
	expect "truck $n takes $route" 201 "$CODE"
	trips+=("$(field .id)")
done

say "On the way: http://localhost:5173/#/trucks"
for step in $(seq 0 "$STEPS"); do
	jq -nr --arg run "$run" --argjson done "$(jq -n "$step / $STEPS")" '
		[[0, 0], [0.8, 0.3], [1.5, 0.2]] as $north | [[0, 0], [-0.2, 0.9], [0.1, 1.8]] as $east
		| range(12) as $n
		| (if $n % 2 == 0 then $north else $east end) as $route
		# each a little ahead of the one before, 2 is the end of the second piece
		| ([1.5 * $done + $n * 0.045, 1.999] | min) as $at
		| ($at | floor) as $piece | ($at - $piece) as $part
		| [0, 1 | $route[$piece][.] + ($route[$piece + 1][.] - $route[$piece][.]) * $part] as [$latitude, $longitude]
		| (if $n == 5 and $done > 0.35 and $done < 0.7 then 0.18 else 0 end) as $lost
		| "truck-\($run)-\($n)" as $truck
		| "\($truck)\t\({truckId: $truck, at: (now | floor | todate), latitude: ($latitude + $lost), longitude: $longitude} | tojson)"'
	sleep 2
done | kafka kafka-console-producer --topic truck.position --reader-property parse.key=true
ok "all trips are over"
