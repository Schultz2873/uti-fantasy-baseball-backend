# Phase 6D · Fantasy-week MLB category leaders

## Scope and data sources

The Home cards compare official MLB performance over UTI fantasy scoring periods for informational use. League scoring, standings, awards, payouts and results continue to use their existing sources. Official MLB corrections may change previously published weekly leaders. Ownership is the latest eligible UTI roster snapshot, resolved by MLB ID and hitter or pitcher role. The weekly response includes that snapshot’s date.

| Season | Home coverage | Scoring periods |
| --- | --- | --- |
| 2022 | Standings only | Weekly and season category leaders unavailable |
| 2023–2025 | Full Season | Weekly unavailable until exact Yahoo schedules are recovered |
| 2026 | Fantasy Week and Full Season | 24 verified Fantrax periods. Extended periods 1 and 16. Playoffs 22–24. |
| 2027 | Provisional Fantasy Week schedule | 26 periods at the initial refresh. Extended period 17. Playoffs 24–26. Stats populate as games become final. |

Fantrax league info supplies the scoring period timestamps and playoff start. Store the timestamps in UTC, with the provider’s inclusive end second converted to the exclusive boundary by adding one second. Assign MLB regular-season games by their original official schedule start instant within that interval. A game starting exactly at a cutoff belongs to the next period. Each doubleheader game has its own MLB game ID. Use the completed box score of a suspended game with its original official listing and count it once. Postponed or canceled listings contribute nothing. Use MLB’s official replacement listing when it becomes final.

## Qualification and publication

Use the same 12 category cards and category directions as Full Season. Net stolen bases is SB minus CS. The card labeled SV+H uses saves plus holds minus blown saves. AVG and BAA use hits divided by at-bats. ERA uses earned runs × 27 divided by pitching outs. WHIP uses (walks + hits) × 3 divided by pitching outs. Preserve missing inputs and require a positive denominator. Ties at displayed precision are ordered by MLB ID.

For a period with *G* completed MLB games, hitters qualify for AVG at `max(5, ceil(10 × G / 90))` at-bats. Pitchers qualify for ERA, WHIP and BAA at `max(9, ceil(15 × G / 90))` outs. Ninety completed MLB games represent a six-game slate per club. The minimums are published in the schedule and can rise while a period is in progress.

V5 adds five tables for revision metadata, scoring windows, MLB games, per-game player-role-club facts and precomputed leaders. MLB ID links to the existing player table. Imports can add an MLB-only player when needed. They do not rewrite existing players or create fantasy assets. A single database transaction validates the input, loads the complete season export and materializes winners before the latest revision becomes visible. Exact replays are idempotent. Older observations and incomplete exports missing previously imported games are rejected. The latest raw game facts and historical leaderboard revisions are retained.

## Local workflow

Use an isolated PostgreSQL database restored from V4. Set `DB_URL`, `DB_USER` and `DB_PASSWORD` for that database before starting the jar. This rehearsal used local PostgreSQL 18.7 at `127.0.0.1:55462`, database `uti_phase6d_dev`. Build with Java 21 and `.\mvnw.cmd verify`.

```powershell
New-Item -ItemType Directory -Force target/phase6d
node scripts/export-mlb-fantasy-periods.mjs 2026 6cjtuqcvmicf87yd target/phase6d/2026.json
node scripts/export-mlb-fantasy-periods.mjs 2027 oiz2eqh6mvnrbhzy target/phase6d/2027.json --schedule-only
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2026.json --dry-run
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2026.json --apply
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2027.json --dry-run
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2027.json --apply
```

Flyway runs at CLI startup, including on a dry run. The dry-run transaction rolls back the imported rows. Repeat the 2027 schedule-only command for a schedule refresh before games are imported. After MLB games are available, omit `--schedule-only` and refresh the full season export. Fresh pulls retrieve the latest official box scores. Use `--resume` with a dedicated output location only to resume an interrupted collection using its cached box scores.

`PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED` defaults to false in the production profile and allows GET and HEAD for two exact routes independently of the existing season and player statistics flags.

- `/api/v1/fantasy-periods?season=2026`
- `/api/v1/fantasy-period-leaders?season=2026&period=1`

The local Angular API config enables `fantasyPeriodLeaders`. The publication build enables it in the production configuration after the backend audit below. Home reuses the existing cards, offers a season selector and week controls, selects an active verified window when available and otherwise starts in Full Season. The 2023–2025 selections only offer Full Season. A weekly error or empty week leaves weekly statistics unavailable. The existing whole-feed legacy fallback applies to Full Season.

## Rehearsal results and release preparation

- 2026 loaded 2,339 unique games and 69,778 game facts covering all 24 windows. Local HTTP returned 288 populated cards and 812 leader entries. Confirmed the April 6 cutoff at 20:10 UTC and verified normal, extended and playoff windows.
- 2027 loaded 26 provisional windows with zero games. The 2026 dry run and apply succeeded, and replay returned `UNCHANGED`.
- V5 tables and indexes used 24,657,920 bytes (23.52 MiB). The full import rehearsal, including Java startup, took under 10 seconds per run. The replay took 4.6 seconds. The 24 warm sequential loopback requests averaged 5.6 ms, with a range of 4.1–8.2 ms. These measurements describe this local machine.
- The V4 source restore and V5 rehearsal matched on fingerprints for the 397 fantasy assets and identifiers, 5 local roster snapshots and 1,985 entries, roster-linked player records, and all 8 season observations, 6,054 batting totals and 6,918 pitching totals and associated club rows.
- Backend Maven verification passed all 14 tests. The exporter test passed. Angular passed all 92 tests, the production build and the local API build.

## Production compatibility review · December 13, 2026

The V5 release commit is `0690992f99ed60b6d86ac119ae26ef05e8e154e8` on `master`. Read-only Railway metadata confirmed both production services are on V4 commit `5e74b3e88d4c84a08b3a1e6e6ee8eecf8ca14d65`. The API deployment is `5c3a09ed-2926-4e1c-ae22-b59d06d5b51f`. The worker deployment is `d879f270-4b0d-4e09-a39c-96a67f92349e`, image `sha256:21d0b1df82658749ae88a0ae3a8d8b225b9600bbf6128390996fec7f1a60bfd2`. The worker uses `Dockerfile.sync`, the default image entrypoint, `ROSTER_SYNC_MODE=--apply` and cron `45 13 * * *` UTC. The API has both existing statistics flags enabled and the weekly flag unset.

The rehearsal separately restored `uti-after-v4-2026-12-13.dump` into local PostgreSQL 18.7 database `uti_phase6d_v5_compat` on loopback port 55462. Its SHA-256 was `8afbff3740bb70aa717842ce9dc4b7552c47359e567f841da6d12c7fadc848a6`. All eight baseline counts matched, as did Flyway V1–V4. V5 applied with checksum `-453162280`. Both period exports passed dry-run rollback and apply.

