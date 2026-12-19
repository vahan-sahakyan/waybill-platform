#!/usr/bin/env bash
# a full copy next to the archived log. Both together can go back to any second after it
set -euo pipefail
name=$(date -u +%Y%m%dT%H%M%SZ)
docker compose exec -T -u postgres postgres pg_basebackup -U postgres \
	--pgdata="/backup/base/$name.part" --checkpoint=fast --wal-method=none --no-password 2>&1 |
	grep -v "NOTICE" >&2 || true
# renamed last: a half-finished copy never looks like a backup
docker compose exec -T -u postgres postgres sh -c \
	"pg_verifybackup --no-parse-wal '/backup/base/$name.part' >/dev/null && mv '/backup/base/$name.part' '/backup/base/$name'"
echo "$name"
