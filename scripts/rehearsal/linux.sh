#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(git rev-parse --show-toplevel)"
v5=46e89bc78fc0ed818299383a1f23394ee384d1c2
fantrax_ref=12781d1f07dc17fa4f77d6be8b8bef405ad3f237
mlb_ref=ea991a6590cccac9dc327ba01034d8eab799318c
fixture="$PWD/scripts/rehearsal/upstream.cjs"
work=$(mktemp -d)
chmod 755 "$work"
db=uti-phase6e-pg
api=uti-phase6e-api
network=uti-phase6e-local
cleanup() {
  if [[ ${1:-0} != 0 ]]; then docker logs --tail 40 "$api" || true; fi
  docker rm -f "$api" "$db" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
}
trap 'cleanup $?' EXIT
printf '## Phase 6E Linux rehearsal\n\nCommit: `%s`\n\n' "$(git rev-parse HEAD)" | tee -a "$GITHUB_STEP_SUMMARY"
mkdir "$work/v5"
git archive "$v5" | tar -x -C "$work/v5"
docker build -t phase6e-api -f Dockerfile .
docker build -t phase6e-mlb -f Dockerfile.mlb-sync --build-arg MLB_SYNC_EXPORTER_REF="$mlb_ref" .
docker build -t phase6e-fantrax -f "$work/v5/Dockerfile.sync" --build-arg FANTRAX_EXPORTER_REF="$fantrax_ref" "$work/v5"
for image in phase6e-api phase6e-mlb phase6e-fantrax; do
  docker image inspect --format "- $image: {{.Id}} ({{.Os}}/{{.Architecture}}, user {{.Config.User}}, entrypoint {{json .Config.Entrypoint}})" "$image" | tee -a "$GITHUB_STEP_SUMMARY"
  docker run --rm --network none --entrypoint /bin/sh "$image" -ec 'test "$(id -u):$(id -g)" = 10001:10001; test -r /app/app.jar; f=$(mktemp); test -w "$f"; rm "$f"'
done
docker pull postgres:18.7
docker pull curlimages/curl:8.12.1
docker network create --internal "$network"
docker run -d --name "$db" --network "$network" -e POSTGRES_PASSWORD=local-fixture-only postgres:18.7
for i in {1..40}; do
  if docker exec "$db" pg_isready -U postgres >/dev/null 2>&1; then break; fi
  sleep 1
done
admin() { docker exec "$db" psql -X -At -v ON_ERROR_STOP=1 -U postgres "$@"; }
sql() { admin -d uti_rehearsal -c "$1"; }
[[ $(admin -c 'show server_version_num') == 180007 ]]
admin -c "CREATE ROLE fixture_owner LOGIN NOSUPERUSER PASSWORD 'owner-fixture-only'; CREATE ROLE fixture_mlb LOGIN NOSUPERUSER PASSWORD 'mlb-fixture-only';"
admin -c 'CREATE DATABASE uti_rehearsal OWNER fixture_owner'
common=(--network "$network" -e DB_URL="jdbc:postgresql://$db:5432/uti_rehearsal" -e SPRING_PROFILES_ACTIVE=production)
owner=(-e DB_USER=fixture_owner -e DB_PASSWORD=owner-fixture-only)
writer=(-e DB_USER=fixture_mlb -e DB_PASSWORD=mlb-fixture-only)
[[ $(sql "SELECT count(*) FROM pg_roles WHERE rolname IN ('fixture_owner','fixture_mlb') AND NOT rolsuper") == 2 ]]
node "$fixture" "$work/manifest.json"
chmod 644 "$work/manifest.json"
mount_fixture=(-e FANTRAX_API_KEY=synthetic-only --mount "type=bind,src=$fixture,dst=/fixtures/upstream.cjs,readonly" -e NODE_OPTIONS=--require=/fixtures/upstream.cjs)
fantrax() {
  docker run --rm "${common[@]}" "${owner[@]}" "${mount_fixture[@]}" \
    --mount "type=bind,src=$work/manifest.json,dst=/app/manifest.json,readonly" \
    -e ROSTER_SYNC_MODE="$1" phase6e-fantrax
}
fantrax --apply | tee "$work/fantrax-v5.log"
grep -q '"entries":60' "$work/fantrax-v5.log"
[[ $(sql 'SELECT max(version::int) FROM flyway_schema_history WHERE success') == 5 ]]
# Run the production collectors in their image with synthetic upstream responses.
docker run --rm --network none "${mount_fixture[@]}" --entrypoint /bin/sh phase6e-mlb -ec '
  printf "%s\n" "{\"season\":2026,\"leagueId\":\"6cjtuqcvmicf87yd\",\"today\":\"2026-10-01\",\"lookbackDays\":2,\"reconcileLimit\":0,\"budget\":700,\"periods\":[],\"games\":[]}" >/tmp/checkpoint
  node /app/scripts/collect-mlb-sync.mjs /tmp/checkpoint /tmp/period
  cat /tmp/period' > "$work/period.json"
