#!/bin/sh
set -eu
export ROSTER_SYNC_STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
dir="$(mktemp -d)"
trap 'rm -f "$dir/rosters.json"; rmdir "$dir"' EXIT
if ! timeout --kill-after=10s 4m node /app/exporter/update-rosters.js --sync-export "$dir/rosters.json"; then
    timeout --kill-after=10s 2m java -jar /app/app.jar sync-rosters --fetch-failed
    exit 1
fi
case "${ROSTER_SYNC_MODE:---dry-run}" in
    --apply|--dry-run) ;;
    *) echo "Invalid roster sync mode" >&2; exit 1 ;;
esac
timeout --kill-after=10s 3m java -jar /app/app.jar sync-rosters \
    "$dir/rosters.json" /app/manifest.json "${ROSTER_SYNC_MODE:---dry-run}"
