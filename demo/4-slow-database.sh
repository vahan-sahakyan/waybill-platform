#!/usr/bin/env bash
# a lock makes every query hang, and 30 requests arrive for 10 connections
source "$(dirname "$0")/lib.sh"

say "Somebody locks the declaration table for 8 seconds"
call trader GET /v1/declarations
expect "before" 200 "$CODE"
docker compose exec -T postgres psql -q -U postgres declarations \
	-c "BEGIN; LOCK TABLE declaration IN ACCESS EXCLUSIVE MODE; SELECT pg_sleep(8); COMMIT" >/dev/null </dev/null &
sleep 1
at_once 30 trader GET /v1/declarations >/dev/null &
sleep 1
call trader GET /v1/declarations
expect "one more request, after ${TOOK}s" 503 "$CODE"
expect "the instance stays in service" 200 \
	"$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:8091/actuator/health/readiness")"
wait
call trader GET /v1/declarations
expect "after" 200 "$CODE"
