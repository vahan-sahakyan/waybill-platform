#!/usr/bin/env bash
# officers search, and the search index is slow, gone or down
source "$(dirname "$0")/lib.sh"
trap 'docker compose unpause elasticsearch >/dev/null 2>&1 || true; rm -f "$BODY"' EXIT

found() { # query, wanted total: waits up to a minute
	for _ in $(seq 120); do
		call officer GET "/v1/search?$1"
		[[ $CODE == 200 && "$(field .total)" == "$2" ]] && return
		sleep 0.5
	done
	echo "  FAIL  $1: wanted $2, got $CODE $(field .total)" >&2
	exit 1
}

say "An officer looks for a declaration"
ref="search-$(uuidgen)"
call trader POST /v1/declarations "$(goods "$ref" 0901.21 1000)"
id=$(field .id)
sleep 2
call officer GET "/v1/search?q=$ref"
expect "a draft is its trader's business" 0 "$(field .total)"
call trader POST "/v1/declarations/$id/lodge"
found "q=$ref" 1
ok "lodged, and found"
call officer GET "/v1/search?q=dmeo%20good&origin=BR"
expect "two typos still find the goods" true "$(field '.total > 0')"

say "Elasticsearch hangs"
docker compose pause elasticsearch >/dev/null 2>&1
call officer GET "/v1/search?q=$ref"
expect "search, after ${TOOK}s" 503 "$CODE"
ref2="search-$(uuidgen)"
call trader POST /v1/declarations "$(goods "$ref2" 0901.21 1000)"
call trader POST "/v1/declarations/$(field .id)/lodge"
expect "lodging, after ${TOOK}s" 200 "$CODE"
docker compose unpause elasticsearch >/dev/null 2>&1
found "q=$ref2" 1
ok "it is back, and catches up"

say "Somebody deletes the index"
curl -sf -X DELETE http://localhost:9210/declarations-v1 >/dev/null
found "q=$ref" 1
ok "built again from the database"
