# Phase 5B · MLB statistics deployment

This runbook is for a future, separately approved production change. It keeps the current roster job and GitHub Pages consumers in place and leaves the statistics endpoints outside the production allowlist.

## What changes at rollout

V3 creates `mlb_stat_observation`, `mlb_batting_total`, and `mlb_pitching_total`. Each full MLB regular-season revision has a source, game type, season, collection timestamp, import timestamp, SHA-256 content hash and role counts. Fact rows reference an existing or newly verified MLB person in `player`; fantasy assets and provider identifiers stay in V1/V2. V3 has no DDL on roster tables and requires no changes to V1 or V2.

The version-1 JSON produced by the existing collector's `--export-season` mode contains MLB ID, name and separate batting/pitching arrays and counts. The CLI is `import-mlb-stats <export.json> <--dry-run|--apply>`. See [the V3 source-to-field inventory](PHASE-5-DATA-ARCHITECTURE.md) for exact statistics, null semantics and unsupported coverage.

The production filter continues serving leagues, seasons, teams, UUID team rosters and aggregate health. The statistics GET endpoints exist locally at `/api/v1/player-stats/batting` and `/api/v1/player-stats/pitching` and return 404 through the production profile. Production CORS stays on the exact frontend origin. Imports remain non-web commands.

## Rollout order

