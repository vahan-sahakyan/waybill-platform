# helpers for the demo scripts
set -euo pipefail

GATEWAY=${GATEWAY:-http://localhost:8095}
LOGIN=${LOGIN:-http://localhost:8096}
BODY=$(mktemp)
trap 'rm -f "$BODY"' EXIT

say() { printf '\n\033[1m%s\033[0m\n' "$*"; }
ok() { printf '  ok    %s\n' "$*"; }

expect() { # what, wanted, got
	if [[ "$2" == "$3" ]]; then ok "$1: $3"; else
		printf '  FAIL  %s: wanted %s, got %s\n' "$1" "$2" "$3" >&2
		exit 1
	fi
}

token() { # user: the password is the same word
	curl -sf "$LOGIN/realms/waybill/protocol/openid-connect/token" \
		-d grant_type=password -d client_id=waybill-cli -d "username=$1" -d "password=$1" | jq -er .access_token
}
# good for five minutes, each script gets its own
TOKEN_trader=$(token trader)
TOKEN_officer=$(token officer)
bearer() { # user
	local name="TOKEN_$1"
	printf 'Authorization: Bearer %s' "${!name}"
}

# call USER METHOD PATH [JSON]: the status goes to $CODE, the time to $TOOK, the body to $BODY
call() {
	read -r CODE TOOK < <(curl -s -o "$BODY" -w '%{http_code} %{time_total}\n' -H "$(bearer "$1")" -X "$2" \
		-H 'Content-Type: application/json' ${4:+-d "$4"} "$GATEWAY$3")
}

field() { jq -r "$1" "$BODY"; }

goods() { # clientRef, goods code, value
	printf '{"clientRef":"%s","lines":[{"goodsCode":"%s","description":"demo goods","origin":"BR","quantity":10,"customsValue":%s}]}' "$1" "$2" "$3"
}

lodge() { # prints the id of a new lodged declaration: value, goods code
	call trader POST /v1/declarations "$(goods "demo-$(uuidgen)" "${2:-0901.21}" "$1")"
	local id
	id=$(field .id)
	call trader POST "/v1/declarations/$id/lodge"
	echo "$id"
}

for_officer() { # prints the id of a new one that is waiting for an officer
	local id
	id=$(lodge 20000)
	until_is "$id" .lane YELLOW
	echo "$id"
}

until_is() { # id, field, wanted: waits up to a minute
	for _ in $(seq 120); do
		call trader GET "/v1/declarations/$1"
		[[ "$(field "$2")" == "$3" ]] && return
		sleep 0.5
	done
	echo "  FAIL  $2 of $1: wanted $3, still $(field "$2")" >&2
	exit 1
}

# with make dev a service is a process on this machine, otherwise a container
from_source() { pgrep -f "/services/$1/target/classes" || true; }
hang() { # service: keeps its port, answers nothing
	local pid
	pid=$(from_source "$1")
	if [[ -n $pid ]]; then kill -STOP $pid; else docker compose pause "$1" >/dev/null 2>&1; fi
}
resume() { # service
	local pid
	pid=$(from_source "$1")
	if [[ -n $pid ]]; then kill -CONT $pid; else docker compose unpause "$1" >/dev/null 2>&1; fi
}

kafka() { # script, arguments
	docker compose exec -T kafka "/opt/kafka/bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"
}

# the same call many times at once, prints one status per line
at_once() { # times, USER METHOD PATH
	seq "$1" | xargs -P "$1" -I{} curl -s -o /dev/null -w '%{http_code}\n' -H "$(bearer "$2")" -X "$3" "$GATEWAY$4"
}

SECRET=local-bank-secret
TODAY=$(date -u +%F)

bank() { # path, json: signed like the bank does it, the status goes to $CODE
	local now signature
	now=$(date +%s)
	signature=$(printf '%s.%s' "$now" "$2" | openssl dgst -sha256 -hmac "${3:-$SECRET}" -r | cut -d' ' -f1)
	CODE=$(curl -s -o "$BODY" -w '%{http_code}' -H 'Content-Type: application/json' \
		-H "X-Bank-Timestamp: $now" -H "X-Bank-Signature: $signature" -d "$2" "$GATEWAY/v1/bank$1")
}

payment() { # bank reference, declaration, amount
	printf '{"bankRef":"%s","declarationId":"%s","amount":%s,"paidAt":"%sT00:00:00Z"}' "$1" "$2" "$3" "$TODAY"
}
