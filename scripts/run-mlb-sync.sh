#!/bin/sh
set -eu
exec java -jar /app/app.jar sync-mlb "${MLB_SYNC_MODE:---dry-run}"