- Built JARs from archives of the exact V4 and V5 revisions. `Dockerfile.sync`, the worker script and the worker manifest are identical across the two commits. Both rehearsed workers ran their checked-in shell entrypoint with local path substitutions and all three raw exporter files fetched at the configured `FANTRAX_EXPORTER_REF=61747fb2bc92b90446b3cea8b35b3421a3c5da0f`. A fixture drawn from the backup replayed Fantrax and MLB responses. The tests used Java 21, Node and Git Bash.
- Each dry run exported 10 teams and 397 entries with zero missing IDs or unresolved players. Both dry runs passed again on Node 24.24.0, matching the Dockerfile's Node major version. Snapshot, entry, audit receipt and identity data did not change. Each local apply added one snapshot and 397 entries. Final local totals were six snapshots and 2,382 entries. Existing asset IDs, Fantrax identifiers, the four original roster snapshots and their rows, all existing player rows, and the season and club statistics fingerprints matched the restore. Weekly table counts also matched before and after both workers.
- V4 Flyway warned that V5 is newer than its migration set and proceeded with validation enabled. This confirms compatibility for the reviewed V4 code and V5 schema. V5 remains the normal production worker.
- The exact V4 API also started on the isolated V5 database and served all four season leaderboards and Phase 6A statistics. The V5 API passed the same checks, plus local HTTP checks with the weekly flag off and on. All 14 V5 backend tests passed with PostgreSQL integration enabled.
- Docker and WSL were unavailable locally. The rehearsal verified the worker logic and the exact Dockerfile inputs. The Linux image build, its nonroot UID/GID 10001 permission checks, and a private worker dry run using live Fantrax remain release gates. No production database connections or Railway changes were made in this review.

## Production backend rollout record

As of December 13, 2026, the V5 backend migration and both period imports are complete. Railway serves the weekly routes with `PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED=true`, the Fantrax worker is back in `--apply`, and `uti-after-v5-2026-12-13.dump` was downloaded and restoration-tested. The downloaded file's SHA-256 is `de485fd2321855b413360bf3f736a0208bf9ead461bff6fc2cd280a695e0e4c1`.

- Compared each of the 24 public weekly responses with the isolated audited V5 API. All 288 category cards, 812 leader entries and 106 tied cards matched on values, MLB IDs, order, club fields, scoring timestamps and qualification metadata. The fresh production revisions have their own UUIDs and observation times.
- Independently joined all 812 entries to the live 397-entry roster via MLB ID and fantasy role. All 556 owned entries and 256 available entries matched snapshot `7333434c-1701-4a6c-823c-fad7cacb5932`, observed December 13, 2026. Confirmed that 2026 periods 1 and 16 are extended and periods 22–24 are playoffs.
- All 26 provisional 2027 windows matched the audited schedule. They have zero games and empty leaderboards. The 2023–2025 weekly endpoints return empty data and the season endpoints still return all 12 cards. The 2022 category endpoints return HTTP 400 and the frontend archive remains standings-only.
- The public API returned the expected CORS headers for the site origin and rejected a foreign origin. GET, HEAD, preflight, invalid-season and restricted-path checks passed. Health, the four season leaderboards, Team roster reads and all four Ohtani season statistics checks passed.

## Frontend publication checkpoint

The Angular production build uses `https://api.utifantasybaseball.com/api/v1` with `fantasyPeriodLeaders: true` and retains the existing Full Season fallback. The build passed all 92 frontend tests and Angular production compilation. Chrome loaded the locally built assets under the site origin and made real production API requests. It verified Full Season and Fantasy Week navigation, 2026 period labels, the provisional 2027 empty state, 2022 archive standings, desktop and mobile widths, season caching, cards staying visible while loading, headshots and current-owner profile navigation.

The frontend is prepared for manual publication. Publish the reviewed Angular changes on the branch watched by GitHub Pages, wait for the Pages workflow to succeed, and smoke-test Home, a historical full season, an extended week, a 2027 empty week and a Team owner link on the published site. For a frontend-only rollback, restore `fantasyPeriodLeaders: false` in the production Angular configuration and publish the previous Home behavior. A private recurring statistics refresh worker remains a later task, along with recovering the exact 2023–2025 Yahoo windows and refreshing the provisional 2027 schedule when Fantrax finalizes it.

## Production rollout runbook

