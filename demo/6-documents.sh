#!/usr/bin/env bash
# a trader attaches an invoice, the file goes straight to the bucket
source "$(dirname "$0")/lib.sh"
FILE=$(mktemp)
GOT=$(mktemp)
trap 'rm -f "$BODY" "$FILE" "$GOT"' EXIT

announce() { # declaration, file: what is going to be sent
	call trader POST "/v1/declarations/$1/documents" "$(printf \
		'{"name":"invoice.pdf","type":"application/pdf","size":%d,"sha256":"%s"}' \
		"$(wc -c <"$2" | tr -d ' ')" "$(openssl dgst -sha256 -r "$2" | cut -d' ' -f1)")"
}
upload() { # file: to the address of the last announce, with the headers it asks for
	local headers=()
	while IFS= read -r h; do headers+=(-H "$h"); done < <(
		field '.upload.headers | to_entries[] | select(.key | ascii_downcase != "content-length") | "\(.key): \(.value)"')
	curl -s -o /dev/null -w '%{http_code}' -X PUT "${headers[@]}" --data-binary "@$1" "$(field .upload.url)"
}

say "A trader attaches an invoice"
printf '%%PDF demo invoice %s' "$(uuidgen)" >"$FILE"
call trader POST /v1/declarations "$(goods "demo-$(uuidgen)" 0901.21 1000)"
id=$(field .id)
announce "$id" "$FILE"
document=$(field .document.id)
expect "announced" 200 "$CODE"
cp "$BODY" "$BODY.announced"
call trader POST "/v1/declarations/$id/documents/$document/complete"
expect "says it is there before it is" 409 "$CODE"
mv "$BODY.announced" "$BODY"

say "Another file is sent to the signed address"
echo "something else" >"$GOT"
code=$(upload "$GOT")
expect "refused by the bucket" true "$([[ $code == 4* ]] && echo true || echo "$code")"

say "The right one"
expect "uploaded" 200 "$(upload "$FILE")"
call trader POST "/v1/declarations/$id/documents/$document/complete"
expect "complete" 200 "$CODE"
call officer GET "/v1/declarations/$id/documents/$document"
curl -sf -o "$GOT" "$(field .download.url)"
expect "the officer gets the same bytes" yes "$(cmp -s "$FILE" "$GOT" && echo yes || echo no)"
url=$(field .download.url)
expect "the address without its signature" 403 "$(curl -s -o /dev/null -w '%{http_code}' "${url%%\?*}")"
