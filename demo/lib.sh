# helpers for the demo scripts
set -euo pipefail

DECLARATIONS=http://localhost:8091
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

# call USER METHOD PATH [JSON]: the status goes to $CODE, the time to $TOOK, the body to $BODY
call() {
	read -r CODE TOOK < <(curl -s -o "$BODY" -w '%{http_code} %{time_total}\n' -u "$1:$1" -X "$2" \
		-H 'Content-Type: application/json' ${4:+-d "$4"} "$DECLARATIONS$3")
}

field() { jq -r "$1" "$BODY"; }

goods() { # clientRef, goods code, value
	printf '{"clientRef":"%s","lines":[{"goodsCode":"%s","description":"demo goods","origin":"BR","quantity":10,"customsValue":%s}]}' "$1" "$2" "$3"
}

lodge() { # prints the id of a new lodged declaration
	call trader POST /v1/declarations "$(goods "demo-$(uuidgen)" 0901.21 "${1:-1000}")"
	local id
	id=$(field .id)
	call trader POST "/v1/declarations/$id/lodge"
	echo "$id"
}

# the same call many times at once, prints one status per line
at_once() { # times, USER METHOD PATH
	seq "$1" | xargs -P "$1" -I{} curl -s -o /dev/null -w '%{http_code}\n' -u "$2:$2" -X "$3" "$DECLARATIONS$4"
}
