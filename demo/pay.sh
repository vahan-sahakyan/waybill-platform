#!/usr/bin/env bash
# the bank confirms what one declaration owes
source "$(dirname "$0")/lib.sh"
id=${1:?which declaration: make pay ID=...}
call officer GET "/v1/declarations/$id"
expect "status" ASSESSED "$(field .status)"
bank /payments "$(payment "pay-$(uuidgen)" "$id" "$(field .totalDuty)")"
expect "paid" 204 "$CODE"
until_is "$id" .status RELEASED
ok "goods released"