1. Review and record the approved V3 backend commit and the current API/worker deployment IDs and variables. Keep `FANTRAX_EXPORTER_REF=61747fb2bc92b90446b3cea8b35b3421a3c5da0f` unless a different pin has had its own review. Disable automatic deploys for both services before publishing or selecting the reviewed backend commit. Schedule the maintenance window away from the worker's `45 13 * * *` UTC run.
2. Pause roster synchronization. Wait for the current worker run to finish before changing its settings. In **fantrax-roster-sync → Settings → Deploy**, temporarily set its **Start Command** override to `/bin/true` and deploy the settings change. Retain the schedule. This makes triggers exit without running the importer and avoids relying on an empty Cron Schedule to pause a deployment. Verify the override and that no roster run is in flight. Record the previous start command (normally blank for the image entrypoint). [Railway start commands](https://docs.railway.com/builds/build-and-start-commands) · [Railway cron](https://docs.railway.com/cron-jobs)
3. Take a current private Railway volume backup and wait for completion. Record its identifier, timestamp, current V2 state and roster identity fingerprint. Keep an independently stored encrypted logical backup and verify restore access. Leave the PostgreSQL TCP proxy off. [Railway backups](https://docs.railway.com/volumes/backups)
4. Deploy the reviewed backend revision to the **API first** using its existing `Dockerfile`. Keep production profile, private SSL JDBC, restricted origins and aggregate health check. Verify startup, migration and roster responses. Deploy the **same backend revision** to the roster worker using `Dockerfile.sync`, the reviewed frontend pin and its existing private credentials. Keep the no-op override while the worker image builds. Its build verifies access as UID/GID 10001. Confirm migration history and the roster fingerprint against the pre-upgrade checkpoint.
5. With the worker still paused, perform the reviewed stats imports below. Verify statistics counts, replay and API security. Keep Pages on the current Angular release.
6. Set `ROSTER_SYNC_MODE=--dry-run` on the worker, remove the temporary start-command override, deploy, and manually trigger a run outside the scheduled window. Inspect the logs for successful V3 validation and transaction rollback. Then set `ROSTER_SYNC_MODE=--apply`, confirm the normal entrypoint and `45 13 * * *` schedule, and trigger one manual run. Check the run receipt and existing roster endpoints before relying on the schedule. Restore prior auto-deploy preferences only after both services use the approved revision.

```sh
railway cron list --service fantrax-roster-sync --environment production --limit 5
railway cron run --service fantrax-roster-sync --environment production
```

The locally built V2 worker started on a V3 database with the default validation settings, warned that schema 3 was newer than its local migration 2, and completed a dry run. We still coordinate both images: accepting a future migration version is different from proving that every future schema or rollback is compatible. Keep Flyway validation and checksums enabled.

### Database checkpoints

From an authenticated private PostgreSQL maintenance session as in [RAILWAY-DEPLOYMENT.md](RAILWAY-DEPLOYMENT.md), run before and after the API upgrade:

```sql
SELECT version, description, checksum, success
FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank;

SELECT count(*) FROM roster_snapshot;
SELECT count(*) FROM roster_entry;
SELECT count(*) FROM player_asset_identifier WHERE source_system = 'FANTRAX';

SELECT md5(string_agg(a.id::text || ':' || a.player_id::text || ':' || a.role ||
       ':' || i.external_id, ',' ORDER BY a.id)) AS roster_identity_fingerprint
FROM player_asset a JOIN player_asset_identifier i ON i.asset_id = a.id
WHERE i.source_system = 'FANTRAX';
```

V1/V2 checksums and the fingerprint should agree across the migration and stats import. V3 must appear with `success=true` afterward. Record actual roster counts before the window since the daily worker may already have added observations. After stats, the shared count of MLB people will increase; that is expected. Roster snapshots, assets and identifiers must remain stable until roster writes resume.

## Manual MLB import over authenticated Railway SSH

The first historical backfill uses the updated API image's existing compiled CLI. This avoids provisioning another service or requiring an HTTP write route. Export locally using the existing public MLB collector, transfer files privately to a single API instance and invoke the non-web import there. The JDBC connection stays on Railway's private network. Review the export counts, season, observation times and hashes. Each season runs in its own transaction, independent of updated roster transactions, with the shared advisory lock protecting identity writes.

In local PowerShell, from the reviewed frontend checkout:

```powershell
$statsDir = Join-Path $env:TEMP ('uti-phase5b-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $statsDir | Out-Null
foreach ($year in 2024..2026) {
    node scripts/player-values/update-mlb-stat-values.mjs --export-season $year (Join-Path $statsDir "mlb-$year.json")
    if ($LASTEXITCODE -ne 0) { throw "MLB export failed for $year" }
}
Get-ChildItem -LiteralPath $statsDir -Filter '*.json' | Get-FileHash -Algorithm SHA256
$instance = 'REPLACE_WITH_APPROVED_API_SERVICE_INSTANCE_ID'
$sshTarget = "$instance@ssh.railway.com"
ssh $sshTarget 'mkdir -m 700 /tmp/uti-mlb-stats-import'
if ($LASTEXITCODE -ne 0) { throw 'Could not create private staging directory' }
foreach ($year in 2024..2026) {
    scp (Join-Path $statsDir "mlb-$year.json") "${sshTarget}:/tmp/uti-mlb-stats-import/"
    if ($LASTEXITCODE -ne 0) { throw "Upload failed for $year" }
}
ssh $sshTarget
```

Use the API deployment instance ID from Railway and keep that instance stable through verification. [Railway SSH and file transfer](https://docs.railway.com/cli/ssh)

Inside the API SSH shell:

```sh
test "$SPRING_PROFILES_ACTIVE" = production || exit 1
test "$DB_USER" = uti_app || exit 1
cd /tmp/uti-mlb-stats-import || exit 1
sha256sum mlb-2024.json mlb-2025.json mlb-2026.json
```

Compare the hashes with the local files. Dry-run each season first:

```sh
for year in 2024 2025 2026; do
  java -jar /app/app.jar import-mlb-stats "mlb-$year.json" --dry-run || exit 1
done
```

Require the rollback message and reconcile role counts before applying. An unused season may print `IMPORTED` under the dry run because it reports the result that would have been committed. The rehearsal used the following source counts:

| Season | Batting | Pitching |
| --- | ---: | ---: |
| 2024 | 742 | 855 |
| 2025 | 765 | 873 |
| 2026 | 751 | 868 |
| Total | 2,258 | 2,596 |

If the provider has since corrected the data, reconcile deviations before applying the actual export.

```sh
for year in 2024 2025 2026; do
  java -jar /app/app.jar import-mlb-stats "mlb-$year.json" --apply || exit 1
done
java -jar /app/app.jar import-mlb-stats mlb-2026.json --apply
```

An exact replay returns `UNCHANGED` and the same observation UUID. A fresh valid correction needs a newer observation for its season. It adds a revision and preserves earlier facts. Verify from the private database:

```sql
SELECT DISTINCT ON (season) season, batting_count, pitching_count, observed_at, imported_at, id
FROM mlb_stat_observation ORDER BY season, observed_at DESC;

WITH latest AS (
  SELECT DISTINCT ON (season) id, season FROM mlb_stat_observation ORDER BY season, observed_at DESC
)
SELECT l.season, b.home_runs, p.outs
FROM latest l JOIN player a ON a.mlb_id = 660271
LEFT JOIN mlb_batting_total b ON b.observation_id = l.id AND b.player_id = a.id
LEFT JOIN mlb_pitching_total p ON p.observation_id = l.id AND p.player_id = a.id
ORDER BY l.season;
```

For the rehearsed Ohtani data, HR/outs are 54/absent for 2024, 55/141 for 2025 and 30/257 for 2026. Once verified, from the same SSH session remove only the three uploaded files and the empty staging directory.

```sh
rm -- /tmp/uti-mlb-stats-import/mlb-2024.json /tmp/uti-mlb-stats-import/mlb-2025.json /tmp/uti-mlb-stats-import/mlb-2026.json
rmdir /tmp/uti-mlb-stats-import
```

### Public API checks

In PowerShell, run before the worker resumes and after its first successful write:

```powershell
$api = 'https://api.utifantasybaseball.com'
curl.exe -i "$api/actuator/health"
curl.exe -i -H "Origin: https://utifantasybaseball.com" "$api/api/v1/leagues"
curl.exe -i -H "Origin: https://example.com" "$api/api/v1/leagues"
$teams = @(Invoke-RestMethod "$api/api/v1/teams?league=uti&season=2027")
$rosters = foreach ($team in $teams) {
    Invoke-RestMethod "$api/api/v1/teams/$($team.id)/roster?season=2027"
}
$entries = @($rosters | ForEach-Object { $_.entries })
"Teams: $($teams.Count); assets: $($entries.Count)"
$entries | Where-Object mlbId -eq 660271 | Select-Object playerId, assetId, role
foreach ($route in '/api/v1/player-stats/batting?season=2026',
    '/api/v1/player-stats/pitching?season=2026', '/actuator/env',
    '/actuator/health/database', '/api/v1/import-rosters') {
    curl.exe -sS -o NUL -w "%{http_code} $route`n" "$api$route"
}
```

Expect aggregate health 200, exact allowed origin, denied origin 403, 10 roster teams, two distinct Ohtani asset IDs sharing one player ID, and 404s on the five restricted routes. Compare roster count with its pre-change checkpoint; subsequent roster transactions can change it legitimately. Contract and pagination testing for stats uses the local default profile.

## Consumer comparison and first feature

The 2026 Home request and V3 source covered the same 751 batting and 868 pitching rows. Independent field comparison found no differences for the common batting counts used by Home or the shared pitching counts. The existing Home algorithm was replayed on adapted V3 data. Values and leader IDs matched for **11 of 12 cards**:

| Home fields | Reproduction and remaining work |
| --- | --- |
| R, HR, RBI, TB, BB, pitching K | Exact source counts. The HR tie also matched. |
| NSB | Exact in rehearsal using steals minus caught stealing. This is the existing fantasy category rule. |
| AVG, BAA | Reproduced in rehearsal using hits ÷ at-bats, the current precision and existing qualification thresholds. Compare provider rounding and ties again on another season. |
| ERA, WHIP | Reproduced in rehearsal using earned runs, walks, hits and outs, preserving the current 40-IP threshold. Review provider exceptions and rounding parity across multiple seasons. |
| SV+H | Current formula is saves + holds − blown saves. V3 lacks holds. Home's value was 40 while treating missing holds as zero produced 38. The original source had 373 pitchers with positive holds. Keep the existing feed until holds are imported. |
| MLB team and fantasy owner labels | Home's source includes MLB team metadata for all 1,619 splits; V3 season facts do not. Fantasy owner labels still come from a role-specific roster observation. Both are required to move the whole Home feature. |

Trade scoring uses the legacy weighted sample (2026/2025/2024 weights .6/.3/.1), workload gates, category contributions, source rankings and league-specific logic. For Ohtani the model sample has 39.9 weighted HR and 196.5 weighted pitching outs, while 2026 raw has 30 HR and 257 outs. Raw totals must not replace weighted inputs, Fantrax actual fantasy scores or dynasty ranking outputs. The prospect page uses curated prospect data/ETAs; the team history pages use league snapshots and standings.

**First candidate:** Add a read-only official season totals panel to the existing Team lineup **Player details** card. There is no standalone player-profile route to switch. Carry the already available MLB ID through the lineup view model; query the selected season and one MLB ID. Show batting and pitching separately, label the MLB source and observation date, and handle missing IDs or no data. Do not change the roster card, The Show rating, team choice or roster fallback when the extra panel cannot load. Choose an explicit MLB season rather than the 2027 offseason fantasy roster season. The initial panel can show batting HR, RBI and hits, and pitching outs/IP, K and earned runs. No position qualification, MLB-team stint metadata, holds or fantasy scores are needed for those fields.

For that feature alone, propose allowing exact GET/HEAD paths `/api/v1/player-stats/batting` and `/api/v1/player-stats/pitching` after requiring positive `mlbId` for public calls. Keep season required, `size <= 100`, and use `size=1` from the card. Keep the current CORS preflight rule, generic errors, Actuator limits and read-only writes policy. Latest season lookups can use the unique season/observation-time index in reverse order; per-player reads can join with the unique MLB ID and observation/player primary key. Existing unfiltered test pages use deterministic MLB ID ordering and bounded limits. At this scale no additional index is justified; inspect plans and timing after a larger staging load.

## Future scheduled statistics and rollback

Keep the roster cron and statistics writes independent. For future reuse, route separate dataset commands through the same worker image. A single daily start may check a per-dataset due time, execute the existing roster command first and record its exit status, and execute MLB only when due in a separate JVM transaction with separate timeout and result. A spike or failed MLB run must not reverse a successful roster import or skip its next scheduled run. Keep the manual historical path separate. Consider daily or several times per week in-season, weekly during postseason until corrections settle, then monthly or manual through the offseason. Add per-dataset attempt, unchanged/failure, and last-success receipts before scheduling and measure duration versus the current cron window. No statistics schedule is enabled in this phase.

If import fails, keep the worker or stats activation paused as appropriate, preserve existing snapshots, and rerun a corrected export. After V3, prefer a V3-capable API/worker with changes disabled over a schema rollback. Retain migration history and original backups. A pre-V3 image may accept a newer schema under the tested defaults, but use that path only after reviewing its exact image/schema compatibility. Restore a backup only for an explicitly approved data recovery, after accounting for all newer roster changes. Never undo V3 by deleting Flyway rows or changing migration checksums.

The three V3 tables measured about 1.25 MiB including indexes, plus the shared player table at about 1.03 MiB in the rehearsal. That is less than a cent per month of incremental volume usage at published rates, excluding retention, backup or WAL growth. A manual batch needs no additional service. At 30 future stats runs/month, 1–3 minutes each, 0.5–1 GB RAM and 0.25–1 vCPU average would use about $0.01–$0.07/month in worker compute under published rates, before egress and existing service costs. Confirm with Railway metrics during an approved trial. [Railway pricing](https://docs.railway.com/pricing/plans)



## Local rehearsal record

On Java 21 and disposable PostgreSQL 17.12, the V2 fixture began with 10 teams, 396 players, 397 assets/identifiers, two snapshots, and 794 roster rows. The V3 API started in the production profile, and both worker versions were checked against its migrated database. The updated worker used the pinned exporter and the existing shell logic, with only container paths mapped to a temporary directory under Git Bash. A committed roster run took history to three snapshots and 1,191 rows. The roster UUID/identifier fingerprint matched the V2 fixture after the three MLB imports. The 2026 replay returned `UNCHANGED` with the same observation ID. EXPLAIN for a latest-season, single-player read used the observation, MLB-ID and fact indexes.

All 11 backend tests and 83 frontend tests passed, and the Angular production build succeeded. Backend coverage included a statistical correction, failed-import rollback, null versus zero, filtering and pagination. The production-profile local API confirmed existing roster reads, denied the test origin and hid statistics/import and detailed Actuator routes. This rehearsal did not build Linux containers or connect to Railway PostgreSQL 18.7.