docker run --rm --network none "${mount_fixture[@]}" --entrypoint /bin/sh phase6e-mlb -ec '
  node /app/scripts/collect-mlb-season.mjs "$MLB_SYNC_SEASON_EXPORTER" 2026 /tmp/season /tmp/metrics >&2
  cat /tmp/season' > "$work/season.json"
chmod 644 "$work/"*.json
seed() {
  docker run --rm "${common[@]}" "${owner[@]}" \
    --mount "type=bind,src=$work/$2.json,dst=/tmp/seed.json,readonly" \
    --entrypoint java phase6e-fantrax -jar /app/app.jar "$1" /tmp/seed.json --apply
}
seed import-mlb-stats season
seed import-mlb-periods period
[[ $(sql "SELECT count(*) FROM mlb_period_game") == 585 ]]
fingerprint() {
  docker exec -i "$db" psql -X -At -U postgres -d uti_rehearsal -v ON_ERROR_STOP=1 <<'SQL'
SELECT format('SELECT %L, count(*), md5(string_agg(md5(to_jsonb(t)::text),'','' ORDER BY md5(to_jsonb(t)::text))) FROM public.%I t',tablename,tablename)
FROM pg_tables WHERE schemaname='public' AND tablename NOT IN ('flyway_schema_history','mlb_sync_run','mlb_game_sync_state')
ORDER BY tablename
\gexec
SELECT version,checksum FROM flyway_schema_history WHERE success AND version::int <= 5 ORDER BY installed_rank;
SQL
}
fingerprint > "$work/v5.txt"
docker run -d --name "$api" "${common[@]}" "${owner[@]}" \
  -e PUBLIC_PLAYER_STATS_ENABLED=true -e PUBLIC_CATEGORY_LEADERS_ENABLED=true -e PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED=true \
  -e MLB_ON_DEMAND_CATEGORY_LEADERS_ENABLED=false -e MLB_LIVE_PERIOD_LEADERS_ENABLED=false phase6e-api
http() { docker run --rm --network "$network" curlimages/curl:8.12.1 "$@" "http://$api:8080${path}"; }
path=/actuator/health
for i in {1..40}; do
  if http -fsS --max-time 3 >/dev/null 2>&1; then break; fi
  sleep 1
done
http -fsS
[[ $(sql 'SELECT max(version::int) FROM flyway_schema_history WHERE success') == 6 ]]
fingerprint > "$work/v6.txt"
diff -u "$work/v5.txt" "$work/v6.txt"
for path in '/api/v1/category-leaders?season=2026&onDemand=true' '/api/v1/fantasy-period-leaders?season=2026&period=1&onDemand=true'   '/api/v1/fantasy-periods?season=2026' '/api/v1/player-stats/batting?season=2026&mlbId=900000&size=1'; do
  http -fsS | jq -e '(.freshness == null) and ((.leaders // .periods // .players) | length > 0)' >/dev/null