1. In Railway's `production` environment, record the active deployments for `uti-fantasy-baseball-backend` and `fantrax-roster-sync`, the verified backup references and current settings. Keep auto-deploy disabled. Perform the release away from the 13:45 UTC cron window. Confirm the next schedule and the latest finished run in the worker's **Cron Runs** tab or with the CLI below.
2. Wait for any in-flight worker run to finish. In **fantrax-roster-sync → Settings → Deploy**, set the temporary **Start Command** to `/bin/true` and retain `45 13 * * *`. Stage `ROSTER_SYNC_MODE=--dry-run` for defense in depth. Deploy the setting changes and confirm the active deployment metadata shows the no-op override and the last run is finished. Record the baseline SQL output below. If any roster or season import committed since the verified backup, take and restoration-test a fresh pre-V5 dump with the worker paused. Keep any manual roster and season imports paused throughout this window. [Railway start commands](https://docs.railway.com/builds/build-and-start-commands) · [Railway cron commands](https://docs.railway.com/cli/cron)
3. Deploy **uti-fantasy-baseball-backend** at the exact V5 SHA using `Dockerfile`. Dashboard **Deploy Latest Commit** is suitable only after confirming the connected default branch tip is the approved SHA. If the tip has advanced, use Railway's documented exact-commit deployment operation with the full SHA. A plain **Redeploy** reuses the currently deployed commit. Keep `SPRING_PROFILES_ACTIVE=production`, the existing private `DB_URL` with `sslmode=require`, `DB_USER`, `DB_PASSWORD` and `PUBLIC_FRONTEND_ORIGIN`. Keep `PUBLIC_PLAYER_STATS_ENABLED=true` and `PUBLIC_CATEGORY_LEADERS_ENABLED=true`. Explicitly set `PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED=false`. Verify the deployment SHA, Flyway V5 success, health and the unchanged eight baseline counts. The two weekly routes must return 404. [Railway deployment actions](https://docs.railway.com/deployments/deployment-actions) · [Railway exact-commit deployment](https://docs.railway.com/integrations/api/manage-services)
4. Deploy **fantrax-roster-sync** at the same V5 SHA with `RAILWAY_DOCKERFILE_PATH=Dockerfile.sync` and the reviewed exporter pin. Preserve its database and Fantrax credentials and cron. Keep the no-op command and dry-run mode. Wait for the image build to pass, including its nonroot read, execute and temporary-file checks. Record the build SHA and image digest.
5. Stage the two exports on the running V5 API instance using the commands below. Verify the checksums and dry-run both before applying either. Apply and verify periods, games, leaders, baseline data and idempotent replay. The API and frontend weekly flags stay disabled during this step.
6. Clear the worker Start Command override to restore the Dockerfile entrypoint. Deploy with `ROSTER_SYNC_MODE=--dry-run` and trigger one run. Verify the V5 revision, 10 teams, the expected entry count, zero unresolved identities, the rollback log and no snapshot or audit-receipt changes. Set `ROSTER_SYNC_MODE=--apply`, deploy that settings change on the reviewed V5 revision, and manually trigger once outside the normal schedule. Check the receipt and latest roster before relying on the next cron run. A successful new 397-entry observation updates the checkpoint from four snapshots and 1,588 roster entries to five and 1,985. An exact replay may report `UNCHANGED` without adding a snapshot. Investigate unaccounted count or identity changes.
7. Verify existing public endpoints and the next scheduled roster run. Take and privately transfer a post-V5 backup, restore it to another isolated PostgreSQL 18.7 database, and verify migration history, identity fingerprints and both period revisions. Weekly API activation and the Angular weekly release are later approvals. For API activation, enable the API flag first, verify both weekly endpoints and then consider the separate frontend flag.

Run these commands from a Railway CLI session linked to the correct project. A CLI without the `cron` group can use **Cron Runs → Run Now** and the **Logs** tab in the worker dashboard. During the no-op stage, inspect rather than trigger unless a no-op smoke run is needed. Trigger only once for each restored mode.

```powershell
railway deployment list --environment production --service uti-fantasy-baseball-backend --limit 3
railway deployment list --environment production --service fantrax-roster-sync --limit 3
railway cron list --environment production --service fantrax-roster-sync --limit 5
# After the intended V5 worker mode and start-command settings are active:
railway cron run --environment production --service fantrax-roster-sync
railway cron list --environment production --service fantrax-roster-sync --limit 5
railway logs --environment production --service fantrax-roster-sync --lines 100
```

### Stage and import the period exports

Run the collector from the approved backend checkout. Use a protected local staging directory outside Git. The 2027 file is schedule-only and remains provisional. Run the 2026 collector without `--resume` to include current official corrections. Inspect the counts against this rehearsal before transferring. Use the API **deployment instance ID** from the currently running V5 deployment for the commands below. A restart or redeploy can remove the staged files. Pinning the instance prevents uploading to a replacement deployment by mistake. Use a registered Railway SSH key and OpenSSH's SFTP-capable `scp`. [Railway SSH and SCP](https://docs.railway.com/cli/ssh)

```powershell
$stage = '<protected local staging directory>'
$apiInstance = '<running V5 API deployment instance ID>'
$apiSsh = "${apiInstance}@ssh.railway.com"
$remoteStage = '/tmp/uti-phase6d-import'
New-Item -ItemType Directory -Force -Path $stage | Out-Null
node scripts/export-mlb-fantasy-periods.mjs 2026 6cjtuqcvmicf87yd (Join-Path $stage 'periods-2026.json')
if ($LASTEXITCODE -ne 0) { throw '2026 export failed' }
node scripts/export-mlb-fantasy-periods.mjs 2027 oiz2eqh6mvnrbhzy (Join-Path $stage 'periods-2027.json') --schedule-only
if ($LASTEXITCODE -ne 0) { throw '2027 export failed' }
ssh $apiSsh 'mkdir -m 700 /tmp/uti-phase6d-import'
if ($LASTEXITCODE -ne 0) { throw 'Remote staging setup failed' }
foreach ($year in @(2026, 2027)) {
  $file = Join-Path $stage "periods-$year.json"
  Get-FileHash -Algorithm SHA256 $file
  scp $file "${apiSsh}:${remoteStage}/periods-$year.json"
  if ($LASTEXITCODE -ne 0) { throw "Transfer failed for $year" }
}
railway ssh --environment production --service uti-fantasy-baseball-backend --deployment-instance $apiInstance
```

In the pinned API SSH shell, match both remote hashes against the local output. Import using the running image's own production-profile JAR and inherited environment. Avoid echoing credentials. Run the apply block separately after reviewing both dry-run receipts.

```sh
test "$SPRING_PROFILES_ACTIVE" = production && test "$DB_USER" = uti_app || exit 1
test "${PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED:-false}" = false || exit 1
case "$DB_URL" in jdbc:postgresql://*.railway.internal:*/*) ;; *) exit 1 ;; esac
cd /tmp/uti-phase6d-import || exit 1
sha256sum periods-2026.json periods-2027.json
# Compare both hashes before running imports.
for year in 2026 2027; do
  java -jar /app/app.jar import-mlb-periods "periods-$year.json" --dry-run || exit 1
done
```

After both receipts show `Dry run passed; period changes rolled back.`, and SQL confirms no period revisions were committed:

```sh
cd /tmp/uti-phase6d-import || exit 1
for year in 2026 2027; do
  java -jar /app/app.jar import-mlb-periods "periods-$year.json" --apply || exit 1
done
java -jar /app/app.jar import-mlb-periods periods-2026.json --apply || exit 1
# Verify UNCHANGED and the same 2026 revision ID. Remove only the two staged copies.
rm -f /tmp/uti-phase6d-import/periods-2026.json /tmp/uti-phase6d-import/periods-2027.json
rmdir /tmp/uti-phase6d-import
```

### SQL verification and expected counts

Connect through private Railway Postgres SSH as the release operator. The SQL uses a read-only transaction. Run the baseline snapshot before migration and again before restoring the worker. After the first committed roster run, compare original snapshots and entries by their recorded UUIDs and treat the new receipt separately. Use the production volume and logical backup/restore procedure in [PHASE-6C-PLAN.md](PHASE-6C-PLAN.md#release-commands-and-expected-results) with `uti-pre-v5` or `uti-post-v5` names and separate local verification databases.

```powershell
railway ssh --environment production --service Postgres
```

```sh
PGSSLMODE=require psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p "$PGPORT" -U "$PGUSER" -d "$PGDATABASE"
```

```sql
BEGIN READ ONLY;
SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT (SELECT count(*) FROM player) AS players,
       (SELECT count(*) FROM player_asset) AS assets,
       (SELECT count(*) FROM player_asset_identifier) AS identifiers,
       (SELECT count(*) FROM roster_snapshot) AS snapshots,
       (SELECT count(*) FROM roster_entry) AS entries,
       (SELECT count(*) FROM mlb_stat_observation) AS observations,
       (SELECT count(*) FROM mlb_batting_total) AS batting,
       (SELECT count(*) FROM mlb_pitching_total) AS pitching;

SELECT id, observed_on, observed_at, content_hash FROM roster_snapshot ORDER BY id;
SELECT id, season, observed_at, source, content_hash, export_version, batting_count, pitching_count
FROM mlb_stat_observation ORDER BY season, observed_at;
SELECT count(*) AS season_2022_observations FROM mlb_stat_observation WHERE season = 2022;
SELECT id, started_at, finished_at, status, snapshot_id, team_count, entry_count, unresolved_count
FROM roster_sync_run ORDER BY started_at DESC LIMIT 5;

SELECT 'assets' AS data, md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) AS fingerprint FROM player_asset t
UNION ALL SELECT 'players', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM player t
UNION ALL SELECT 'identifiers', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM player_asset_identifier t
UNION ALL SELECT 'snapshots', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM roster_snapshot t
UNION ALL SELECT 'entries', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM roster_entry t
UNION ALL SELECT 'snapshot teams', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM roster_snapshot_team t
UNION ALL SELECT 'observations', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY t.id)) FROM mlb_stat_observation t
UNION ALL SELECT 'observation clubs', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM mlb_observation_club t
UNION ALL SELECT 'batting clubs', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM mlb_batting_club t
UNION ALL SELECT 'pitching clubs', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM mlb_pitching_club t
UNION ALL SELECT 'batting', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM mlb_batting_total t
UNION ALL SELECT 'pitching', md5(string_agg(to_jsonb(t)::text, E'\n' ORDER BY to_jsonb(t)::text)) FROM mlb_pitching_total t;
COMMIT;
```

Expected baseline across migration and period backfill: **2,374 players, 397 assets, 397 identifiers, 4 snapshots, 1,588 roster entries, 8 season observations, 6,054 batting records and 6,918 pitching records**. V1–V5 checksums in order are `-1464250745`, `872281032`, `-275925447`, `631627511` and `-453162280`. Fresh official data may require a new MLB-only player row. Verify and record that separately. Existing players and fantasy identities must compare equal.

```sql
BEGIN READ ONLY;
SELECT season, id, observed_at, content_hash FROM mlb_period_revision ORDER BY season, observed_at;
WITH latest AS (
  SELECT DISTINCT ON (season) season, id FROM mlb_period_revision ORDER BY season, observed_at DESC
)
SELECT l.season, count(*) AS periods,
       count(*) FILTER (WHERE p.game_count > 0) AS populated,
       sum(p.game_count) AS games,
       array_agg(p.period_number ORDER BY p.period_number) FILTER (WHERE p.playoff) AS playoffs,
       array_agg(p.period_number ORDER BY p.period_number)
         FILTER (WHERE p.ends_at - p.starts_at > INTERVAL '8 days') AS extended
FROM latest l JOIN mlb_scoring_period p ON p.revision_id = l.id GROUP BY l.season ORDER BY l.season;
SELECT g.season, count(DISTINCT g.game_pk) AS games, count(f.game_pk) AS game_facts
FROM mlb_period_game g LEFT JOIN mlb_period_game_fact f USING (game_pk)
GROUP BY g.season ORDER BY g.season;
SELECT r.season, count(*) AS represented_weeks, min(w.categories) AS min_categories,
       sum(w.winners) AS winners
FROM mlb_period_revision r JOIN (
  SELECT revision_id, period_number, count(DISTINCT category) AS categories, count(*) AS winners
  FROM mlb_period_leader GROUP BY revision_id, period_number
) w ON w.revision_id = r.id GROUP BY r.season, r.id;
COMMIT;
```

First-import reference figures are **2 revisions, 50 scoring periods, 2,339 unique MLB games, 69,778 game facts and 812 winner entries**. Require 24 populated 2026 weeks, 12 categories each, extended periods 1 and 16, and playoffs 22–24. Require 26 provisional 2027 weeks with zero games and winners, extended period 17, and playoffs 24–26. The retained historical-season exports remain 2023–2026 only. Investigate differences in a fresh export against the provider before applying. Current MLB corrections can change game or winner counts.

Check public continuity with weekly endpoints disabled:

```powershell
$api = 'https://api.utifantasybaseball.com'
curl.exe -fsS "$api/actuator/health"
curl.exe -fsS "$api/api/v1/player-stats/batting?season=2026&mlbId=660271&size=1"
curl.exe -fsS "$api/api/v1/player-stats/pitching?season=2026&mlbId=660271&size=1"
foreach ($year in 2023..2026) { curl.exe -fsS "$api/api/v1/category-leaders?season=$year" }
curl.exe -sS -o NUL -w "%{http_code}\n" "$api/api/v1/fantasy-periods?season=2026"
curl.exe -sS -o NUL -w "%{http_code}\n" "$api/api/v1/fantasy-period-leaders?season=2026&period=1"
```

Expect health UP, Ohtani 30 HR and 257 pitching outs, 12 season cards per year, and two 404s for the weekly endpoints.

### Rollback and recovery

- **Before V5 commits:** Keep the worker paused, investigate startup or migration errors, and recover the recorded V4 API deployment if needed. Check Flyway history from private access. Reenable the prior worker only after checking the database version and running its dry run.
- **After V5 commits:** Disable weekly public access and leave the Angular weekly flag off. Prefer the V5 API and worker with weekly access disabled. The recorded V4 API and worker can run on V5 as temporary fallbacks for season reads and roster synchronization. For worker recovery, restore its exact image and settings, keep its known exporter pin, remove the no-op override only when ready, and run a dry run before `--apply`. V4 serves 404 for weekly routes.
- **Period import error:** The CLI transaction preserves the last published revision. If the 2026 apply succeeded and 2027 failed, keep 2026, correct 2027, then dry-run and retry it. Use the receipt and SQL to resolve uncertain outcomes before retrying. An identical import returns `UNCHANGED`. For bad data that did commit, disable weekly exposure and publish a corrected, newer complete revision after rehearsal.
- **Data recovery:** Retain V1–V5 and Flyway history. A full restore is a separate data recovery and cutover decision. Restore the verified dump into a separate database and account for every newer roster or statistics write before changing database targets.

A recurring worker remains a deployment task. Run one private serialized job to refresh the Fantrax schedule, fetch and validate final MLB game box scores, dry-run the import, then apply and record the revision receipt. Keep the weekly worker independent of Fantrax roster synchronization. Before relying on frequent production refreshes, measure provider traffic and PostgreSQL write and WAL growth. Full-season recomputation was used for this rehearsal. For ongoing operation, consider refreshing recent and corrected box scores with an occasional wider reconciliation. A provider change that removes an already-published game ID requires manual review. The 2027 schedule remains provisional until verified for play.
