#!/usr/bin/env bash
# what a bank can do wrong
source "$(dirname "$0")/lib.sh"

assessed() { # prints the id of a new one that owes 75
	local id
	id=$(lodge 1000)
	until_is "$id" .status ASSESSED
	echo "$id"
}

run=$(uuidgen)

say "The bank says paid, twice"
id=$(assessed)
first=$(payment "$run-1" "$id" 75)
bank /payments "$first"
expect "first" 204 "$CODE"
bank /payments "$first"
expect "second" 204 "$CODE"
until_is "$id" .status RELEASED
expect "goods released once" "ASSESSED PAID RELEASED" "$(field '[.history[-3:][].to] | join(" ")')"

say "Two halves at the same moment"
id=$(assessed)
a=$(payment "$run-2" "$id" 37.5)
b=$(payment "$run-3" "$id" 37.5)
bank /payments "$a" &
bank /payments "$b" &
wait
until_is "$id" .status RELEASED
ok "status: $(field .status)"

say "Somebody else says paid"
id=$(assessed)
bank /payments "$(payment "$run-x" "$id" 75)" wrong-secret
expect "refused" 401 "$CODE"

say "The callback never comes, the nightly statement has it"
lost=$(payment "$run-4" "$id" 75)
bank "/statements/$TODAY" "[$first,$a,$b,$lost]"
expect "statement" 200 "$CODE"
expect "recovered" true "$(field ".recovered | index(\"$run-4\") != null")"
until_is "$id" .status RELEASED
ok "status: $(field .status)"