done
path=/actuator/env; [[ $(http -s -o /dev/null -w '%{http_code}') == 404 ]]
path='/api/v1/fantasy-period-leaders?season=2026&period=1'
[[ $(http -s -X POST -o /dev/null -w '%{http_code}') == 405 ]]
[[ $(http -s -I -o /dev/null -w '%{http_code}') == 200 ]]
fantrax --dry-run | tee "$work/fantrax-v6-dry.log"
grep -q 'Dry run passed' "$work/fantrax-v6-dry.log"
fingerprint > "$work/fantrax-v6.txt"
diff -u "$work/v6.txt" "$work/fantrax-v6.txt"
fantrax --apply | tee "$work/fantrax-v6-apply.log"
grep -q '"entries":60' "$work/fantrax-v6-apply.log"
[[ $(sql 'SELECT count(*) FROM roster_snapshot') == 2 ]]
[[ $(sql 'SELECT count(*) FROM player_asset_identifier') == 60 ]]
docker exec -i "$db" psql -X -v ON_ERROR_STOP=1 -U postgres -d uti_rehearsal <<'SQL'
GRANT USAGE ON SCHEMA public TO fixture_mlb;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO fixture_mlb;
GRANT INSERT(id,season,status,detail), UPDATE(finished_at,status,detail) ON mlb_sync_run TO fixture_mlb;
GRANT INSERT, UPDATE(checked_at) ON mlb_game_sync_state TO fixture_mlb;
GRANT INSERT ON mlb_period_revision,mlb_scoring_period,mlb_period_game,mlb_period_game_fact,mlb_period_leader TO fixture_mlb;
GRANT UPDATE(game_count,minimum_ab,minimum_outs) ON mlb_scoring_period TO fixture_mlb;
GRANT DELETE ON mlb_period_game TO fixture_mlb;
GRANT INSERT ON mlb_stat_observation,mlb_observation_club,mlb_batting_total,mlb_pitching_total,mlb_batting_club,mlb_pitching_club TO fixture_mlb;
GRANT UPDATE ON mlb_batting_total,mlb_pitching_total TO fixture_mlb;
GRANT INSERT(mlb_id,display_name), UPDATE(mlb_id) ON player TO fixture_mlb;
SQL
[[ $(sql "SELECT has_table_privilege('fixture_mlb','roster_snapshot','INSERT,UPDATE,DELETE')") == f ]]
counts() { sql 'SELECT (SELECT count(*) FROM mlb_period_game), (SELECT count(*) FROM mlb_period_revision), (SELECT count(*) FROM mlb_sync_run), (SELECT count(*) FROM mlb_stat_observation)'; }
worker() {
  local mode=$1 stage=$2 status=$3 exit_expected=$4 memory_sample=${5:-false} result=0
  local entry=() command=()
  if [[ "$memory_sample" == true ]]; then
    entry=(--entrypoint /bin/sh)
    command=(-c 'set +e; /bin/sh /app/run-mlb-sync.sh; rc=$?; printf "memory_peak_bytes=%s\n" "$(cat /sys/fs/cgroup/memory.peak)"; exit "$rc"')
  fi
  docker run --rm --memory=1g --memory-swap=1g "${common[@]}" "${writer[@]}" "${mount_fixture[@]}" \
    -e MLB_SYNC_MODE="$mode" -e REHEARSAL_STAGE="$stage" -e MLB_SYNC_SEASON=2026 -e MLB_SYNC_CADENCE=always \
    -e MLB_SYNC_FORCE_RECONCILE=1 -e MLB_SYNC_FORCE_SEASON=1 "${entry[@]}" phase6e-mlb "${command[@]}" \
    > "$work/worker.log" 2>&1 || result=$?
  cat "$work/worker.log"
  [[ $result == "$exit_expected" ]]
  local receipt
  receipt=$(grep '{"event":"mlb_sync"' "$work/worker.log" | tail -1)
  jq -e --arg expected "$status" '.status==$expected' <<< "$receipt" >/dev/null
  if [[ "$memory_sample" == true ]]; then
    local peak
    peak=$(sed -n 's/^memory_peak_bytes=//p' "$work/worker.log")
    [[ "$peak" =~ ^[0-9]+$ && "$peak" -gt 0 && "$peak" -lt 1073741824 ]]
    printf '\n- Combined worker cgroup peak: **%s bytes** (1 GiB enforced, swap disabled).\n' "$peak" | tee -a "$GITHUB_STEP_SUMMARY"
    jq -e '.weeksMetrics.scheduleSource == "FANTRAX" and .weeksMetrics.fantraxRequests == 1 and .weeksMetrics.mlbRequests >= 587 and .seasonMetrics.mlbRequests == 33' <<< "$receipt" >/dev/null
  fi
  printf -- '- MLB worker %s / %s: %s (exit %s)\n' "$mode" "$stage" "$status" "$result" | tee -a "$GITHUB_STEP_SUMMARY"
}
before=$(counts)
worker --dry-run new IMPORTED 0 true
[[ $(counts) == "$before" ]]
worker --apply new IMPORTED 0
[[ $(counts) == '586|2|1|1' ]]
# Expire just the synthetic game's checkpoint so the same box is independently verified.
expire_first() { sql "UPDATE mlb_game_sync_state SET checked_at='2000-01-01' WHERE season=2026 AND game_pk=700001" >/dev/null; }
expire_first
worker --apply new UNCHANGED 0
expire_first
worker --apply correct IMPORTED 0
[[ $(counts) == '586|3|3|1' ]]
[[ $(sql 'SELECT max(home_runs) FROM mlb_period_game_fact WHERE game_pk=700001') == 2 ]]
expire_first
worker --apply correct UNCHANGED 0
worker --apply partial PARTIAL 1
[[ $(counts) == '586|3|5|1' ]]
worker --apply recover UNCHANGED 0
[[ $(counts) == '586|3|6|1' ]]
printf '\nV5 fingerprints and checksums preserved. V6 API, pinned V5 Fantrax worker and restricted MLB writer passed.\n' | tee -a "$GITHUB_STEP_SUMMARY"
