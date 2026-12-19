#!/usr/bin/env bash
# sends the dead letters of a topic to it again. a consumer group remembers which ones were sent
set -euo pipefail

topic=${1:?usage: replay.sh TOPIC}
letters=$(mktemp)
trap 'rm -f "$letters"' EXIT

kafka() { # script, arguments
	docker compose exec -T kafka "/opt/kafka/bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"
}

# read all of them before sending: one that is still broken comes back and would be sent forever
# key and value are separated by a tab, which json never contains unescaped
kafka kafka-console-consumer --topic "$topic-dlt" --group "replay-$topic" \
	--command-property auto.offset.reset=earliest --formatter-property print.key=true \
	--timeout-ms 10000 </dev/null 2>/dev/null >"$letters" || true
if [[ -s $letters ]]; then
	kafka kafka-console-producer --topic "$topic" --reader-property parse.key=true <"$letters"
fi
echo "$(wc -l <"$letters" | tr -d ' ') sent to $topic again"
